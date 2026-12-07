package com.xtremwheel.euc.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import com.xtremwheel.euc.WheelData
import com.xtremwheel.euc.utils.Constants.WHEEL_TYPE
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber

/**
 * Actions tactiles configurables (Xtremwheel EUC) : simple tap, double tap et appui long,
 * sur l'écran principal du téléphone et de la montre. Les choix sont dans les paramètres
 * (une seule configuration, appliquée aux deux appareils : la montre envoie le geste,
 * le téléphone exécute l'action).
 */
object TapActions : KoinComponent {
    // Résolus à chaque appel (singleton objet : pas d'instance figée).
    private val appConfig: AppConfig get() = get()
    private val notifications: NotificationUtil get() = get()

    enum class Gesture { SINGLE, DOUBLE, LONG }

    enum class Action(val key: String) {
        NONE("none"), LIMITER("limiter"), LIGHT("light"), HORN("horn"),
        /** Écoute vocale ponctuelle (commandes vocales). */
        VOICE("voice");

        companion object {
            fun fromKey(key: String?): Action = entries.firstOrNull { it.key == key } ?: NONE
        }
    }

    /** Résultat renvoyé à la montre : message à afficher (ou null) et succès. */
    data class Outcome(val message: String?, val success: Boolean)

    private val lightTypes = setOf(
        WHEEL_TYPE.GOTWAY, WHEEL_TYPE.KINGSONG, WHEEL_TYPE.INMOTION, WHEEL_TYPE.INMOTION_V2, WHEEL_TYPE.VETERAN
    )

    fun actionFor(gesture: Gesture): Action = Action.fromKey(
        when (gesture) {
            Gesture.SINGLE -> appConfig.tapSingleAction
            Gesture.DOUBLE -> appConfig.tapDoubleAction
            Gesture.LONG -> appConfig.tapLongAction
        }
    )

    /**
     * Exécute l'action associée au geste. À appeler sur le thread principal.
     * @return null si aucune action n'est configurée pour ce geste.
     */
    fun perform(context: Context, gesture: Gesture): Outcome? {
        val action = actionFor(gesture)
        if (action == Action.NONE) return null
        return try {
            execute(context, action)
        } catch (e: Exception) {
            Timber.wtf(e, "Action tactile %s : échec", action)
            Outcome(context.getString(R.string.tap_action_failed), false)
        }
    }

    /**
     * Exécute directement une action (utilisé par les commandes vocales). Ne plante jamais.
     */
    fun performAction(context: Context, action: Action): Outcome = try {
        execute(context, action)
    } catch (e: Exception) {
        Timber.wtf(e, "Action %s : échec", action)
        Outcome(context.getString(R.string.tap_action_failed), false)
    }

    private fun execute(context: Context, action: Action): Outcome = when (action) {
        Action.NONE -> Outcome(null, true)
        Action.HORN -> {
            // Klaxon : bip de la roue ou du téléphone selon les réglages existants.
            Alarms.vibrate(context, longArrayOf(0, 30))
            SomeUtil.playBeep()
            Outcome(null, true)
        }
        Action.LIMITER -> {
            val result = SpeedLimiter.toggleWithFeedback(context)
            Outcome(
                SpeedLimiter.describe(context, result),
                result is SpeedLimiter.Result.Activated || result is SpeedLimiter.Result.Restored ||
                    result == SpeedLimiter.Result.Pending || result == SpeedLimiter.Result.PendingCancelled
            )
        }
        Action.LIGHT -> toggleLight(context)
        Action.VOICE -> com.xtremwheel.euc.voice.VoiceCommands.listenOnce(context)
    }

    private fun toggleLight(context: Context): Outcome {
        val wd = WheelData.getInstance()
        val adapter = wd?.adapter
        val message: String
        val success: Boolean
        if (wd == null || !wd.isConnected || adapter == null) {
            message = context.getString(R.string.tap_light_not_connected)
            success = false
        } else if (wd.wheelType !in lightTypes) {
            message = context.getString(R.string.tap_light_unsupported)
            success = false
        } else {
            val lowBefore = appConfig.lowBeamEnabled
            val highBefore = appConfig.highBeamEnabled
            adapter.switchFlashlight()
            Alarms.vibrate(context, longArrayOf(0, 40))
            message = context.getString(R.string.tap_light_state, lightState(context, wd.wheelType, lowBefore, highBefore))
            success = true
        }
        toast(context, message)
        return Outcome(message, success)
    }

    /** Décrit le nouvel état du phare d'après ce que l'adaptateur vient d'enregistrer. */
    private fun lightState(context: Context, type: WHEEL_TYPE, lowBefore: Boolean, highBefore: Boolean): String {
        return when (type) {
            WHEEL_TYPE.GOTWAY, WHEEL_TYPE.KINGSONG -> when (appConfig.lightMode) {
                "0" -> context.getString(R.string.tap_light_off)
                "1" -> context.getString(R.string.tap_light_on)
                else -> context.getString(R.string.tap_light_strobe)
            }
            WHEEL_TYPE.INMOTION_V2 -> {
                val low = appConfig.lowBeamEnabled
                val high = appConfig.highBeamEnabled
                if (low != lowBefore || high != highBefore) {
                    // InMotion V12 : cycle croisement / route.
                    when {
                        low && high -> context.getString(R.string.tap_light_high)
                        low -> context.getString(R.string.tap_light_low)
                        else -> context.getString(R.string.tap_light_off)
                    }
                } else {
                    context.getString(if (appConfig.lightEnabled) R.string.tap_light_on else R.string.tap_light_off)
                }
            }
            else -> context.getString(if (appConfig.lightEnabled) R.string.tap_light_on else R.string.tap_light_off)
        }
    }

    private fun toast(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
            try {
                notifications.update()
            } catch (_: Exception) {
            }
        }
    }
}
