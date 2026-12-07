package com.xtremwheel.euc.services

import android.content.Intent
import com.xtremwheel.euc.WearActivity
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import com.xtremwheel.euc.shared.Constants
import com.xtremwheel.euc.update.WearUpdate
import com.xtremwheel.euc.update.WearUpdateActivity


class StartActivityService: WearableListenerService() {
    override fun onMessageReceived(messageEvent: MessageEvent) {
        super.onMessageReceived(messageEvent)
        if (messageEvent.path == Constants.wearOsStartPath) {
            val intent = Intent(this, WearActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }
    }

    /** Le téléphone demande la version installée sur la montre. */
    override fun onRequest(nodeId: String, path: String, request: ByteArray): Task<ByteArray>? {
        if (path == Constants.wearAppVersionPath) {
            return Tasks.forResult(WearUpdate.installedVersion(this).toString().toByteArray(Charsets.UTF_8))
        }
        return super.onRequest(nodeId, path, request)
    }

    /** Le téléphone envoie une nouvelle version de l'app montre. */
    override fun onChannelOpened(channel: ChannelClient.Channel) {
        super.onChannelOpened(channel)
        if (channel.path != Constants.wearAppApkPath) return
        val app = applicationContext
        Thread({
            if (WearUpdate.receive(app, channel) && WearUpdate.hasPending(app, ignoreDismissed = true)) {
                // Le téléphone a d'abord ouvert l'app montre : l'écran d'installation peut s'afficher.
                // Sinon il sera proposé à la prochaine ouverture de l'app (WearActivity).
                try {
                    app.startActivity(Intent(app, WearUpdateActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) { }
            }
        }, "wear-update").start()
    }
}
