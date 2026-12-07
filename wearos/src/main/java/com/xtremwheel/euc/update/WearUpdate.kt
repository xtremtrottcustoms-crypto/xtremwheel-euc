package com.xtremwheel.euc.update

import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.xtremwheel.euc.R
import java.io.DataInputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Mise à jour de l'application montre envoyée par le téléphone (Data Layer, ChannelClient).
 *
 * Le téléphone ouvre un canal [com.xtremwheel.euc.shared.Constants.wearAppApkPath] et y écrit
 * la taille (8 octets) puis l'APK. La montre l'enregistre dans files/update/, vérifie qu'il
 * s'agit bien de son propre paquet, puis ouvre l'installateur système (confirmation par
 * l'utilisateur ; Android refuse un APK signé avec une autre clé).
 */
object WearUpdate {
    private const val TAG = "WearUpdate"
    private const val MAX_SIZE = 200L * 1024 * 1024
    private const val PREFS = "wear_update"
    private const val KEY_DISMISSED = "dismissed"
    const val APK_MIME = "application/vnd.android.package-archive"

    fun file(context: Context) = File(File(context.filesDir, "update"), "xtremwheel-wear.apk")

    fun installedVersion(context: Context): Long = try {
        PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0))
    } catch (e: Exception) {
        0L
    }

    /** versionCode de l'APK en attente, ou -1 s'il est absent / illisible. */
    fun pendingVersion(context: Context): Long {
        val f = file(context)
        if (!f.exists()) return -1
        val info = context.packageManager.getPackageArchiveInfo(f.path, 0) ?: return -1
        return if (info.packageName == context.packageName) PackageInfoCompat.getLongVersionCode(info) else -1
    }

    fun pendingVersionName(context: Context): String =
        context.packageManager.getPackageArchiveInfo(file(context).path, 0)?.versionName ?: ""

    /**
     * Mise à jour en attente à proposer : supprime le fichier si la version est déjà installée
     * (ou s'il est invalide). [ignoreDismissed] : proposer même après « Plus tard ».
     */
    fun hasPending(context: Context, ignoreDismissed: Boolean = false): Boolean {
        val f = file(context)
        if (!f.exists()) return false
        val v = pendingVersion(context)
        if (v <= installedVersion(context)) {
            f.delete()
            return false
        }
        if (ignoreDismissed) return true
        return prefs(context).getLong(KEY_DISMISSED, 0L) != f.lastModified()
    }

    fun dismiss(context: Context) {
        prefs(context).edit().putLong(KEY_DISMISSED, file(context).lastModified()).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Reçoit l'APK sur [channel] (à appeler hors du fil principal). */
    fun receive(context: Context, channel: ChannelClient.Channel): Boolean {
        val client = Wearable.getChannelClient(context)
        val target = file(context)
        val tmp = File(target.parentFile, "${target.name}.part")
        try {
            target.parentFile?.mkdirs()
            val input = Tasks.await(client.getInputStream(channel), 30, TimeUnit.SECONDS)
            DataInputStream(input.buffered(64 * 1024)).use { inp ->
                val size = inp.readLong()
                require(size in 1..MAX_SIZE) { "taille $size" }
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var left = size
                    while (left > 0) {
                        val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) error("transfert interrompu")
                        out.write(buf, 0, n)
                        left -= n
                    }
                }
            }
            val info = context.packageManager.getPackageArchiveInfo(tmp.path, 0)
            require(info?.packageName == context.packageName) { "paquet ${info?.packageName}" }
            if (target.exists()) target.delete()
            check(tmp.renameTo(target)) { "renommage" }
            Log.i(TAG, "APK reçu : ${target.length()} octets, version ${PackageInfoCompat.getLongVersionCode(info!!)}")
            return true
        } catch (e: Exception) {
            Log.e(TAG, "réception impossible", e)
            tmp.delete()
            return false
        } finally {
            try { client.close(channel) } catch (_: Exception) { }
        }
    }

    /** L'app a-t-elle le droit d'ouvrir l'installateur ? (Android 8+ : réglage par appli). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Ouvre le réglage « Installer des applis inconnues » de l'app ; false s'il n'existe pas. */
    fun openInstallPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    /**
     * Lance l'installateur système : ACTION_VIEW sur l'APK (FileProvider) ; si aucune appli ne
     * le gère sur cette montre, session PackageInstaller (confirmation par le système).
     */
    fun install(context: Context) {
        val f = file(context)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.wearupdate", f)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(view)
            return
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "pas d'installateur ACTION_VIEW, session PackageInstaller")
        }
        installWithSession(context, f)
    }

    private fun installWithSession(context: Context, f: File) {
        try {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(context.packageName)
            val id = installer.createSession(params)
            installer.openSession(id).use { session ->
                session.openWrite("base.apk", 0, f.length()).use { out ->
                    f.inputStream().use { it.copyTo(out, 64 * 1024) }
                    session.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(context, id,
                    Intent(context, InstallResultReceiver::class.java), flags)
                session.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            Log.e(TAG, "session d'installation impossible", e)
            Toast.makeText(context, context.getString(R.string.wear_update_failed, e.localizedMessage ?: ""),
                Toast.LENGTH_LONG).show()
        }
    }

    /** Résultat de la session : ouvre la confirmation demandée par le système. */
    class InstallResultReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                PackageInstaller.STATUS_SUCCESS -> Unit
                else -> {
                    val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: status.toString()
                    Log.w(TAG, "installation : $msg")
                    Toast.makeText(context, context.getString(R.string.wear_update_failed, msg), Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
