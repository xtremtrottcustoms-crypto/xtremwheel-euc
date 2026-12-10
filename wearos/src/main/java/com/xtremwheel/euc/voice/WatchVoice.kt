package com.xtremwheel.euc.voice

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.xtremwheel.euc.shared.Constants
import com.xtremwheel.euc.utils.CommonUtils.Companion.sendMessage
import com.xtremwheel.euc.utils.CommonUtils.Companion.vibrate
import java.io.File

/**
 * Micro et haut-parleur de la montre pour l'assistant du téléphone (Xtremwheel EUC, montre ≥ 1.0.8).
 *
 * - Écoute directe : SpeechRecognizer de la montre (sans l'écran Google) si elle le propose ;
 *   méthode choisie sur le téléphone (« auto », « direct », « google »), reçue avec le thème.
 * - Écoute en boucle (écoute continue par la montre) : tant que l'appli montre est ouverte ;
 *   les phrases partent au téléphone, qui répond. En pause pendant que la montre parle.
 * - Haut-parleur : le téléphone envoie le son de la phrase par un canal Wear OS ; la montre le joue
 *   puis répond « speak_done ». Une nouvelle phrase remplace la précédente (pas de « done » pour
 *   celle interrompue).
 * Toutes les méthodes s'appellent sur le fil principal.
 */
class WatchVoice(private val activity: Activity) {

    companion object {
        const val REQUEST_MIC = 42
        private const val TAG = "XwWearVoice"
        private const val RESTART_MS = 400L
        private const val MAX_ERRORS = 8
        private const val MAX_RESTART_MS = 5_000L
        private const val PREFS = "xw_watch_voice"
        private const val KEY_ONLINE = "online"
        /** Ce qui est entendu pendant / juste après une phrase jouée par la montre est ignoré. */
        private const val ECHO_MS = 1000L
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var loop = false
    private var onceListening = false
    private var listening = false
    private var errors = 0
    /** Dernier code d'erreur de la reconnaissance (envoyé au téléphone avec l'échec). */
    private var lastError = 0
    /**
     * Hors ligne d'abord ; si la montre n'a pas la langue hors ligne (fréquent sur Galaxy Watch),
     * reconnaissance en ligne, mémorisée pour les fois suivantes.
     */
    private val prefs by lazy { activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private var online: Boolean
        get() = prefs.getBoolean(KEY_ONLINE, false)
        set(v) { prefs.edit().putBoolean(KEY_ONLINE, v).apply() }
    private var pendingOnce = false
    private var pendingLoop = false
    private var player: MediaPlayer? = null
    private var playingUntilEcho = 0L
    private var open = false
    /** Méthode d'écoute réglée sur le téléphone. */
    var mode: String = "auto"

    /** Fallback « écran Google » fourni par l'activité (RecognizerIntent). */
    var googleInput: (() -> Unit)? = null

    // ------------------------------------------------------------------ capacités

    fun directAvailable(): Boolean = hasMic() && try {
        SpeechRecognizer.isRecognitionAvailable(activity)
    } catch (_: Exception) {
        false
    }

    private fun hasMic() = activity.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)

    fun micGranted(): Boolean =
        activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun hasSpeaker(): Boolean = try {
        val am = activity.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    } catch (_: Exception) {
        false
    }

    /** Annonce au téléphone ce que la montre sait faire. */
    fun sendCaps() {
        fun b(v: Boolean) = if (v) "1" else "0"
        sendMessage(activity, Constants.wearOsVoiceCapsPrefix +
                "${b(directAvailable())}|${b(hasSpeaker())}|${b(micGranted())}")
    }

    fun onResume() {
        open = true
        sendCaps()
    }

    fun onPause() {
        open = false
        stopLoop(notify = false)
        stopPlayer(sendDone = true)
        sendMessage(activity, Constants.wearOsVoiceClosedMessage)
    }

    // ------------------------------------------------------------------ écoute ponctuelle

    /** Geste « Écoute vocale » fait sur la montre : directe si permis, sinon écran Google. */
    fun startOnce() {
        val direct = mode != "google" && directAvailable()
        if (direct) {
            if (!micGranted()) {
                pendingOnce = true
                activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
                sendMessage(activity, Constants.wearOsVoiceAckMessage)
                return
            }
            sendMessage(activity, Constants.wearOsVoiceAckMessage)
            // Geste pris en compte : même petite vibration que l'écran Google.
            vibrate(activity, longArrayOf(0, 30))
            if (loop) return // la boucle écoute déjà : la phrase partira par elle
            onceListening = true
            listen()
            return
        }
        if (mode == "direct") {
            // Directe imposée mais impossible : le téléphone écoute à la place.
            sendMessage(activity, Constants.wearOsVoiceUnavailableMessage)
            return
        }
        googleInput?.invoke() ?: sendMessage(activity, Constants.wearOsVoiceUnavailableMessage)
    }

    // ------------------------------------------------------------------ écoute en boucle

    fun startLoop() {
        if (mode == "google" || !directAvailable()) {
            sendMessage(activity, Constants.wearOsVoiceLoopFailPrefix + "unavailable")
            return
        }
        if (!micGranted()) {
            pendingLoop = true
            activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
            sendMessage(activity, Constants.wearOsVoiceLoopFailPrefix + "permission")
            return
        }
        loop = true
        errors = 0
        if (!listening) listen()
    }

    fun stopLoop(notify: Boolean = false) {
        loop = false
        main.removeCallbacksAndMessages(null)
        if (!onceListening) destroyRecognizer()
        if (notify) sendMessage(activity, Constants.wearOsVoiceClosedMessage)
    }

    /** Réponse à la demande d'autorisation micro de la montre. */
    fun onPermissionResult(granted: Boolean) {
        val once = pendingOnce
        pendingOnce = false
        pendingLoop = false
        sendCaps() // le téléphone relance l'écoute continue sur la montre s'il le souhaite
        if (granted && once) {
            onceListening = true
            listen()
        } else if (!granted && once) {
            sendMessage(activity, Constants.wearOsVoiceUnavailableMessage)
        }
    }

    // ------------------------------------------------------------------ moteur

    private fun listen() {
        if (!open) return
        if (player != null) {
            // La montre parle : on réécoute après la phrase (sinon elle s'entendrait).
            main.postDelayed({ listen() }, 300L)
            return
        }
        try {
            val rec = recognizer ?: SpeechRecognizer.createSpeechRecognizer(activity).also {
                it.setRecognitionListener(listener)
                recognizer = it
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, !online)
            }
            listening = true
            rec.startListening(intent)
        } catch (e: Exception) {
            Log.w(TAG, "écoute impossible", e)
            listening = false
            destroyRecognizer()
            onFatal()
        }
    }

