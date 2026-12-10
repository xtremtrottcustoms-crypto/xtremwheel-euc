package com.xtremwheel.euc.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.widget.Toast
import com.xtremwheel.euc.AppConfig
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber
import java.io.File
import java.util.Locale

/**
 * Réponses vocales (Xtremwheel EUC) : un seul TextToSpeech pour toute l'application.
 *
 * Qualité / volume :
 * - La phrase est synthétisée dans un petit fichier WAV (cache de l'appli, voix française locale
 *   de préférence), puis lue par notre propre lecteur : on choisit le canal (Média par défaut,
 *   le plus fort, réglé par les touches de volume) et on applique une amplification avec limiteur
 *   (LoudnessEnhancer) pour un son fort sans saturation.
 * - Le micro de la reconnaissance est relâché avant chaque réponse (VoiceCommands) : le téléphone
 *   quitte le mode « appel » qui rend le son faible et grésillant (surtout en Bluetooth).
 * - Si la synthèse en fichier échoue, lecture directe par le moteur (même canal).
 *
 * Réglages relus avant chaque phrase : activé, débit, volume, amplification, canal, coupure en
 * écoute permanente. QUEUE_FLUSH : une nouvelle réponse remplace la précédente ; la même phrase
 * n'est pas répétée dans les [REPEAT_COOLDOWN_MS] ms. Libéré par [shutdown] ou après 2 min sans usage.
 */
object VoiceSpeaker : KoinComponent {

    private val appConfig: AppConfig get() = get()

    const val MIN_RATE = 0.7f
    const val MAX_RATE = 1.6f
    const val MAX_BOOST_DB = 12f
    private const val REPEAT_COOLDOWN_MS = 4000L
    private const val IDLE_SHUTDOWN_MS = 120_000L
    /** Sécurité si le moteur ou le lecteur ne signale jamais la fin. */
    private const val SPEAKING_TIMEOUT_MS = 20_000L
    private const val FILE_PREFIX = "file-"
    private const val DIRECT_PREFIX = "direct-"

    private val main = Handler(Looper.getMainLooper())
    private var appContext: Context? = null
    private var tts: TextToSpeech? = null
    private var ready = false
    private var unusable = false
    private var pending: String? = null
    private var lastText: String? = null
    private var lastAt = 0L
    private var focusRequest: AudioFocusRequest? = null
    private var player: MediaPlayer? = null
    private var enhancer: LoudnessEnhancer? = null
    /** Identifiant de la phrase en cours (les fins d'anciennes phrases sont ignorées). */
    private var currentId: String? = null
    private var currentText: String = ""
    private var fileIndex = 0

    /** Vrai pendant une phrase : l'écoute permanente attend la fin pour ne pas s'entendre. */
    @Volatile
    var isSpeaking = false
        private set

    /** Fin de la dernière phrase (horloge depuis le démarrage). */
    @Volatile
    private var lastEndAt = 0L
    private const val ECHO_MS = 1200L

    /**
     * Vrai si ce que le micro vient d'entendre est probablement l'assistant lui-même : il parle,
     * ou vient de finir (le moteur de reconnaissance rend son résultat un peu après).
     */
    fun heardItself(): Boolean =
        isSpeaking || (lastEndAt > 0 && SystemClock.elapsedRealtime() - lastEndAt < ECHO_MS)

    private val idleShutdown = Runnable { if (!isSpeaking) shutdown() }
    private val speakingTimeout = Runnable { finish() }

    /**
     * Dit (ou affiche) une réponse.
     * @param audible faux pour forcer l'affichage seul (option « couper en écoute permanente »).
     */
    fun say(context: Context, text: String, audible: Boolean = true) {
        val enabled = try {
            appConfig.ttsEnabled
        } catch (_: Exception) {
            false
        }
        // Posé tout de suite : l'écoute permanente ne doit pas repartir avant la réponse.
        if (enabled && audible && !unusable) isSpeaking = true
        main.post {
            appContext = context.applicationContext
            val now = SystemClock.elapsedRealtime()
            if (text == lastText && now - lastAt < REPEAT_COOLDOWN_MS) {
                if (player == null && currentId == null) isSpeaking = false
                return@post
            }
            lastText = text
            lastAt = now
            if (!enabled || !audible || unusable) {
                if (currentId == null) isSpeaking = false
                toast(text)
                return@post
            }
            main.removeCallbacks(idleShutdown)
            val engine = tts
            if (engine == null || !ready) {
                pending = text
                if (engine == null) init()
                return@post
            }
            speakNow(engine, text)
        }
    }

    /** Nouvel essai du moteur (bouton « Tester la voix », après installation d'une voix). */
    fun retry() {
        main.post { unusable = false }
    }

