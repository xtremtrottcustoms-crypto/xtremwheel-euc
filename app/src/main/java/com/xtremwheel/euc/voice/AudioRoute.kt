package com.xtremwheel.euc.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.xtremwheel.euc.AppConfig
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber

/**
 * Où sortent la voix, les réponses et les bips d'alarme, et quel micro écoute l'assistant
 * (oreillette, casque, intercom de moto/gyroroue en Bluetooth…).
 *
 * Sortie ([AppConfig.audioOutput]) :
 * - `auto` : appareil Bluetooth audio connecté (oreillette, intercom gérant la musique), sinon
 *   haut-parleur — même avec le canal « Alarme », qui sinon sonne aussi sur le haut-parleur ;
 * - `bt_call` : liaison « appel » Bluetooth (SCO / LE Audio) vers l'oreillette ou l'intercom, pour
 *   les appareils qui ne reçoivent pas la musique, ou pendant la musique / l'intercom de groupe ;
 * - `speaker` : toujours le haut-parleur du téléphone.
 *
 * Micro ([AppConfig.voiceMic]) : `auto` = celui de l'oreillette / intercom quand il y en a un (ouvre
 * la liaison « appel » pendant l'écoute), sinon celui de la montre pour un geste fait sur la montre ;
 * `watch` = celui de la montre pour les gestes de la montre ; `phone` = celui du téléphone ;
 * `headset` = celui des écouteurs / de l'intercom toujours (téléphone s'ils sont débranchés).
 * Écouteurs filaires (jack, USB-C) : comptés comme des écouteurs (Android prend leur micro tout seul).
 *
 * La liaison « appel » est partagée (écoute, réponse, alarme) et fermée quelques secondes après sa
 * dernière utilisation. Elle n'est jamais ouverte pendant un vrai appel téléphonique.
 */
object AudioRoute : KoinComponent {
    private val appConfig: AppConfig by inject()
    private val main = Handler(Looper.getMainLooper())

    /** Délai d'établissement de la liaison Bluetooth « appel » (SCO) avant de parler / d'écouter. */
    private const val LINK_SETUP_MS = 1_300L
    /** Liaison gardée après la dernière utilisation (évite les coupures entre écoute et réponse). */
    private const val LINK_LINGER_MS = 4_000L

    private val holders = HashSet<String>()
    private var linkOn = false
    private var linkReadyAt = 0L
    private var appContext: Context? = null

    // ------------------------------------------------------------------ réglages

    private fun output(): String = try { appConfig.audioOutput } catch (_: Exception) { "auto" }
    private fun mic(): String = try { appConfig.voiceMic } catch (_: Exception) { "auto" }

    private fun am(context: Context) = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    // ------------------------------------------------------------------ appareils