    private fun destroyRecognizer() {
        listening = false
        val rec = recognizer ?: return
        recognizer = null
        try { rec.cancel() } catch (_: Exception) {}
        try { rec.destroy() } catch (_: Exception) {}
    }

    private fun next() {
        listening = false
        if (onceListening) {
            onceListening = false
            if (!loop) destroyRecognizer()
        }
        // Après des erreurs : délai croissant (0,4 s, 0,8 s, 1,6 s… 5 s max) avant de réessayer.
        val wait = if (errors == 0) RESTART_MS else minOf(MAX_RESTART_MS, RESTART_MS shl minOf(errors, 4))
        if (loop && open) main.postDelayed({ if (loop && !listening) listen() }, wait)
    }

    private fun onFatal() {
        if (lastError != 0) sendMessage(activity, Constants.wearOsVoiceErrorPrefix + lastError)
        if (onceListening) {
            onceListening = false
            sendMessage(activity, Constants.wearOsVoiceUnavailableMessage)
        }
        if (loop) {
            loop = false
            sendMessage(activity, Constants.wearOsVoiceLoopFailPrefix + "error:" + lastError)
        }
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onResults(results: Bundle?) {
            errors = 0
            val phrases = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                .map { it.replace('\n', ' ').trim() }.filter { it.isNotEmpty() }
            val echo = player != null || SystemClock.elapsedRealtime() < playingUntilEcho
            if (phrases.isNotEmpty() && !echo) {
                val joined = phrases.joinToString("\n")
                if (onceListening) sendMessage(activity, Constants.wearOsVoiceTextPrefix + joined)
                else if (loop) sendMessage(activity, Constants.wearOsVoiceLoopTextPrefix + joined)
            }
            next()
        }

        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> next()
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    destroyRecognizer()
                    if (loop) {
                        loop = false
                        sendMessage(activity, Constants.wearOsVoiceLoopFailPrefix + "permission")
                    }
                    if (onceListening) {
                        onceListening = false
                        sendMessage(activity, Constants.wearOsVoiceUnavailableMessage)
                    }
                }
                else -> {
                    destroyRecognizer()
                    lastError = error
                    Log.w(TAG, "reconnaissance : erreur $error (en ligne : $online)")
                    if (!online) {
                        // Langue hors ligne absente / indisponible ou refus du mode hors ligne :
                        // on repasse aussitôt en ligne, sans compter l'erreur.
                        online = true
                        listening = false
                        main.postDelayed({ if ((loop || onceListening) && !listening) listen() }, RESTART_MS)
                        return
                    }
                    errors++
                    if (errors >= MAX_ERRORS || onceListening) onFatal()
                    else next()
                }
            }
        }
    }

    // ------------------------------------------------------------------ haut-parleur

    private val channelCallback = object : ChannelClient.ChannelCallback() {
        override fun onChannelOpened(channel: ChannelClient.Channel) {
            if (channel.path != Constants.wearOsSpeakPath) return
            val client = Wearable.getChannelClient(activity)
            client.getInputStream(channel).addOnSuccessListener { input ->
                Thread {
                    val file = File(activity.cacheDir, "xw_watch_speak_${SystemClock.elapsedRealtime()}.wav")
                    val ok = try {
                        input.use { inp -> file.outputStream().use { inp.copyTo(it) } }
                        file.length() > 44
                    } catch (e: Exception) {
                        Log.w(TAG, "son illisible", e)
                        false
                    }
                    try { client.close(channel) } catch (_: Exception) {}
                    main.post {
                        if (ok && open) play(file)
                        else {
                            file.delete()
                            sendMessage(activity, Constants.wearOsSpeakDoneMessage)
                        }
                    }
                }.start()
            }.addOnFailureListener { sendMessage(activity, Constants.wearOsSpeakDoneMessage) }
        }
    }

    fun registerChannel() {
        Wearable.getChannelClient(activity).registerChannelCallback(channelCallback)
    }

    fun unregisterChannel() {
        Wearable.getChannelClient(activity).unregisterChannelCallback(channelCallback)
    }

    private fun play(file: File) {
        // Une nouvelle phrase remplace la précédente, sans « done » pour celle interrompue.
        stopPlayer(sendDone = false)
        // Le micro se tait pendant que la montre parle.
        if (listening) destroyRecognizer()
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            mp.setDataSource(file.path)
            mp.setOnPreparedListener { if (player === it) it.start() }
            mp.setOnCompletionListener { if (player === it) endPlayback(file) }
            mp.setOnErrorListener { p, _, _ ->
                if (player === p) endPlayback(file)
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            Log.w(TAG, "lecture impossible", e)
            endPlayback(file)
        }
    }

    private fun endPlayback(file: File) {
        stopPlayer(sendDone = false)
        file.delete()
        playingUntilEcho = SystemClock.elapsedRealtime() + ECHO_MS
        sendMessage(activity, Constants.wearOsSpeakDoneMessage)
        if (loop && !listening) main.postDelayed({ if (loop && !listening) listen() }, ECHO_MS)
    }

    /** Coupe la phrase en cours (demande du téléphone, fermeture de l'appli). */
    fun stopPlayer(sendDone: Boolean) {
        val mp = player ?: return
        player = null
        try { mp.stop() } catch (_: Exception) {}
        try { mp.release() } catch (_: Exception) {}
        if (sendDone) sendMessage(activity, Constants.wearOsSpeakDoneMessage)
    }
}
