package com.xtremwheel.euc.voice

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat
import com.xtremwheel.euc.utils.Constants
import com.xtremwheel.euc.utils.NotificationUtil
import org.koin.android.ext.android.inject
import timber.log.Timber

/**
 * Service au premier plan (type micro) de l'écoute vocale permanente (Xtremwheel EUC).
 *
 * Il partage la notification principale de l'appli (aucune notification en plus), vérifie
 * toutes les 10 s que la session est toujours active (roue connectée, option cochée, micro
 * autorisé) et s'arrête de lui-même sinon. Il est aussi arrêté avec le BluetoothService et à la
 * fermeture de l'appli.
 */
class VoiceService : Service() {

    companion object {
        @Volatile
        var running = false
            private set

        private const val CHECK_MS = 10_000L
    }

    private val notifications: NotificationUtil by inject()
    private val handler = Handler(Looper.getMainLooper())
    private var isForeground = false

    private val check = object : Runnable {
        override fun run() {
            if (!VoiceCommands.continuousWanted(this@VoiceService)) {
                Timber.i("Écoute vocale : fin de session")
                stopSelf()
                return
            }
            if (!VoiceCommands.continuous) {
                // Arrêtée après trop d'erreurs : on ne relance pas en boucle.
                stopSelf()
                return
            }
            handler.postDelayed(this, CHECK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        if (!goForeground()) {
            stopSelf()
            return
        }
        VoiceCommands.startContinuous(this)
        handler.postDelayed(check, CHECK_MS)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Pas de redémarrage automatique par le système : la session est relancée par l'appli.
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(check)
        VoiceCommands.stopContinuous()
        VoiceSpeaker.shutdown()
        if (isForeground) {
            try {
                // DETACH : la notification appartient aussi au BluetoothService.
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
            } catch (_: Exception) {
            }
        }
        running = false
        super.onDestroy()
    }

    /**
     * Passe au premier plan avec le type micro. Si Android le refuse (micro non autorisé,
     * appli en arrière-plan), on passe quand même au premier plan avec le type « appareil
     * connecté » pour respecter le contrat de startForegroundService, puis on s'arrête.
     */
    private fun goForeground(): Boolean {
        val notification = notifications.notification ?: run {
            try {
                notifications.update()
            } catch (_: Exception) {
            }
            notifications.notification
        }
        if (notification == null) {
            Timber.w("Écoute vocale : notification indisponible")
            return false
        }
        try {
            ServiceCompat.startForeground(
                this, Constants.MAIN_NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            )
            isForeground = true
            return true
        } catch (e: Exception) {
            Timber.w(e, "Écoute vocale : premier plan micro refusé")
        }
        try {
            ServiceCompat.startForeground(
                this, Constants.MAIN_NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
            )
            isForeground = true
        } catch (e: Exception) {
            Timber.w(e, "Écoute vocale : premier plan refusé")
        }
        return false
    }
}
