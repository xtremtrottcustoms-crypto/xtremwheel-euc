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
import kotlin.math.abs

/**
 * Bridage rapide à 25 km/h (Xtremwheel EUC), déclenché par double tap (téléphone ou montre).
 *
 * - Activation : la vitesse max actuelle de la roue (« tilt-back ») est sauvegardée par roue (MAC),
 *   puis 25 km/h est envoyé via l'adaptateur du protocole (même chemin que le réglage manuel).
 * - Désactivation : la valeur sauvegardée est renvoyée à la roue, quelle que soit la vitesse max
 *   renvoyée par la roue entre-temps (seul un réglage manuel, [onManualChange], annule l'état).
 * - Sécurité : au-dessus de [APPLY_BELOW_KMH], le bridage est mis en attente et appliqué tout seul
 *   dès que la roue repasse sous ce seuil (pas de tilt-back brutal à pleine vitesse). Un nouveau
 *   déclenchement annule l'attente. Le débridage n'est jamais différé.
 * - L'état est persistant : après un redémarrage, une roue restée à 25 km/h n'écrase jamais la
 *   valeur normale sauvegardée.
 */
object SpeedLimiter : KoinComponent {
    const val LIMIT_KMH = 25

    private const val PREFS = "xtremwheel_speed_limiter"
    private const val KEY_ACTIVE = "_active"
    private const val KEY_SAVED = "_saved"
    /** Écart toléré sur la valeur renvoyée par la roue une fois bridée (arrondi, mph…). */
    private const val TOLERANCE_KMH = 3
    /** Deux déclenchements plus rapprochés sont un doublon (double tap compté deux fois…). */
    private const val DEBOUNCE_MS = 1_500L

    /** Le bridage n'est envoyé qu'en dessous de cette vitesse (sinon il est mis en attente). */
    const val APPLY_BELOW_KMH = 20
    private const val POLL_MS = 500L
    /** Attente abandonnée au bout de 30 min. */
    private const val PENDING_MAX_MS = 30 * 60_000L

    private var pending = false
    private var pendingSince = 0L
    private var pendingContext: Context? = null
    private val handler by lazy { Handler(Looper.getMainLooper()) }

    /** Appelé une fois quand un bridage en attente est finalement appliqué (ex. message à la montre). */
    @Volatile
    var onDeferredApplied: ((Result) -> Unit)? = null

    private var lastToggleAt = 0L
    private var lastResult: Result? = null

    // Résolus à chaque appel (singleton objet : pas d'instance figée).
    private val appConfig: AppConfig get() = get()
    private val notifications: NotificationUtil get() = get()

    sealed class Result {
        data class Activated(val savedSpeed: Int) : Result()
        data class Restored(val speed: Int) : Result()
        object NotConnected : Result()
        object Unsupported : Result()
        data class AlreadyLow(val speed: Int) : Result()
        object UnknownSpeed : Result()
        /** Roulage trop rapide : bridage en attente, appliqué sous [APPLY_BELOW_KMH]. */
        object Pending : Result()
        /** Nouveau déclenchement pendant l'attente : attente annulée. */
        object PendingCancelled : Result()
    }

    /** true si un bridage attend que la roue ralentisse. */
    fun isPending(): Boolean = pending

    /** Roues dont l'adaptateur sait écrire la vitesse max. */
    private val supportedTypes = setOf(
        WHEEL_TYPE.GOTWAY, WHEEL_TYPE.KINGSONG, WHEEL_TYPE.INMOTION, WHEEL_TYPE.INMOTION_V2
    )

    /** true si le bridage est actif pour la roue actuellement connectée (ou la dernière connue). */
    fun isActive(context: Context): Boolean {
        val mac = WheelData.getInstance()?.mac.orEmpty()
        if (mac.isEmpty()) return false
        return prefs(context).getBoolean(mac + KEY_ACTIVE, false)
    }

