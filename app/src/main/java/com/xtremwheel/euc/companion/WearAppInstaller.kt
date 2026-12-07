package com.xtremwheel.euc.companion

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.Wearable
import com.xtremwheel.euc.shared.Constants
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Installation / mise à jour de l'application montre Wear OS depuis le téléphone.
 *
 * L'APK montre est embarqué dans les assets du téléphone (tâche Gradle embedWearApk*).
 *  - Montre avec l'app (capacité [Constants.wearAppCapability]) : on lui demande sa version
 *    ([Constants.wearAppVersionPath]) et, si elle est plus ancienne, on lui envoie l'APK par
 *    ChannelClient ([Constants.wearAppApkPath]) ; la montre ouvre l'installateur système.
 *  - Montre sans l'app : Wear OS n'accepte pas d'APK envoyé directement sans app déjà présente
 *    (hors Play Store). L'utilisateur enregistre l'APK dans Téléchargements et l'installe une
 *    fois avec une appli comme Wear Installer 2 ou Bugjaeger.
 */
object WearAppInstaller {
    private const val ASSET = "wear/xtremwheel-wear.apk"
    const val FILE_NAME = "XtremWheel-montre.apk"
    const val APK_MIME = "application/vnd.android.package-archive"
    private const val PREFS = "xtremwheel_wear_app"
    private const val TIMEOUT_S = 10L

    sealed class Status {
        /** APK montre absent de cette version du téléphone (release non signée). */
        object NoEmbedded : Status()
        /** Pas de Wear OS sur ce téléphone (appli compagnon absente, services Google absents…). */
        object Unavailable : Status()
        object NoWatch : Status()
        data class NotInstalled(val nodeId: String, val watch: String) : Status()
        data class Outdated(val nodeId: String, val watch: String, val watchVersion: Long, val embedded: Long) : Status()
        data class UpToDate(val nodeId: String, val watch: String, val watchVersion: Long) : Status()
    }

    data class Embedded(val file: File, val versionCode: Long, val versionName: String)

    // --- APK embarqué ---------------------------------------------------------------------------