    private val BT_MEDIA_TYPES: Set<Int> = buildSet {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) add(AudioDeviceInfo.TYPE_HEARING_AID)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            add(AudioDeviceInfo.TYPE_BLE_HEADSET); add(AudioDeviceInfo.TYPE_BLE_SPEAKER)
        }
    }
    private val BT_CALL_TYPES: Set<Int> = buildSet {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_SCO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    private fun outputs(context: Context): Array<AudioDeviceInfo> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) am(context)?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) ?: emptyArray()
        else emptyArray()

    /** Oreillette / intercom en Bluetooth « musique » (A2DP, LE Audio…). */
    private fun btMediaDevice(context: Context): AudioDeviceInfo? = outputs(context).firstOrNull { it.type in BT_MEDIA_TYPES }

    /** Oreillette / intercom capable d'une liaison « appel » (voix + micro). */
    private fun btCallDevice(context: Context): AudioDeviceInfo? {
        val am = am(context) ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.availableCommunicationDevices.firstOrNull { it.type in BT_CALL_TYPES }
        } else {
            outputs(context).firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
                ?: if (am.isBluetoothScoAvailableOffCall && btMediaDevice(context) != null) btMediaDevice(context) else null
        }
    }

    private fun speakerDevice(context: Context): AudioDeviceInfo? =
        outputs(context).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

    private val WIRED_TYPES: Set<Int> = buildSet {
        add(AudioDeviceInfo.TYPE_WIRED_HEADSET); add(AudioDeviceInfo.TYPE_WIRED_HEADPHONES)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) add(AudioDeviceInfo.TYPE_USB_HEADSET)
    }

    /** Écouteurs / casque filaires (jack ou USB-C). */
    private fun wiredDevice(context: Context): AudioDeviceInfo? = outputs(context).firstOrNull { it.type in WIRED_TYPES }

    /** Écouteurs ou intercom (Bluetooth ou filaires) connectés : nom, ou null. */
    fun headsetName(context: Context): String? =
        bluetoothDeviceName(context) ?: wiredDevice(context)?.let { dev ->
            dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Écouteurs filaires"
        }

    /** Un appareil audio Bluetooth (oreillette, intercom…) est-il connecté ? (affichage des réglages) */
    fun bluetoothDeviceName(context: Context): String? =
        (btMediaDevice(context) ?: btCallDevice(context))?.productName?.toString()?.takeIf { it.isNotBlank() }

    // ------------------------------------------------------------------ choix pour un son

    /** La voix / les bips doivent-ils passer par la liaison « appel » Bluetooth ? */
    fun useCallLink(context: Context): Boolean =
        (output() == "bt_call" || linkOn) && output() != "speaker" && btCallDevice(context) != null

    /** L'assistant doit-il écouter avec le micro de l'oreillette / intercom ? */
    fun useBluetoothMic(context: Context): Boolean =
        useHeadsetMic(mic(), btCallDevice(context) != null)

    /**
     * (code pur, testé) Micro de l'intercom Bluetooth pour une écoute faite par le téléphone : tous
     * les modes sauf « Téléphone » (en « Montre », le téléphone n'écoute qu'en secours).
     */
    fun useHeadsetMic(mic: String, btMic: Boolean): Boolean = btMic && mic != "phone"

    /**
     * Geste « écoute vocale » fait sur la montre : écouter avec le micro de la montre ?
     * `watch` : toujours ; `auto` : oui sauf si une oreillette / intercom a un micro ; `phone` : non.
     */
    fun useWatchMic(context: Context): Boolean =
        watchMicFor(mic(), btCallDevice(context) != null || wiredDevice(context) != null)

    /** (code pur, testé) `watch` : toujours ; `auto` : sauf écouteurs / intercom ; sinon non. */
    fun watchMicFor(mic: String, headset: Boolean): Boolean = when (mic) {
        "watch" -> true
        "auto" -> !headset
        else -> false
    }

    /** Usage audio à employer à la place de [default] (voix « appel » si liaison Bluetooth). */
    fun usage(context: Context, default: Int): Int =
        if (useCallLink(context)) AudioAttributes.USAGE_VOICE_COMMUNICATION else default

    /**
     * Appareil de sortie imposé au lecteur (null = laisser Android choisir) : haut-parleur pour
     * `speaker`, oreillette / intercom « musique » pour `auto`.
     */
    fun preferredDevice(context: Context): AudioDeviceInfo? = when {
        useCallLink(context) -> null
        output() == "speaker" -> speakerDevice(context)
        else -> btMediaDevice(context)
    }

    // ------------------------------------------------------------------ liaison « appel »

    /**
     * Ouvre (ou garde) la liaison « appel » Bluetooth pour [holder] puis lance [block] quand elle est
     * prête (immédiatement si elle l'est déjà). Sans appareil compatible, [block] part tout de suite.
     */
    fun whenLinkReady(context: Context, holder: String, block: () -> Unit) {
        main.post {
            if (!acquire(context, holder)) { block(); return@post }
            val wait = linkReadyAt - SystemClock.elapsedRealtime()
            if (wait <= 0) block() else main.postDelayed({ block() }, wait)
        }
    }

    /** Ouvre la liaison pour [holder] ; faux si impossible (pas d'appareil, appel en cours…). */
    fun acquire(context: Context, holder: String): Boolean {
        val am = am(context) ?: return false
        appContext = context.applicationContext
        main.removeCallbacks(closeLink)
        if (linkOn) { holders.add(holder); return true }
        if (am.mode == AudioManager.MODE_IN_CALL || am.mode == AudioManager.MODE_RINGTONE) return false
        val device = btCallDevice(context) ?: return false
        return try {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.setCommunicationDevice(device)
            } else {
                @Suppress("DEPRECATION")
                am.startBluetoothSco()
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = true
                true
            }
            if (!ok) { am.mode = AudioManager.MODE_NORMAL; return false }
            linkOn = true
            linkReadyAt = SystemClock.elapsedRealtime() + LINK_SETUP_MS
            holders.add(holder)
            Timber.i("[audio] liaison Bluetooth « appel » ouverte (%s) vers %s", holder, device.productName)
            true
        } catch (e: Exception) {
            Timber.w(e, "[audio] liaison Bluetooth « appel » impossible")
            try { am.mode = AudioManager.MODE_NORMAL } catch (_: Exception) { }
            false
        }
    }

    /** Libère la liaison pour [holder] ; fermée quelques secondes après le dernier utilisateur. */
    fun release(holder: String) {
        main.post {
            if (!holders.remove(holder) || holders.isNotEmpty() || !linkOn) return@post
            main.removeCallbacks(closeLink)
            main.postDelayed(closeLink, LINK_LINGER_MS)
        }
    }

    /** La liaison est-elle établie (prête pour écouter / parler) ? */
    fun linkReady(): Boolean = linkOn && SystemClock.elapsedRealtime() >= linkReadyAt

    private val closeLink = Runnable {
        if (holders.isNotEmpty() || !linkOn) return@Runnable
        val am = appContext?.let { am(it) } ?: return@Runnable
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                am.clearCommunicationDevice()
            } else {
                @Suppress("DEPRECATION")
                am.isBluetoothScoOn = false
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
            }
            if (am.mode == AudioManager.MODE_IN_COMMUNICATION) am.mode = AudioManager.MODE_NORMAL
        } catch (e: Exception) {
            Timber.w(e, "[audio] fermeture de la liaison")
        }
        linkOn = false
        Timber.i("[audio] liaison Bluetooth « appel » fermée")
    }
}
