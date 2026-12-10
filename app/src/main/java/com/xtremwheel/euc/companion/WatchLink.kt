package com.xtremwheel.euc.companion

import android.content.Context
import com.google.android.gms.wearable.Wearable
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.shared.Constants
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber
import java.io.File

/**
 * Micro et haut-parleur de la montre pour l'assistant (Xtremwheel EUC).
 *
 * - La montre (app ≥ 1.0.8) annonce ce qu'elle sait faire à chaque ouverture : écoute directe
 *   (SpeechRecognizer, sans l'écran Google), haut-parleur, micro autorisé. Elle prévient aussi
 *   quand son appli se ferme. Une ancienne app montre n'annonce rien : rien ne change pour elle.
 * - Écoute continue par la montre : seulement avec « Micro de l'assistant = Montre », une écoute
 *   directe disponible et l'appli montre ouverte. Sinon, le téléphone écoute (aucun trou).
 * - Voix sur la montre : le téléphone synthétise la phrase (même voix, mêmes réglages) et envoie
 *   le WAV par un canal Wear OS ; la montre le joue puis répond « speak_done ».
 * Tout passe par [WearOs] (bouton montre activé) : [sender] est null sinon.
 */
object WatchLink : KoinComponent {

    private val appConfig: AppConfig get() = get()

    /** Envoi d'un message à la montre (fourni par WearOs une fois la montre connectée). */
    @Volatile
    var sender: ((String) -> Unit)? = null

    @Volatile var capsKnown = false; private set
    @Volatile var directAvailable = false; private set
    @Volatile var speaker = false; private set
    @Volatile var micGranted = false; private set
    @Volatile var watchOpen = false; private set
    /** Échec d'écoute continue signalé par la montre : plus d'essai jusqu'à sa prochaine annonce. */
    @Volatile var loopBlocked: String? = null; private set

    // ------------------------------------------------------------------ état de la montre

    /** Annonce reçue de la montre : "voice_caps|direct|speaker|mic". */
    fun onCaps(text: String) {
        val p = parseCaps(text) ?: return
        capsKnown = true
        directAvailable = p[0]
        speaker = p[1]
        micGranted = p[2]
        watchOpen = true
        loopBlocked = null
        Timber.i("[wear] montre : écoute directe %s, haut-parleur %s, micro %s", p[0], p[1], p[2])
    }

    fun onClosed() {
        watchOpen = false
    }

    fun onLoopFail(reason: String) {
        loopBlocked = reason
    }

    /** Dernier code d'erreur de reconnaissance annoncé par la montre (0 = aucun). */
    @Volatile var lastError: Int = 0

    fun onError(text: String) {
        lastError = text.toIntOrNull() ?: 0
        Timber.i("[wear] montre : erreur de reconnaissance %s", text)
    }

    /** "error:13" → 13 ; null sans code. (code pur, testé) */
    fun errorCode(reason: String?): Int? =
        reason?.takeIf { it.startsWith("error:") }?.removePrefix("error:")?.toIntOrNull()?.takeIf { it != 0 }

    /** Montre déconnectée / bouton montre coupé. */
    fun onDisconnected() {
        sender = null
        watchOpen = false
    }

    /** "voice_caps|1|0|1" → [vrai, faux, vrai] ; null si illisible. (code pur, testé) */
    fun parseCaps(text: String): List<Boolean>? {
        if (!text.startsWith(Constants.wearOsVoiceCapsPrefix)) return null
        val parts = text.removePrefix(Constants.wearOsVoiceCapsPrefix).split("|")
        if (parts.size < 3) return null
        return parts.take(3).map { it.trim() == "1" }
    }

    private fun reachable() = sender != null && capsKnown && watchOpen

    // ------------------------------------------------------------------ écoute

    fun watchMode(): String = try { appConfig.voiceWatchMode } catch (_: Exception) { "auto" }

    /** L'écoute continue peut-elle passer par la montre maintenant ? */
    fun canLoop(): Boolean {
        val mic = try { appConfig.voiceMic } catch (_: Exception) { "auto" }
        return loopAllowed(mic, watchMode(), reachable(), directAvailable, loopBlocked != null)
    }