    /** Interrompt la phrase en cours. */
    fun stop() {
        main.post {
            pending = null
            if (watchId != null) {
                watchId = null
                com.xtremwheel.euc.companion.WatchLink.stopSpeaking()
            }
            try {
                tts?.stop()
            } catch (_: Exception) {
            }
            finish()
        }
    }

    /** Libère le moteur et le lecteur (destruction du service / de l'appli). */
    fun shutdown() {
        main.post {
            main.removeCallbacks(idleShutdown)
            pending = null
            finish()
            val engine = tts
            tts = null
            ready = false
            try {
                engine?.stop()
                engine?.shutdown()
            } catch (_: Exception) {
            }
        }
    }

    // ------------------------------------------------------------------ moteur

    private fun init() {
        val context = appContext ?: return
        try {
            tts = TextToSpeech(context) { status -> main.post { onInit(status) } }
        } catch (e: Exception) {
            Timber.w(e, "Synthèse vocale indisponible")
            giveUp()
        }
    }

    private fun giveUp() {
        unusable = true
        localVoices = emptyList()
        deliverVoices()
        pending?.let { toast(it) }
        pending = null
        isSpeaking = false
        val engine = tts
        tts = null
        ready = false
        try {
            engine?.shutdown()
        } catch (_: Exception) {
        }
    }

