package com.xtremwheel.euc.voice

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.Toast
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import com.xtremwheel.euc.WheelData
import com.xtremwheel.euc.utils.Alarms
import com.xtremwheel.euc.utils.TapActions
import com.xtremwheel.euc.voice.VoiceKeywords.Command
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber

/**
 * Commandes vocales (Xtremwheel EUC) : bridage 25 km/h, phare, klaxon.
 *
 * - Écoute ponctuelle : déclenchée par un geste (action « Écoute vocale » des actions tactiles).
 * - Écoute permanente : option des paramètres, active uniquement pendant une session (roue
 *   connectée), portée par [VoiceService] (service au premier plan de type micro). Relance
 *   automatique après chaque phrase / silence, avec délais croissants en cas d'erreur.
 * - Les actions passent par [TapActions] : mêmes contrôles (roue connectée, modèle compatible)
 *   et même logique de bridage (vitesse d'origine mémorisée, jamais écrasée par 25 km/h).
 * - Anti-rebond : une même commande n'est exécutée qu'une fois par phrase et au plus une fois
 *   toutes les [COOLDOWN_MS] ms.
 *
 * Tout se passe sur le thread principal (exigence de SpeechRecognizer).
 */
object VoiceCommands : KoinComponent {

    private val appConfig: AppConfig get() = get()

    const val COOLDOWN_MS = 3000L
    const val PERMISSION_REQUEST_CODE = 4712

    /** Erreurs graves d'affilée avant d'abandonner l'écoute permanente. */
    private const val MAX_ERROR_STREAK = 8

    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var recognizer: SpeechRecognizer? = null

    /** Écoute permanente demandée (service actif). */
    @Volatile
    var continuous = false
        private set

    /** Une écoute (ponctuelle ou permanente) est en cours. */
    private var listening = false
    private var once = false
    private var handledUtterance = false
    private var errorStreak = 0
    private var preferOffline = true
    private val lastFired = mutableMapOf<Command, Long>()
    private val lastAsked = mutableMapOf<VoiceQueries.Query, Long>()
    /** Écoute ponctuelle demandée par un geste pendant l'écoute permanente : réponses audibles. */
    private var speakWindowUntil = 0L
    private const val QUERY_COOLDOWN_MS = 3000L
    private const val SPEAK_WINDOW_MS = 10_000L

    /** Relance de l'écoute, après la fin d'une éventuelle réponse vocale (pour ne pas s'entendre). */
    private val restartRunnable: Runnable = object : Runnable {
        override fun run() {
            if (VoiceSpeaker.isSpeaking) {
                main.postDelayed(this, 300L)
            } else {
                startListening()
            }
        }
    }

    /** Durée maximale d'une écoute : certains moteurs ne répondent jamais (réseau instable). */
    private const val WATCHDOG_MS = 12_000L
    private val watchdog = Runnable {
        val context = appContext
        Timber.i("Écoute vocale : pas de réponse du moteur, relance")
        destroyRecognizer()
        if (context != null && once && !handledUtterance) {
            toast(context, context.getString(R.string.voice_no_command))
        }
        if (context != null) finishUtterance(quickRestartDelay(context)) else stopListening()
    }

    // ---------------------------------------------------------------- disponibilité

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

    fun isAvailable(context: Context): Boolean = try {
        SpeechRecognizer.isRecognitionAvailable(context)
    } catch (e: Exception) {
        Timber.w(e, "Reconnaissance vocale : disponibilité inconnue")
        false
    }

    /** Mots-clés réglés dans les paramètres, normalisés. */
    fun keywords(): Map<Command, List<String>> = mapOf(
        Command.LIMITER to VoiceKeywords.parse(appConfig.voiceKeywordsLimiter),
        Command.LIGHT to VoiceKeywords.parse(appConfig.voiceKeywordsLight),
        Command.HORN to VoiceKeywords.parse(appConfig.voiceKeywordsHorn),
    )

    // ---------------------------------------------------------------- écoute ponctuelle

