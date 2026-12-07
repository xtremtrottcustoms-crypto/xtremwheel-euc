package com.xtremwheel.euc.rides

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import timber.log.Timber
import java.io.File

/**
 * Parcours enregistrés, dans le stockage privé de l'application (`files/rides`) : aucune
 * permission de stockage, rien n'est visible des autres applications sauf export explicite.
 */
object RideStore {
    private const val DIR = "rides"
    private const val DATA_EXT = ".csv"
    private const val META_EXT = ".meta"

    fun dir(context: Context) = File(context.filesDir, DIR).apply { mkdirs() }

    fun dataFile(context: Context, id: String) = File(dir(context), id + DATA_EXT)
    private fun metaFile(context: Context, id: String) = File(dir(context), id + META_EXT)

    /**
     * Parcours du plus récent au plus ancien. Un parcours sans résumé (application arrêtée
     * pendant l'enregistrement) est récupéré : son résumé est recalculé depuis les points.
     */
    fun list(context: Context): List<RideSummary> {
        val recordingId = RideRecorder.currentId
        val files = dir(context).listFiles { f -> f.name.endsWith(DATA_EXT) } ?: return emptyList()
        return files.mapNotNull { f ->
            val id = f.name.removeSuffix(DATA_EXT)
            if (id == recordingId) return@mapNotNull null
            val meta = metaFile(context, id)
            (if (meta.exists()) RideCodec.readMeta(id, meta.readText()) else null)
                ?: recover(context, id, f)
        }.sortedByDescending { it.stats.startTime }
    }

    private fun recover(context: Context, id: String, file: File): RideSummary? = try {
        val data = file.bufferedReader().useLines { RideCodec.parse(it) }
        if (data.points.size < 2) {
            null
        } else {
            val summary = RideSummary(id, RideRecorder.defaultName(data.points.first().time) + " (récupéré)", RideMath.stats(data.points), data.waypoints.size)
            saveMeta(context, summary)
            Timber.i("Parcours %s récupéré (%d points)", id, data.points.size)
            summary
        }
    } catch (e: Exception) {
        Timber.w(e, "Parcours %s illisible", id)
        null
    }

    fun load(context: Context, id: String): RideData =
        dataFile(context, id).takeIf { it.exists() }?.bufferedReader()?.useLines { RideCodec.parse(it) }
            ?: RideData(emptyList(), emptyList())

    fun summary(context: Context, id: String): RideSummary? {
        val meta = metaFile(context, id)
        return (if (meta.exists()) RideCodec.readMeta(id, meta.readText()) else null)
            ?: dataFile(context, id).takeIf { it.exists() }?.let { recover(context, id, it) }
    }

    fun saveMeta(context: Context, summary: RideSummary) {
        val tmp = File(dir(context), summary.id + META_EXT + ".tmp")
        tmp.writeText(RideCodec.writeMeta(summary))
        tmp.renameTo(metaFile(context, summary.id))
    }

    fun rename(context: Context, id: String, name: String) {
        val s = summary(context, id) ?: return
        saveMeta(context, s.copy(name = name.trim().ifEmpty { s.name }))
    }

    fun delete(context: Context, id: String): Boolean {
        val a = dataFile(context, id).delete()
        metaFile(context, id).delete()
        return a
    }

    /** Crée un GPX dans le cache et renvoie son Uri partageable (FileProvider « gpx/ »). */
    fun exportGpx(context: Context, id: String): Uri? {
        val summary = summary(context, id) ?: return null
        val data = load(context, id)
        if (data.points.isEmpty()) return null
        val outDir = File(context.cacheDir, "gpx").apply { mkdirs() }
        val safe = summary.name.replace(Regex("[^A-Za-z0-9_\\-]+"), "_").trim('_').ifEmpty { id }
        val out = File(outDir, "$safe.gpx")
        out.bufferedWriter().use { RideGpx.write(summary.name, data, it) }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", out)
    }
}