    /** (code pur, testé) Micro réglé sur la montre, méthode directe possible, montre prête. */
    fun loopAllowed(mic: String, mode: String, reachable: Boolean, direct: Boolean, blocked: Boolean): Boolean =
        mic == "watch" && mode != "google" && reachable && direct && !blocked

    /** Pourquoi l'écoute continue ne passe pas par la montre (null si elle le peut ou n'est pas demandée). */
    fun loopRefusal(): String? {
        val mic = try { appConfig.voiceMic } catch (_: Exception) { "auto" }
        if (mic != "watch") return null
        return when {
            watchMode() == "google" -> null
            sender == null || !capsKnown -> "disconnected"
            !watchOpen -> "closed"
            !directAvailable -> "unavailable"
            loopBlocked != null -> loopBlocked
            else -> null
        }
    }

    fun startLoop() = sender?.invoke(Constants.wearOsVoiceLoopOnMessage)
    fun stopLoop() = sender?.invoke(Constants.wearOsVoiceLoopOffMessage)

    // ------------------------------------------------------------------ haut-parleur

    /** Les phrases doivent-elles sortir par la montre ? (repli téléphone sinon) */
    fun useWatchSpeaker(context: Context): Boolean {
        val out = try { appConfig.voiceOutput } catch (_: Exception) { "phone" }
        return speakerAllowed(out, reachable() && speaker,
            com.xtremwheel.euc.voice.AudioRoute.headsetName(context) != null)
    }

    /** (code pur, testé) Une oreillette / un intercom reste prioritaire en automatique. */
    fun speakerAllowed(output: String, watchReady: Boolean, bluetoothHeadset: Boolean): Boolean = when (output) {
        "watch" -> watchReady
        "auto" -> watchReady && !bluetoothHeadset
        else -> false
    }

    /** Durée d'un WAV PCM d'après son en-tête (ms), 0 si inconnue. (code pur, testé) */
    fun wavDurationMs(header: ByteArray, totalBytes: Long): Long {
        if (header.size < 44 || totalBytes <= 44) return 0
        val byteRate = (header[28].toInt() and 0xFF) or ((header[29].toInt() and 0xFF) shl 8) or
                ((header[30].toInt() and 0xFF) shl 16) or ((header[31].toInt() and 0xFF) shl 24)
        if (byteRate <= 0) return 0
        return (totalBytes - 44) * 1000L / byteRate
    }

    /**
     * Envoie le son à la montre. [onSent] (fil quelconque) : vrai si tout a été transmis ; la fin
     * de lecture arrive ensuite par « speak_done » ([com.xtremwheel.euc.voice.VoiceSpeaker.onWatchDone]).
     */
    fun sendAudio(context: Context, file: File, onSent: (Boolean) -> Unit) {
        val app = context.applicationContext
        val bytes = try { file.readBytes() } catch (e: Exception) { onSent(false); return }
        Wearable.getNodeClient(app).connectedNodes
            .addOnSuccessListener { nodes ->
                val node = nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull()
                if (node == null) { onSent(false); return@addOnSuccessListener }
                val channels = Wearable.getChannelClient(app)
                channels.openChannel(node.id, Constants.wearOsSpeakPath)
                    .addOnSuccessListener { channel ->
                        channels.getOutputStream(channel)
                            .addOnSuccessListener { out ->
                                Thread {
                                    val ok = try {
                                        out.use { it.write(bytes); it.flush() }
                                        true
                                    } catch (e: Exception) {
                                        Timber.w(e, "[wear] envoi du son impossible")
                                        false
                                    }
                                    onSent(ok)
                                }.start()
                            }
                            .addOnFailureListener { onSent(false) }
                    }
                    .addOnFailureListener { onSent(false) }
            }
            .addOnFailureListener { onSent(false) }
    }

    fun stopSpeaking() = sender?.invoke(Constants.wearOsSpeakStopMessage)
}
