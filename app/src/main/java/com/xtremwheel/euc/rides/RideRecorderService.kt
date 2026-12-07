package com.xtremwheel.euc.rides

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.xtremwheel.euc.R
import com.xtremwheel.euc.map.LiveMapActivity
import timber.log.Timber
import java.util.Locale

/**
 * Service au premier plan (type « location ») pendant l'enregistrement d'un parcours :
 * le GPS continue écran éteint ou application en arrière-plan, sans exiger la permission
 * « toujours autoriser » (le service est démarré depuis la carte, application visible).
 * Notification séparée de celle de la roue, avec Pause / Reprendre, Repère et Arrêter.
 */
class RideRecorderService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            if (!RideRecorder.state.value.isActive) { shutdown(); return }
            notifyState()
            handler.postDelayed(this, TICK_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                if (!goForeground()) { stopSelf(); return START_NOT_STICKY }
                if (!RideRecorder.state.value.isActive && !RideRecorder.start(this)) {
                    Toast.makeText(this, R.string.ride_start_failed, Toast.LENGTH_LONG).show()
                    shutdown()
                    return START_NOT_STICKY
                }
            }
            ACTION_PAUSE -> RideRecorder.pause()
            ACTION_RESUME -> RideRecorder.resume()
            ACTION_WAYPOINT -> {
                val w = RideRecorder.addWaypoint()
                Toast.makeText(this, if (w != null) getString(R.string.ride_waypoint_added, w.label)
                    else getString(R.string.ride_waypoint_no_fix), Toast.LENGTH_SHORT).show()
            }
            ACTION_STOP -> {
                val summary = RideRecorder.stop(intent.getStringExtra(EXTRA_NAME))
                Toast.makeText(this, if (summary != null) getString(R.string.ride_saved, summary.name)
                    else getString(R.string.ride_too_short), Toast.LENGTH_LONG).show()
            }
            ACTION_DISCARD -> RideRecorder.discard()
            else -> {
                // Redémarrage par le système sans parcours en mémoire : rien à faire.
                if (!RideRecorder.state.value.isActive) { shutdown(); return START_NOT_STICKY }
            }
        }
        if (!RideRecorder.state.value.isActive) {
            shutdown()
            return START_NOT_STICKY
        }
        notifyState()
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, TICK_MS)
        return START_NOT_STICKY
    }

    private fun goForeground(): Boolean = try {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        true
    } catch (e: Exception) {
        Timber.e(e, "Parcours : service au premier plan impossible")
        false
    }

    private fun notifyState() {
        try {
            (getSystemService(NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIFICATION_ID, build())
        } catch (_: Exception) {
        }
    }

    private fun build(): Notification {
        createChannel(this)
        val s = RideRecorder.state.value
        val paused = s.status == RideRecorder.Status.PAUSED
        val title = getString(if (paused) R.string.ride_notif_paused else R.string.ride_notif_recording)
        val text = String.format(Locale.FRANCE, "%.2f km · %s", s.distanceM / 1000.0, formatDuration(s.elapsedMs()))
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, LiveMapActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PI_FLAGS)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_menu_x_white)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(if (paused) R.drawable.ic_play_arrow_24 else R.drawable.ic_pause_24,
                getString(if (paused) R.string.ride_resume else R.string.ride_pause),
                action(if (paused) ACTION_RESUME else ACTION_PAUSE, 1))
            .addAction(R.drawable.ic_flag_24, getString(R.string.ride_waypoint), action(ACTION_WAYPOINT, 2))
            .addAction(R.drawable.ic_stop_24, getString(R.string.ride_stop), action(ACTION_STOP, 3))
            .build()
    }

    private fun action(name: String, code: Int): PendingIntent =
        PendingIntent.getService(this, code, Intent(this, RideRecorderService::class.java).setAction(name), PI_FLAGS)

    private fun shutdown() {
        handler.removeCallbacks(ticker)
        try { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) } catch (_: Exception) { }
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.xtremwheel.euc.ride.START"
        const val ACTION_PAUSE = "com.xtremwheel.euc.ride.PAUSE"
        const val ACTION_RESUME = "com.xtremwheel.euc.ride.RESUME"
        const val ACTION_WAYPOINT = "com.xtremwheel.euc.ride.WAYPOINT"
        const val ACTION_STOP = "com.xtremwheel.euc.ride.STOP"
        const val ACTION_DISCARD = "com.xtremwheel.euc.ride.DISCARD"
        const val EXTRA_NAME = "name"
        private const val CHANNEL_ID = "com.xtremwheel.euc.Channel_Rides"
        private const val NOTIFICATION_ID = 423420
        private const val TICK_MS = 5000L
        private val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0)

        /** Envoie une commande au service (démarrage : au premier plan, depuis l'écran carte). */
        fun send(context: Context, action: String, name: String? = null) {
            val intent = Intent(context, RideRecorderService::class.java).setAction(action)
            if (name != null) intent.putExtra(EXTRA_NAME, name)
            try {
                if (action == ACTION_START) ContextCompat.startForegroundService(context, intent)
                else context.startService(intent)
            } catch (e: Exception) {
                // Service déjà arrêté (processus relancé) : on agit directement sur l'enregistreur.
                Timber.w(e, "Parcours : commande %s directe", action)
                when (action) {
                    ACTION_PAUSE -> RideRecorder.pause()
                    ACTION_RESUME -> RideRecorder.resume()
                    ACTION_WAYPOINT -> RideRecorder.addWaypoint()
                    ACTION_STOP -> RideRecorder.stop(name)
                    ACTION_DISCARD -> RideRecorder.discard()
                }
            }
        }

        fun formatDuration(ms: Long): String {
            val sec = ms / 1000
            return String.format(Locale.US, "%d:%02d:%02d", sec / 3600, (sec / 60) % 60, sec % 60)
        }

        private fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            nm.createNotificationChannel(NotificationChannel(CHANNEL_ID,
                context.getString(R.string.ride_channel), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            })
        }
    }
}
