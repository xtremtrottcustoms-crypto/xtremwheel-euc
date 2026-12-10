package com.xtremwheel.euc.utils

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.WheelData
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber

/**
 * Écran allumé (Xtremwheel EUC) : pour les riders qui utilisent le téléphone comme seul écran.
 *
 * Réglage « Écran allumé » (pref screen_keep_on) :
 * - "system" (défaut) : veille normale du téléphone, rien ne change ;
 * - "session" : allumé tant que la roue est connectée ;
 * - "always" : allumé tant que l'appli est à l'écran ;
 * - "5" / "10" / "30" : allumé jusqu'à N minutes sans toucher l'écran, puis veille normale.
 * Option « Afficher sans déverrouiller » (pref show_when_locked) : l'appli s'affiche par-dessus
 * l'écran de verrouillage (aller dans une autre appli demande toujours le déverrouillage).
 * Seulement des drapeaux de fenêtre de MainActivity : aucun verrou permanent, rien en arrière-plan.
 */
object ScreenKeeper : KoinComponent {

    private val appConfig: AppConfig get() = get()
    private val main = Handler(Looper.getMainLooper())
    private var lastTouch = SystemClock.elapsedRealtime()
    private var activityRef: java.lang.ref.WeakReference<Activity>? = null
    private val recheck = Runnable { activityRef?.get()?.let { update(it) } }

    /** Délai en minutes des modes « après N minutes », sinon null. */
    fun minutes(mode: String): Int? = mode.toIntOrNull()?.takeIf { it > 0 }

    /** Faut-il garder l'écran allumé maintenant ? (code pur, testé) */
    fun keepOn(mode: String, connected: Boolean, idleMs: Long): Boolean = when (mode) {
        "session" -> connected
        "always" -> true
        else -> minutes(mode)?.let { idleMs < it * 60_000L } ?: false
    }

    fun onResume(activity: Activity) {
        activityRef = java.lang.ref.WeakReference(activity)
        lastTouch = SystemClock.elapsedRealtime()
        update(activity)
    }

    fun onPause() {
        main.removeCallbacks(recheck)
    }

    /** Toucher l'écran relance le délai des modes « après N minutes ». */
    fun onTouch(activity: Activity) {
        lastTouch = SystemClock.elapsedRealtime()
        val mode = mode()
        if (minutes(mode) != null) update(activity)
    }

    /** Recalcule (connexion de la roue, réglages modifiés, reprise de l'appli). */
    fun update(activity: Activity) {
        main.removeCallbacks(recheck)
        try {
            val mode = mode()
            val idle = SystemClock.elapsedRealtime() - lastTouch
            val connected = WheelData.getInstance()?.isConnected == true
            val on = keepOn(mode, connected, idle)
            if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            minutes(mode)?.let { m ->
                val left = m * 60_000L - idle
                if (left > 0) main.postDelayed(recheck, left + 500L)
            }
            applyShowWhenLocked(activity)
        } catch (e: Exception) {
            Timber.w(e, "Écran allumé : réglage impossible")
        }
    }

    private fun applyShowWhenLocked(activity: Activity) {
        val show = try {
            appConfig.showWhenLocked
        } catch (_: Exception) {
            false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            activity.setShowWhenLocked(show)
        } else {
            @Suppress("DEPRECATION")
            if (show) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
    }

    private fun mode(): String = try {
        appConfig.screenKeepOn
    } catch (_: Exception) {
        "system"
    }
}