    private fun onInit(status: Int) {
        val engine = tts ?: return
        if (status != TextToSpeech.SUCCESS) {
            Timber.w("Synthèse vocale : échec d'initialisation (%d)", status)
            giveUp()
            return
        }
        val lang = try {
            engine.setLanguage(Locale.FRANCE)
        } catch (_: Exception) {
            TextToSpeech.LANG_NOT_SUPPORTED
        }
        if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
            Timber.w("Synthèse vocale : pas de voix française")
            giveUp()
            return
        }
        // Voix française installée sur le téléphone (aucun réseau) de préférence à une voix en ligne.
        try {
            localVoices = engine.voices
                ?.filter {
                    it.locale.language == "fr" && !it.isNetworkConnectionRequired &&
                            TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                }
                .orEmpty()
        } catch (e: Exception) {
            localVoices = emptyList()
            Timber.w(e, "Synthèse vocale : liste des voix indisponible")
        }
        appliedVoice = null
        applyVoice(engine)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                main.post { onEngineDone(utteranceId, ok = true) }
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                main.post { onEngineDone(utteranceId, ok = false) }
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                main.post { onEngineDone(utteranceId, ok = false) }
            }
            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                main.post { if (utteranceId == currentId) finish() }
            }
        })
        ready = true
        deliverVoices()
        pending?.let { speakNow(engine, it) }
        pending = null
        if (!isSpeaking) {
            main.removeCallbacks(idleShutdown)
            main.postDelayed(idleShutdown, IDLE_SHUTDOWN_MS)
        }
    }

    // ------------------------------------------------------------------ choix de la voix

    /** Voix françaises installées (sans réseau), relues à chaque démarrage du moteur. */
    private var localVoices: List<Voice> = emptyList()
    /** Clé de la voix appliquée ("" = automatique) : on ne la redemande au moteur que si elle change. */
    private var appliedVoice: String? = null
    private val voiceCallbacks = mutableListOf<(List<Pair<String, String>>) -> Unit>()

    /**
     * Liste des voix proposées (nom technique, « Voix 1 (France) »…), rendue sur le fil principal.
     * @param refresh relance le moteur (après installation d'une voix dans les réglages Android).
     */
    fun listVoices(context: Context, refresh: Boolean = false, onResult: (List<Pair<String, String>>) -> Unit) {
        main.post {
            appContext = context.applicationContext
            voiceCallbacks += onResult
            if (refresh && !isSpeaking && tts != null) {
                val engine = tts
                tts = null
                ready = false
                appliedVoice = null
                try {
                    engine?.shutdown()
                } catch (_: Exception) {
                }
            }
            if (refresh) unusable = false
            when {
                tts != null && ready -> deliverVoices()
                tts == null && !unusable -> init()
                tts == null -> deliverVoices()
                // Moteur en cours de démarrage : onInit livrera la liste.
            }
        }
    }

    private fun deliverVoices() {
        val list = try {
            VoiceStyle.labels(
                localVoices.map { VoiceStyle.VoiceInfo(it.name, it.locale.country, it.quality) }
            ) { code ->
                if (code.isBlank()) "" else Locale("", code).getDisplayCountry(Locale.FRENCH)
            }
        } catch (_: Exception) {
            emptyList()
        }
        val callbacks = voiceCallbacks.toList()
        voiceCallbacks.clear()
        callbacks.forEach {
            try {
                it(list)
            } catch (_: Exception) {
            }
        }
    }

    /** Applique la voix réglée (ou l'automatique si elle n'est plus installée). */
    private fun applyVoice(engine: TextToSpeech) {
        val chosen = try {
            appConfig.ttsVoice
        } catch (_: Exception) {
            VoiceStyle.AUTO
        }
        val name = VoiceStyle.resolve(chosen, localVoices.map { it.name })
        val key = name ?: VoiceStyle.AUTO
        if (key == appliedVoice) return
        val voice = localVoices.firstOrNull { it.name == name }
            ?: localVoices.maxByOrNull { (if (it.locale.country == "FR") 1000 else 0) + it.quality }
        try {
            if (voice != null) {
                engine.voice = voice
                Timber.i("Synthèse vocale : voix locale %s%s", voice.name, if (name == null) " (auto)" else "")
            } else if (appliedVoice != null) {
                engine.setLanguage(Locale.FRANCE)
            }
            appliedVoice = key
        } catch (e: Exception) {
            Timber.w(e, "Synthèse vocale : voix %s impossible", voice?.name)
        }
    }

    private fun speakNow(engine: TextToSpeech, text: String) {
        stopPlayer()
        val context = appContext ?: return
        val rate = try {
            appConfig.ttsSpeechRate.coerceIn(MIN_RATE, MAX_RATE)
        } catch (_: Exception) {
            1f
        }
        isSpeaking = true
        currentText = text
        main.removeCallbacks(speakingTimeout)
        main.postDelayed(speakingTimeout, SPEAKING_TIMEOUT_MS)
        try {
            applyVoice(engine)
            engine.setPitch(
                try {
                    VoiceStyle.clampPitch(appConfig.ttsPitch)
                } catch (_: Exception) {
                    1f
                }
            )
            engine.setSpeechRate(rate)
            // Deux fichiers en alternance : jamais d'écriture sur un fichier en cours de lecture.
            fileIndex = (fileIndex + 1) % 2
            val file = File(context.cacheDir, "xw_tts_$fileIndex.wav")
            val id = FILE_PREFIX + SystemClock.elapsedRealtimeNanos()
            currentId = id
            val result = engine.synthesizeToFile(text, Bundle(), file, id)
            if (result != TextToSpeech.SUCCESS) speakDirect(engine, text)
        } catch (e: Exception) {
            Timber.w(e, "Synthèse vocale : fichier impossible, lecture directe")
            speakDirect(engine, text)
        }
    }

    /** Secours : lecture par le moteur lui-même (sans amplification). */
    private fun speakDirect(engine: TextToSpeech, text: String) {
        try {
            engine.setAudioAttributes(audioAttributes())
            val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volume()) }
            val id = DIRECT_PREFIX + SystemClock.elapsedRealtimeNanos()
            currentId = id
            val go = {
                if (currentId == id) {
                    requestFocus()
                    if (engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, id) != TextToSpeech.SUCCESS) {
                        finish()
                        toast(text)
                    }
                }
            }
            val ctx = appContext
            if (ctx != null && AudioRoute.useCallLink(ctx)) AudioRoute.whenLinkReady(ctx, "speak", go) else go()
        } catch (e: Exception) {
            Timber.w(e, "Synthèse vocale : lecture impossible")
            finish()
            toast(text)
        }
    }

    private fun onEngineDone(utteranceId: String?, ok: Boolean) {
        if (utteranceId == null || utteranceId != currentId) return
        when {
            utteranceId.startsWith(DIRECT_PREFIX) -> finish()
            ok -> playOrSend(File(appContext?.cacheDir, "xw_tts_$fileIndex.wav"))
            else -> tts?.let { speakDirect(it, currentText) } ?: finish()
        }
    }

    // ------------------------------------------------------------------ haut-parleur de la montre

    /** Phrase confiée à la montre (identifiant), en attente de « speak_done ». */
    private var watchId: String? = null

    /** Réglage « Voix de l'assistant sur » : montre si possible, sinon lecture ici (repli). */
    private fun playOrSend(file: File) {
        val ctx = appContext
        if (ctx == null || !com.xtremwheel.euc.companion.WatchLink.useWatchSpeaker(ctx)) {
            play(file)
            return
        }
        val id = currentId
        watchId = id
        com.xtremwheel.euc.companion.WatchLink.sendAudio(ctx, file) { sent ->
            main.post {
                if (currentId != id) return@post
                if (!sent) {
                    Timber.i("Synthèse vocale : montre injoignable, lecture sur le téléphone")
                    watchId = null
                    play(file)
                    return@post
                }
                // Sécurité si « speak_done » se perd : durée du son + marge.
                val duration = try {
                    val header = ByteArray(44)
                    file.inputStream().use { it.read(header) }
                    com.xtremwheel.euc.companion.WatchLink.wavDurationMs(header, file.length())
                } catch (_: Exception) {
                    0L
                }
                main.removeCallbacks(speakingTimeout)
                main.postDelayed(speakingTimeout, (if (duration > 0) duration else 8000L) + 4000L)
            }
        }
    }

    /** La montre a fini de jouer la phrase (ou son appli s'est fermée). */
    fun onWatchDone() {
        main.post {
            if (watchId != null && watchId == currentId) {
                watchId = null
                finish()
            }
        }
    }

    // ------------------------------------------------------------------ lecture amplifiée

    private fun play(file: File) {
        stopPlayer()
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(audioAttributes())
            mp.setDataSource(file.path)
            val ctx = appContext
            if (ctx != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // Oreillette / intercom ou haut-parleur selon « Sortie du son ».
                AudioRoute.preferredDevice(ctx)?.let { mp.setPreferredDevice(it) }
            }
            mp.setOnPreparedListener { p ->
                if (player !== p) return@setOnPreparedListener
                val v = volume()
                p.setVolume(v, v)
                applyBoost(p.audioSessionId)
                val start = {
                    if (player === p) {
                        requestFocus()
                        p.start()
                    }
                }
                if (ctx != null && AudioRoute.useCallLink(ctx)) AudioRoute.whenLinkReady(ctx, "speak", start) else start()
            }
            mp.setOnCompletionListener { p -> if (player === p) finish() }
            mp.setOnErrorListener { p, what, extra ->
                Timber.w("Synthèse vocale : erreur lecteur %d/%d", what, extra)
                if (player === p) {
                    stopPlayer()
                    tts?.let { speakDirect(it, currentText) } ?: finish()
                }
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            Timber.w(e, "Synthèse vocale : lecteur indisponible")
            stopPlayer()
            tts?.let { speakDirect(it, currentText) } ?: finish()
        }
    }

    /** Amplification avec limiteur intégré (pas d'écrêtage brutal). */
    private fun applyBoost(sessionId: Int) {
        val db = try {
            appConfig.ttsBoostDb.coerceIn(0f, MAX_BOOST_DB)
        } catch (_: Exception) {
            0f
        }
        if (db <= 0f) return
        try {
            enhancer = LoudnessEnhancer(sessionId).apply {
                setTargetGain((db * 100).toInt()) // millibels
                enabled = true
            }
        } catch (e: Exception) {
            Timber.w(e, "Synthèse vocale : amplification indisponible")
        }
    }

    private fun stopPlayer() {
        val mp = player
        player = null
        try {
            enhancer?.release()
        } catch (_: Exception) {
        }
        enhancer = null
        try {
            mp?.stop()
        } catch (_: Exception) {
        }
        try {
            mp?.release()
        } catch (_: Exception) {
        }
    }

    /** Fin de la phrase (ou abandon) : libère le lecteur et le focus audio. */
    private fun finish() {
        main.removeCallbacks(speakingTimeout)
        stopPlayer()
        if (isSpeaking) lastEndAt = SystemClock.elapsedRealtime()
        currentId = null
        isSpeaking = false
        abandonFocus()
        AudioRoute.release("speak")
        main.removeCallbacks(idleShutdown)
        main.postDelayed(idleShutdown, IDLE_SHUTDOWN_MS)
    }

    // ------------------------------------------------------------------ réglages audio

    private fun volume(): Float = try {
        (appConfig.ttsVolume / 100f).coerceIn(0.1f, 1f)
    } catch (_: Exception) {
        1f
    }

    /** Canal choisi : Média (défaut), Guidage GPS ou Alarme. */
    private fun usage(): Int = when (try {
        appConfig.ttsOutput
    } catch (_: Exception) {
        "media"
    }) {
        "guidance" -> AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
        "alarm" -> AudioAttributes.USAGE_ALARM
        else -> AudioAttributes.USAGE_MEDIA
    }

    private fun audioAttributes(): AudioAttributes = AudioAttributes.Builder()
        // Oreillette / intercom en liaison « appel » Bluetooth : usage voix (voir AudioRoute).
        .setUsage(appContext?.let { AudioRoute.usage(it, usage()) } ?: usage())
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun audioManager(): AudioManager? =
        appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private fun requestFocus() {
        val am = audioManager() ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                    .setAudioAttributes(audioAttributes())
                    .build()
                focusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonFocus() {
        val am = audioManager() ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
    }

    private fun toast(text: String) {
        val context = appContext ?: return
        main.post {
            try {
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
            }
        }
    }
}
