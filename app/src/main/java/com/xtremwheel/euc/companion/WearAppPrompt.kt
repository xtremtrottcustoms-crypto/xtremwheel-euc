package com.xtremwheel.euc.companion

import android.app.Activity
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.LifecycleCoroutineScope
import com.xtremwheel.euc.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Au lancement : vérifie en arrière-plan la montre Wear OS et propose, sans bloquer l'app,
 * d'installer ou de mettre à jour l'app montre (une fois par lancement de l'application).
 */
object WearAppPrompt {
    private var checked = false

    fun checkOnStart(activity: Activity, scope: LifecycleCoroutineScope) {
        if (checked) return
        checked = true
        scope.launch {
            // Laisse passer les dialogues de démarrage (permissions, Bluetooth…).
            delay(5000)
            val status = WearAppInstaller.check(activity.applicationContext)
            if (activity.isFinishing || activity.isDestroyed) return@launch
            if (!WearAppInstaller.shouldPrompt(activity, status)) return@launch
            show(activity, status)
        }
    }

    private fun show(activity: Activity, status: WearAppInstaller.Status) {
        val open = { autoSend: Boolean ->
            activity.startActivity(Intent(activity, WearAppActivity::class.java)
                .putExtra(WearAppActivity.EXTRA_AUTO_SEND, autoSend))
        }
        val b = AlertDialog.Builder(activity).setTitle(R.string.wear_app_title)
        when (status) {
            is WearAppInstaller.Status.Outdated -> b
                .setMessage(activity.getString(R.string.wear_app_prompt_update, status.watch))
                .setPositiveButton(R.string.wear_app_update) { _, _ -> open(true) }
                .setNegativeButton(R.string.wear_app_later) { _, _ -> WearAppInstaller.snooze(activity, status, 1) }
            is WearAppInstaller.Status.NotInstalled -> b
                .setMessage(activity.getString(R.string.wear_app_prompt_install, status.watch))
                .setPositiveButton(R.string.wear_app_install) { _, _ -> open(false) }
                .setNegativeButton(R.string.wear_app_later) { _, _ -> WearAppInstaller.snooze(activity, status, 7) }
                .setNeutralButton(R.string.wear_app_never) { _, _ -> WearAppInstaller.never(activity) }
            else -> return
        }
        b.setOnCancelListener { WearAppInstaller.snooze(activity, status, 1) }
        b.show()
    }
}