    /**
     * Écoute une seule commande (geste). Demande la permission micro si besoin (depuis une
     * activité) ; sinon affiche un message. Ne plante jamais.
     * @return message à renvoyer à la montre, ou null.
     */
    fun listenOnce(context: Context): TapActions.Outcome {
        if (!hasPermission(context)) {
            val activity = context.findActivity()
            if (activity != null) {
                ActivityCompat.requestPermissions(
                    activity, arrayOf(Manifest.permission.RECORD_AUDIO), PERMISSION_REQUEST_CODE
                )
            }
            return fail(context, R.string.voice_permission_needed)
        }
        if (!isAvailable(context)) return fail(context, R.string.voice_unavailable)
        if (continuous) {
            // L'écoute permanente tourne déjà : la prochaine phrase est traitée comme ponctuelle
            // (réponses audibles même si la voix est coupée en écoute permanente).
            main.post { speakWindowUntil = SystemClock.elapsedRealtime() + SPEAK_WINDOW_MS }
            Alarms.vibrate(context, longArrayOf(0, 20))
            toast(context, context.getString(R.string.voice_listening))
            return TapActions.Outcome(context.getString(R.string.voice_listening), true)
        }
        appContext = context.applicationContext
        main.post {
            once = true
            Alarms.vibrate(context, longArrayOf(0, 20))
            toast(context, context.getString(R.string.voice_listening))
            startListening()
        }
        return TapActions.Outcome(context.getString(R.string.voice_listening), true)
    }