    /** Bascule le bridage, sans retour utilisateur. À appeler sur le thread principal. */
    fun toggle(context: Context): Result {
        if (pending) {
            cancelPending("annulé par l'utilisateur")
            return Result.PendingCancelled
        }
        val wd = WheelData.getInstance() ?: return Result.NotConnected
        val adapter = wd.adapter
        if (!wd.isConnected || adapter == null) return Result.NotConnected
        val type = wd.wheelType
        if (type !in supportedTypes) return Result.Unsupported
        val mac = wd.mac.orEmpty()
        if (mac.isEmpty()) return Result.NotConnected

        val p = prefs(context)
        val active = p.getBoolean(mac + KEY_ACTIVE, false)
        val saved = p.getInt(mac + KEY_SAVED, -1)
        val current = appConfig.wheelMaxSpeed
        // Begode : 0 = tilt-back désactivé (valeur légitime). Ailleurs : 0 = inconnue.
        val zeroIsValid = type == WHEEL_TYPE.GOTWAY

        // Bridage actif : on restaure TOUJOURS la valeur sauvegardée, quelle que soit la valeur
        // renvoyée par la roue (arrondi, mph, trame de réglages en retard ou valeur ignorée par le
        // firmware). Seul un réglage manuel ([onManualChange]) annule l'état actif.
        // État actif perdu mais roue encore (à peu près) à 25 : on restaure aussi.
        val nearLimit = current in 1..(LIMIT_KMH + TOLERANCE_KMH)
        val shouldRestore = active || (nearLimit && saved > LIMIT_KMH + TOLERANCE_KMH)
        Timber.i("[limiter] toggle mac=%s actif=%s actuel=%d sauvegardé=%d -> %s",
            mac, active, current, saved, if (shouldRestore) "restaure" else "bride")
        return if (shouldRestore) {
            val valid = saved > LIMIT_KMH || (zeroIsValid && saved == 0)
            if (!valid) {
                p.edit().putBoolean(mac + KEY_ACTIVE, false).apply()
                Result.UnknownSpeed
            } else {
                send(adapter, saved)
                p.edit().putBoolean(mac + KEY_ACTIVE, false).apply()
                Result.Restored(saved)
            }
        } else {
            when {
                current == 0 && !zeroIsValid -> Result.UnknownSpeed
                current in 1..LIMIT_KMH -> Result.AlreadyLow(current)
                abs(wd.speedDouble) > APPLY_BELOW_KMH -> {
                    startPending(context)
                    Result.Pending
                }
                else -> {
                    // Sauvegarde AVANT l'envoi : en cas de coupure, la valeur normale est conservée.
                    p.edit()
                        .putInt(mac + KEY_SAVED, current)
                        .putBoolean(mac + KEY_ACTIVE, true)
                        .commit()
                    send(adapter, LIMIT_KMH)
                    Result.Activated(current)
                }
            }
        }
    }

