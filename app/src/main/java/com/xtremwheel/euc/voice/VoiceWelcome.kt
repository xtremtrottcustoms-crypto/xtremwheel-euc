package com.xtremwheel.euc.voice

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import com.xtremwheel.euc.AppConfig
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber

/**
 * Message vocal à l'ouverture de l'appli (Xtremwheel EUC).
 *
 * - Seulement à une vraie ouverture : pas si l'appli a été quittée il y a moins de
 *   [ABSENCE_MS] (retour rapide, rotation d'écran, réglages Android…).
 * - Silencieux si : réglage désactivé, « Réponses parlées » désactivées, téléphone en mode
 *   silencieux ou vibreur, ou l'assistant parle déjà.
 * - Les [HINT_COUNT] premières fois, astuce « Appuie sur le micro pour me parler » (si le bouton
 *   micro est affiché).
 * Le texte vient de [VoiceChat.openingGreeting] (heure, prénom, ton, météo).
 */
object VoiceWelcome : KoinComponent {

    private val appConfig: AppConfig get() = get()

    const val ABSENCE_MS = 30 * 60_000L
    const val HINT_COUNT = 3
    /** Laisse l'écran s'afficher (et la météo en cache se charger) avant de parler. */
    private const val DELAY_MS = 2500L
    private const val PREFS = "xtremwheel_voice_welcome"
    private const val KEY_LAST_SEEN = "last_seen"
    private const val KEY_HINTS = "hints"

    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    /** Faut-il saluer ? [lastSeen] = dernière fois où l'appli était à l'écran (0 = jamais). */
    fun shouldGreet(now: Long, lastSeen: Long): Boolean =
        lastSeen <= 0L || now - lastSeen >= ABSENCE_MS || now < lastSeen

    fun onAppResumed(context: Context) {
        try {
            val app = context.applicationContext
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val now = System.currentTimeMillis()
            val greet = shouldGreet(now, prefs.getLong(KEY_LAST_SEEN, 0L))
            prefs.edit().putLong(KEY_LAST_SEEN, now).apply()
            if (!greet || !appConfig.voiceWelcome) return
            cancel()
            val task = Runnable {
                pending = null
                speak(app)
            }
            pending = task
            main.postDelayed(task, DELAY_MS)
        } catch (e: Exception) {
            Timber.w(e, "Message d'ouverture impossible")
        }
    }

    fun onAppStopped(context: Context) {
        cancel()
        try {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putLong(KEY_LAST_SEEN, System.currentTimeMillis()).apply()
        } catch (_: Exception) {
        }
    }

    private fun cancel() {
        pending?.let { main.removeCallbacks(it) }
        pending = null
    }

    private fun speak(context: Context) {
        try {
            if (!appConfig.voiceWelcome || !appConfig.ttsEnabled) return
            if (VoiceSpeaker.isSpeaking) return
            val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            if (audio != null && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
                Timber.i("Message d'ouverture : téléphone en silencieux, rien dit")
                return
            }
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val hints = prefs.getInt(KEY_HINTS, 0)
            val hint = hints < HINT_COUNT && appConfig.voiceMicButton
            val text = VoiceChatSession.openingGreeting(context, hint)
            if (hint) prefs.edit().putInt(KEY_HINTS, hints + 1).apply()
            VoiceSpeaker.say(context, text, true)
        } catch (e: Exception) {
            Timber.w(e, "Message d'ouverture impossible")
        }
    }
}
