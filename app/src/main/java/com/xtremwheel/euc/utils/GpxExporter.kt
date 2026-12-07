package com.xtremwheel.euc.utils

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Convertit un journal CSV Xtremwheel/WheelLog en fichier GPX 1.1 (Strava, Komoot, OsmAnd…).
 * Les positions identiques consécutives (le CSV écrit à chaque trame roue) sont fusionnées.
 * Les données roue (vitesse, batterie, PWM, tension) sont ajoutées en extensions.
 */
object GpxExporter {
    class GpxException(message: String) : Exception(message)

    /**
     * @return Uri partageable (FileProvider) du fichier GPX créé dans le cache.
     * @throws GpxException si le fichier ne contient aucune position.
     */
    fun export(context: Context, title: String, uri: Uri, legacyPath: String?): Uri {
        val input = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && legacyPath != null) {
            FileInputStream(File(legacyPath))
        } else {
            context.contentResolver.openInputStream(uri)
        } ?: throw GpxException("flux introuvable")

        val outDir = File(context.cacheDir, "gpx").apply { mkdirs() }
        val baseName = title.removeSuffix(".csv").replace(Regex("[^A-Za-z0-9_\\-]"), "_")
        val outFile = File(outDir, "$baseName.gpx")

        val inFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
        val outFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        var points = 0
        BufferedReader(InputStreamReader(input)).use { reader ->
            val header = reader.readLine()?.split(",")?.map { it.trim().lowercase() }
                ?: throw GpxException("fichier vide")
            fun idx(name: String) = header.indexOf(name)
            val iDate = idx("date")
            val iTime = idx("time")
            val iLat = idx("latitude")
            val iLon = idx("longitude")
            val iAlt = idx("gps_alt")
            val iGpsSpeed = idx("gps_speed")
            val iSpeed = idx("speed")
            val iBattery = idx("battery_level")
            val iPwm = idx("pwm")
            val iVoltage = idx("voltage")
            if (iLat < 0 || iLon < 0) throw GpxException("pas de colonnes GPS")

            outFile.bufferedWriter().use { w ->
                w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                w.write("<gpx version=\"1.1\" creator=\"Xtremwheel EUC\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:xw=\"https://xtremwheel.app/gpx/1\">\n")
                w.write("  <metadata><name>${escape(baseName)}</name></metadata>\n")
                w.write("  <trk>\n    <name>${escape(baseName)}</name>\n    <type>EUC</type>\n    <trkseg>\n")
                var lastLat = ""
                var lastLon = ""
                reader.forEachLine { line ->
                    if (line.isEmpty()) return@forEachLine
                    val row = line.split(",")
                    val lat = row.getOrNull(iLat).orEmpty()
                    val lon = row.getOrNull(iLon).orEmpty()
                    val latD = lat.toDoubleOrNull() ?: return@forEachLine
                    val lonD = lon.toDoubleOrNull() ?: return@forEachLine
                    if (latD == 0.0 && lonD == 0.0) return@forEachLine
                    if (lat == lastLat && lon == lastLon) return@forEachLine
                    lastLat = lat
                    lastLon = lon
                    w.write("      <trkpt lat=\"$lat\" lon=\"$lon\">")
                    row.getOrNull(iAlt)?.toDoubleOrNull()?.let { w.write("<ele>${"%.1f".format(Locale.US, it)}</ele>") }
                    val date = row.getOrNull(iDate)
                    val time = row.getOrNull(iTime)
                    if (date != null && time != null) {
                        runCatching { inFormat.parse("$date $time") }.getOrNull()?.let {
                            w.write("<time>${outFormat.format(it)}</time>")
                        }
                    }
                    w.write("<extensions>")
                    row.getOrNull(iGpsSpeed)?.toDoubleOrNull()?.let { w.write("<xw:gpsSpeed>${"%.1f".format(Locale.US, it)}</xw:gpsSpeed>") }
                    row.getOrNull(iSpeed)?.toDoubleOrNull()?.let { w.write("<xw:wheelSpeed>${"%.1f".format(Locale.US, it)}</xw:wheelSpeed>") }
                    row.getOrNull(iBattery)?.let { if (it.isNotEmpty()) w.write("<xw:battery>$it</xw:battery>") }
                    row.getOrNull(iPwm)?.toDoubleOrNull()?.let { w.write("<xw:pwm>${"%.1f".format(Locale.US, it)}</xw:pwm>") }
                    row.getOrNull(iVoltage)?.toDoubleOrNull()?.let { w.write("<xw:voltage>${"%.2f".format(Locale.US, it)}</xw:voltage>") }
                    w.write("</extensions></trkpt>\n")
                    points++
                }
                w.write("    </trkseg>\n  </trk>\n</gpx>\n")
            }
        }
        if (points == 0) {
            outFile.delete()
            throw GpxException("aucun point")
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }

    private fun escape(s: String) = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