    /** Bascule + vibration courte + message discret. Retourne le résultat (pour la montre). */
    fun toggleWithFeedback(context: Context): Result {
        val now = android.os.SystemClock.elapsedRealtime()
        val previous = lastResult
        if (previous != null && now - lastToggleAt < DEBOUNCE_MS) {
            Timber.i("[limiter] déclenchement en double ignoré")
            return previous
        }
        val result = try {
            toggle(context)
        } catch (e: Exception) {
            Timber.wtf(e, "Bridage : échec")
            Result.Unsupported
        }
        lastToggleAt = now
        lastResult = result
        when (result) {
            is Result.Activated -> Alarms.vibrate(context, longArrayOf(0, 60))
            is Result.Restored -> Alarms.vibrate(context, longArrayOf(0, 40, 80, 40))
            Result.Pending -> Alarms.vibrate(context, longArrayOf(0, 30, 60, 30, 60, 30))
            else -> {}
        }
        val message = describe(context, result)
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
            try {
                notifications.update()
            } catch (_: Exception) {
            }
        }
        return result
    }

    /** Message court décrivant le résultat (affiché sur le téléphone et renvoyé à la montre). */
    fun describe(context: Context, result: Result): String {
        val unit = context.getString(if (appConfig.useMph) R.string.mph else R.string.kmh)
        fun fmt(kmh: Int) = if (appConfig.useMph) Math.round(MathsUtil.kmToMiles(kmh.toDouble())).toString() else kmh.toString()
        return when (result) {
            is Result.Activated -> context.getString(R.string.limiter_on, "${fmt(LIMIT_KMH)} $unit")
            is Result.Restored ->
                if (result.speed == 0) context.getString(R.string.limiter_off_no_tiltback)
                else context.getString(R.string.limiter_off, "${fmt(result.speed)} $unit")
            Result.NotConnected -> context.getString(R.string.limiter_not_connected)
            Result.Unsupported -> context.getString(R.string.limiter_unsupported)
            is Result.AlreadyLow -> context.getString(R.string.limiter_already_low, "${fmt(result.speed)} $unit")
            Result.UnknownSpeed -> context.getString(R.string.limiter_unknown_speed)
            Result.Pending -> context.getString(R.string.limiter_pending, "${fmt(APPLY_BELOW_KMH)} $unit")
            Result.PendingCancelled -> context.getString(R.string.limiter_pending_cancelled)
        }
    }

    /**
     * Vitesse max réglée à la main (réglages de la roue) : le bridage n'est plus actif, la
     * prochaine bascule repartira de la nouvelle valeur.
     */
    fun onManualChange(context: Context? = null) {
        val ctx = context ?: try { getKoin().getOrNull<Context>() } catch (_: Exception) { null } ?: return
        val mac = WheelData.getInstance()?.mac.orEmpty()
        if (mac.isEmpty()) return
        val p = prefs(ctx)
        if (p.getBoolean(mac + KEY_ACTIVE, false)) {
            p.edit().putBoolean(mac + KEY_ACTIVE, false).apply()
            Timber.i("[limiter] vitesse max réglée à la main : bridage désactivé")
        }
    }

    private fun startPending(context: Context) {
        pending = true
        pendingSince = android.os.SystemClock.elapsedRealtime()
        pendingContext = context.applicationContext
        Timber.i("[limiter] roulage au-dessus de %d km/h : bridage en attente", APPLY_BELOW_KMH)
        try {
            handler.removeCallbacks(poll)
            handler.postDelayed(poll, POLL_MS)
        } catch (e: Exception) {
            Timber.w(e, "[limiter] surveillance de la vitesse impossible")
        }
    }

    private fun cancelPending(reason: String) {
        pending = false
        pendingContext = null
        onDeferredApplied = null
        try { handler.removeCallbacks(poll) } catch (_: Exception) { }
        Timber.i("[limiter] bridage en attente annulé (%s)", reason)
    }

    /** Surveille la vitesse pendant l'attente ; applique le bridage dès qu'elle passe sous le seuil. */
    private val poll: Runnable = object : Runnable {
        override fun run() {
            if (checkPending()) handler.postDelayed(this, POLL_MS)
        }
    }

    /** Une vérification de l'attente ; vrai s'il faut continuer à surveiller la vitesse. */
    internal fun checkPending(): Boolean {
        if (!pending) return false
        val ctx = pendingContext ?: run { cancelPending("contexte perdu"); return false }
        val wd = WheelData.getInstance()
        if (wd == null || !wd.isConnected) {
            cancelPending("roue déconnectée")
            feedbackLater(ctx, ctx.getString(R.string.limiter_pending_lost))
            return false
        }
        if (android.os.SystemClock.elapsedRealtime() - pendingSince > PENDING_MAX_MS) {
            cancelPending("délai dépassé")
            feedbackLater(ctx, ctx.getString(R.string.limiter_pending_cancelled))
            return false
        }
        if (abs(wd.speedDouble) > APPLY_BELOW_KMH) return true
        pending = false
        pendingContext = null
        val listener = onDeferredApplied
        onDeferredApplied = null
        val result = try { toggle(ctx) } catch (e: Exception) {
            Timber.wtf(e, "Bridage différé : échec")
            Result.Unsupported
        }
        Timber.i("[limiter] bridage en attente appliqué : %s", result)
        if (result is Result.Activated) try { Alarms.vibrate(ctx, longArrayOf(0, 60, 80, 60)) } catch (_: Exception) { }
        feedbackLater(ctx, describe(ctx, result))
        try { listener?.invoke(result) } catch (e: Exception) { Timber.w(e, "[limiter] avis montre") }
        return false
    }

    /** Annonce vocale (ou simple message si la voix est coupée) + mise à jour de la notification. */
    private fun feedbackLater(context: Context, message: String) {
        try {
            com.xtremwheel.euc.voice.VoiceSpeaker.say(context, message)
        } catch (_: Exception) {
            try { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() } catch (_: Exception) { }
        }
        try { notifications.update() } catch (_: Exception) { }
    }

    private fun send(adapter: BaseAdapter, speed: Int) {
        appConfig.wheelMaxSpeed = speed
        adapter.updateMaxSpeed(speed)
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