    /**
     * Phrases reconnues ailleurs (micro de la montre) : traitées comme une écoute ponctuelle,
     * réponses audibles. L'écoute permanente éventuelle continue. [done] reçoit vrai si une
     * commande ou une question a été reconnue.
     */
    fun handleExternal(context: Context, hypotheses: List<String>, done: (Boolean) -> Unit = {}) {
        main.post {
            appContext = context.applicationContext
            if (hypotheses.isEmpty()) { done(false); return@post }
            speakWindowUntil = SystemClock.elapsedRealtime() + SPEAK_WINDOW_MS
            val savedHandled = handledUtterance
            handledUtterance = false
            val bundle = Bundle().apply {
                putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, ArrayList(hypotheses))
            }
            val savedOnce = once
            once = false // pas d'arrêt de l'écoute permanente
            val ok = handle(bundle, true)
            once = savedOnce
            handledUtterance = savedHandled
            if (!ok) toast(context, context.getString(R.string.voice_no_command))
            done(ok)
        }
    }

    // ---------------------------------------------------------------- écoute permanente

    /** Démarre la boucle d'écoute (appelé par VoiceService). */
    fun startContinuous(context: Context) {
        main.post {
            appContext = context.applicationContext
            continuous = true
            once = false
            errorStreak = 0
            preferOffline = true
            if (!listening) startListening()
        }
    }

    /** Arrête proprement toute écoute et libère le moteur. */
    fun stopContinuous() {
        main.post {
            continuous = false
            stopListening()
        }
    }

    /**
     * L'écoute permanente doit-elle tourner ? Option activée, micro autorisé, moteur présent
     * et roue connectée (une « session »).
     */
    fun continuousWanted(context: Context): Boolean =
        appConfig.voiceContinuous && hasPermission(context) && isAvailable(context) &&
                WheelData.getInstance()?.isConnected == true

    /**
     * Démarre ou arrête le service d'écoute permanente selon l'état actuel.
     * @param fromForeground vrai si l'appli est visible : Android n'autorise le démarrage d'un
     * service micro qu'à ce moment-là ; l'arrêt est possible partout.
     */
    fun sync(context: Context, fromForeground: Boolean) {
        val wanted = try {
            continuousWanted(context)
        } catch (e: Exception) {
            false
        }
        if (wanted && !VoiceService.running) {
            if (!fromForeground) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, VoiceService::class.java))
            } catch (e: Exception) {
                Timber.w(e, "Écoute vocale : démarrage du service refusé")
            }
        } else if (!wanted && VoiceService.running) {
            stopService(context)
        }
    }

    fun stopService(context: Context) {
        try {
            context.stopService(Intent(context, VoiceService::class.java))
        } catch (_: Exception) {
        }
        stopContinuous()
        VoiceSpeaker.shutdown()
    }

    // ---------------------------------------------------------------- moteur

    private fun startListening() {
        main.removeCallbacks(restartRunnable)
        val context = appContext ?: return
        if (!once && !continuous) return
        if (!hasPermission(context)) {
            fail(context, R.string.voice_permission_needed)
            continuous = false
            once = false
            return
        }
        // Micro de l'oreillette / intercom : on ouvre la liaison « appel » Bluetooth et on attend
        // qu'elle soit établie avant d'écouter (sinon le début de la phrase est perdu).
        if (AudioRoute.useBluetoothMic(context) && AudioRoute.acquire(context, "listen") && !AudioRoute.linkReady()) {
            main.postDelayed(restartRunnable, 250L)
            return
        }
        try {
            val rec = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
                it.setRecognitionListener(listener)
                recognizer = it
            }
            handledUtterance = false
            listening = true
            rec.startListening(recognizerIntent(context))
            main.removeCallbacks(watchdog)
            main.postDelayed(watchdog, WATCHDOG_MS)
        } catch (e: Exception) {
            Timber.w(e, "Écoute vocale : démarrage impossible")
            listening = false
            destroyRecognizer()
            onHardError(context)
        }
    }

    private fun recognizerIntent(context: Context) =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            // Hors-ligne si le modèle français est installé : plus rapide, sans réseau ni données.
            if (preferOffline && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
        }

    private fun stopListening() {
        main.removeCallbacks(restartRunnable)
        main.removeCallbacks(watchdog)
        listening = false
        once = false
        destroyRecognizer()
        AudioRoute.release("listen")
    }

    private fun destroyRecognizer() {
        val rec = recognizer ?: return
        recognizer = null
        try {
            rec.cancel()
        } catch (_: Exception) {
        }
        try {
            rec.destroy()
        } catch (_: Exception) {
        }
    }

    /** Fin d'une écoute : ponctuelle -> arrêt ; permanente -> relance. */
    private fun finishUtterance(delayMs: Long) {
        main.removeCallbacks(watchdog)
        listening = false
        if (continuous) {
            once = false
            main.removeCallbacks(restartRunnable)
            main.postDelayed(restartRunnable, delayMs)
        } else {
            stopListening()
        }
    }

    /** Délai de relance après une phrase ou un silence (plus long en économie de batterie). */
    private fun quickRestartDelay(context: Context): Long {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return if (pm?.isPowerSaveMode == true) 1500L else 300L
    }

    private fun onHardError(context: Context) {
        if (!continuous) {
            stopListening()
            return
        }
        errorStreak++
        if (errorStreak >= MAX_ERROR_STREAK) {
            toast(context, context.getString(R.string.voice_stopped_errors))
            continuous = false
            stopListening()
            return
        }
        // 1 s, 2 s, 4 s… jusqu'à 30 s.
        val delay = (1000L shl (errorStreak - 1).coerceAtMost(5)).coerceAtMost(30_000L)
        finishUtterance(delay)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            handledUtterance = false
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            handle(partialResults, final = false)
        }

        override fun onResults(results: Bundle?) {
            val context = appContext ?: return
            val found = handle(results, final = true)
            errorStreak = 0
            if (once && !found && !handledUtterance) {
                toast(context, context.getString(R.string.voice_no_command))
            }
            finishUtterance(quickRestartDelay(context))
        }

        override fun onError(error: Int) {
            val context = appContext ?: return
            if (!listening && !continuous) return
            Timber.i("Écoute vocale : erreur %d", error)
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    // Silence ou rien compris : normal en écoute permanente.
                    if (once && !handledUtterance) toast(context, context.getString(R.string.voice_no_command))
                    finishUtterance(quickRestartDelay(context))
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    fail(context, R.string.voice_permission_needed)
                    continuous = false
                    stopListening()
                }
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    destroyRecognizer()
                    finishUtterance(1000L)
                }
                12 /* ERROR_LANGUAGE_NOT_SUPPORTED */, 13 /* ERROR_LANGUAGE_UNAVAILABLE */ -> {
                    if (preferOffline) {
                        // Pas de modèle hors-ligne : on repasse sur le moteur en ligne.
                        preferOffline = false
                        destroyRecognizer()
                        if (once) {
                            listening = false
                            startListening()
                        } else {
                            finishUtterance(500L)
                        }
                    } else {
                        if (once) fail(context, R.string.voice_unavailable)
                        onHardError(context)
                    }
                }
                else -> {
                    // Réseau, serveur, audio, client… : message en ponctuel, relance espacée sinon.
                    if (once) {
                        fail(
                            context,
                            if (error == SpeechRecognizer.ERROR_NETWORK ||
                                error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT ||
                                error == SpeechRecognizer.ERROR_SERVER
                            ) R.string.voice_network_error else R.string.voice_unavailable
                        )
                    }
                    destroyRecognizer()
                    onHardError(context)
                }
            }
        }
    }

    /**
     * Traite un lot de résultats : commande directe (bridage, phare, klaxon) ou question.
     * - Phare et klaxon partent dès les résultats partiels (réaction immédiate).
     * - Le bridage et les questions attendent la phrase complète : « bride active ? » est une
     *   question, pas un ordre, et « vitesse max » ne doit pas répondre « vitesse ».
     * @return vrai si quelque chose a été reconnu.
     */
    private fun handle(bundle: Bundle?, final: Boolean): Boolean {
        if (handledUtterance) return false
        val hypotheses = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        val questions = try {
            appConfig.voiceQueriesEnabled
        } catch (_: Exception) {
            false
        }
        val query = if (final && questions) VoiceQueries.match(hypotheses) else null
        if (query == VoiceQueries.Query.LIMITER_STATE) {
            handledUtterance = true
            ask(query)
            if (once) stopListening()
            return true
        }
        val command = VoiceKeywords.match(hypotheses, keywords())
        if (command != null) {
            if (command == Command.LIMITER && !final && questions) return false
            handledUtterance = true
            fire(command)
            if (once) {
                // Commande trouvée : inutile d'attendre la fin de la phrase.
                stopListening()
            }
            return true
        }
        if (query != null) {
            handledUtterance = true
            ask(query)
            if (once) stopListening()
            return true
        }
        return false
    }

    /** Répond à une question (voix ou message selon les réglages). */
    private fun ask(query: VoiceQueries.Query) {
        val context = appContext ?: return
        val now = SystemClock.elapsedRealtime()
        val last = lastAsked[query]
        if (last != null && now - last < QUERY_COOLDOWN_MS) {
            Timber.i("Question vocale %s ignorée (anti-rebond)", query)
            return
        }
        lastAsked[query] = now
        Timber.i("Question vocale : %s", query)
        val muteContinuous = try {
            appConfig.ttsMuteContinuous
        } catch (_: Exception) {
            false
        }
        // Ponctuelle (geste) : toujours audible ; permanente : selon l'option de coupure.
        val audible = once || now < speakWindowUntil || !(continuous && muteContinuous)
        speakWindowUntil = 0L
        val text = VoiceQueries.answer(query, VoiceData.snapshot(context))
        if (audible) {
            // Micro relâché avant de parler : sinon le téléphone reste en mode « appel »
            // (son faible et grésillant, surtout en Bluetooth) et l'écoute s'entendrait parler.
            listening = false
            destroyRecognizer()
        }
        VoiceSpeaker.say(context, text, audible)
    }

    private fun fire(command: Command) {
        val context = appContext ?: return
        val now = SystemClock.elapsedRealtime()
        val last = lastFired[command]
        if (last != null && now - last < COOLDOWN_MS) {
            Timber.i("Commande vocale %s ignorée (anti-rebond)", command)
            return
        }
        lastFired[command] = now
        Timber.i("Commande vocale : %s", command)
        Alarms.vibrate(context, longArrayOf(0, 25))
        val action = when (command) {
            Command.LIMITER -> TapActions.Action.LIMITER
            Command.LIGHT -> TapActions.Action.LIGHT
            Command.HORN -> TapActions.Action.HORN
        }
        TapActions.performAction(context, action)
    }

    // ---------------------------------------------------------------- utilitaires

    private fun fail(context: Context, message: Int): TapActions.Outcome {
        val text = context.getString(message)
        toast(context, text)
        return TapActions.Outcome(text, false)
    }

    private fun toast(context: Context, message: String) {
        main.post {
            try {
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
        }
    }

    private fun Context.findActivity(): Activity? {
        var c: Context? = this
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}