    /** Extrait (une fois par version du téléphone) l'APK montre dans le cache ; null s'il manque. */
    fun embedded(context: Context): Embedded? {
        val dir = File(context.cacheDir, "wear").apply { mkdirs() }
        val file = File(dir, FILE_NAME)
        val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
        val stamp = "${pkg.lastUpdateTime}/${PackageInfoCompat.getLongVersionCode(pkg)}"
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!file.exists() || prefs.getString("extracted", "") != stamp) {
            try {
                val tmp = File(dir, "$FILE_NAME.part")
                context.assets.open(ASSET).use { input -> tmp.outputStream().use { input.copyTo(it, 64 * 1024) } }
                file.delete()
                if (!tmp.renameTo(file)) return null
                prefs.edit().putString("extracted", stamp).apply()
            } catch (e: Exception) {
                Timber.i("[wear-app] pas d'APK montre embarqué : %s", e.localizedMessage)
                file.delete()
                return null
            }
        }
        val info = context.packageManager.getPackageArchiveInfo(file.path, 0) ?: return null
        return Embedded(file, PackageInfoCompat.getLongVersionCode(info), info.versionName ?: "")
    }

    // --- Détection -------------------------------------------------------------------------------

    suspend fun check(context: Context): Status = withContext(Dispatchers.IO) {
        val emb = embedded(context) ?: return@withContext Status.NoEmbedded
        try {
            val nodes = await(Wearable.getNodeClient(context).connectedNodes)
            if (nodes.isEmpty()) return@withContext Status.NoWatch
            val capable = await(Wearable.getCapabilityClient(context)
                .getCapability(Constants.wearAppCapability, CapabilityClient.FILTER_REACHABLE)).nodes
            val node = capable.firstOrNull { it.isNearby } ?: capable.firstOrNull()
            if (node == null) {
                val watch = nodes.firstOrNull { it.isNearby } ?: nodes.first()
                return@withContext Status.NotInstalled(watch.id, watch.displayName)
            }
            val version = try {
                String(await(Wearable.getMessageClient(context)
                    .sendRequest(node.id, Constants.wearAppVersionPath, ByteArray(0))), Charsets.UTF_8).trim().toLong()
            } catch (e: Exception) {
                Timber.w("[wear-app] version montre inconnue : %s", e.localizedMessage)
                0L
            }
            if (version < emb.versionCode) Status.Outdated(node.id, node.displayName, version, emb.versionCode)
            else Status.UpToDate(node.id, node.displayName, version)
        } catch (e: Exception) {
            Timber.i("[wear-app] Wear OS indisponible : %s", e.localizedMessage)
            Status.Unavailable
        }
    }

    // --- Mise à jour par ChannelClient ------------------------------------------------------------

    /**
     * Envoie l'APK embarqué à la montre [nodeId]. Ouvre d'abord l'app montre pour que l'écran
     * d'installation puisse s'y afficher. Renvoie null si tout s'est bien passé, sinon l'erreur.
     */
    suspend fun sendToWatch(context: Context, nodeId: String, onProgress: (Float) -> Unit): String? =
        withContext(Dispatchers.IO) {
            val emb = embedded(context) ?: return@withContext "APK montre absent"
            val channels = Wearable.getChannelClient(context)
            try {
                try {
                    await(Wearable.getMessageClient(context).sendMessage(nodeId, Constants.wearOsStartPath, ByteArray(0)))
                } catch (_: Exception) { }
                val channel = await(channels.openChannel(nodeId, Constants.wearAppApkPath), 20)
                // La montre ferme le canal après avoir vérifié le fichier.
                val closed = CompletableDeferred<Int>()
                val callback = object : ChannelClient.ChannelCallback() {
                    override fun onChannelClosed(c: ChannelClient.Channel, closeReason: Int, appSpecificErrorCode: Int) {
                        if (c == channel) closed.complete(closeReason)
                    }
                }
                await(channels.registerChannelCallback(channel, callback))
                try {
                    val total = emb.file.length()
                    DataOutputStream(await(channels.getOutputStream(channel), 20).buffered(64 * 1024)).use { out ->
                        out.writeLong(total)
                        val buf = ByteArray(64 * 1024)
                        var sent = 0L
                        emb.file.inputStream().use { input ->
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                sent += n
                                onProgress(sent.toFloat() / total)
                            }
                        }
                        out.flush()
                    }
                    val reason = withTimeoutOrNull(60_000) { closed.await() }
                    Timber.i("[wear-app] APK envoyé (%d octets), fermeture du canal : %s", total, reason)
                    if (reason != null && reason != ChannelClient.ChannelCallback.CLOSE_REASON_NORMAL &&
                        reason != ChannelClient.ChannelCallback.CLOSE_REASON_REMOTE_CLOSE) {
                        return@withContext "transfert interrompu ($reason)"
                    }
                } finally {
                    try { await(channels.unregisterChannelCallback(channel, callback)) } catch (_: Exception) { }
                }
                null
            } catch (e: Exception) {
                Timber.e(e, "[wear-app] envoi impossible")
                e.localizedMessage ?: e.javaClass.simpleName
            }
        }

    // --- Première installation ------------------------------------------------------------------

    /**
     * Copie l'APK montre dans Téléchargements (MediaStore sur Android 10+, dossier public avant).
     * Remplace la copie précédente faite par l'app. Renvoie le nom du fichier, ou lève l'erreur.
     */
    fun saveToDownloads(context: Context): String {
        val emb = embedded(context) ?: error("APK montre absent")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            try {
                resolver.delete(collection, "${MediaStore.MediaColumns.DISPLAY_NAME}=?", arrayOf(FILE_NAME))
            } catch (_: Exception) { }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, FILE_NAME)
                put(MediaStore.MediaColumns.MIME_TYPE, APK_MIME)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(collection, values) ?: error("MediaStore")
            try {
                resolver.openOutputStream(uri)?.use { out -> emb.file.inputStream().use { it.copyTo(out, 64 * 1024) } }
                    ?: error("MediaStore")
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return queryName(context, uri) ?: FILE_NAME
        }
        @Suppress("DEPRECATION")
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        emb.file.copyTo(File(dir, FILE_NAME), overwrite = true)
        return FILE_NAME
    }

    private fun queryName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    /** Uri partageable (FileProvider) de l'APK montre, pour l'envoyer à une appli d'installation. */
    fun shareUri(context: Context): Uri? {
        val emb = embedded(context) ?: return null
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", emb.file)
    }

    // --- Proposition au démarrage ---------------------------------------------------------------

    private const val SNOOZE_UNTIL = "snooze_until"
    private const val SNOOZE_VERSION = "snooze_version"
    private const val NEVER = "never_version"

    /** Faut-il proposer [status] au démarrage ? (« Plus tard » / « Ne plus demander » respectés.) */
    fun shouldPrompt(context: Context, status: Status, now: Long = System.currentTimeMillis()): Boolean {
        val version = when (status) {
            is Status.Outdated -> status.embedded
            is Status.NotInstalled -> embedded(context)?.versionCode ?: return false
            else -> return false
        }
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (status is Status.NotInstalled && p.getLong(NEVER, -1) == version) return false
        return p.getLong(SNOOZE_VERSION, -1) != version || now >= p.getLong(SNOOZE_UNTIL, 0)
    }

    /** « Plus tard » : plus de proposition au démarrage pendant [days] jours pour cette version. */
    fun snooze(context: Context, status: Status, days: Int) {
        val version = (status as? Status.Outdated)?.embedded ?: embedded(context)?.versionCode ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(SNOOZE_VERSION, version)
            .putLong(SNOOZE_UNTIL, System.currentTimeMillis() + days * 24L * 3600 * 1000)
            .apply()
    }

    /** « Ne plus demander » (première installation) : jusqu'à la prochaine version de l'app montre. */
    fun never(context: Context) {
        val version = embedded(context)?.versionCode ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(NEVER, version).apply()
    }

    private fun <T> await(task: Task<T>, seconds: Long = TIMEOUT_S): T = Tasks.await(task, seconds, TimeUnit.SECONDS)
}
