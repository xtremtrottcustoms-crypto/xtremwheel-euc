package com.xtremwheel.euc.rides

import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Parcours GPS enregistrés depuis la carte en direct (Kotlin pur, sans Android : testable).
 *
 * Fichier d'un parcours (`rides/<id>.csv`, écrit au fil de l'eau pour survivre à un arrêt brutal) :
 *  - `p,temps,lat,lon,alt,vitesseGps,vitesseRoue,pwm,batterie,tension,segment` : un point ;
 *  - `w,temps,lat,lon,libellé` : un repère.
 * Les valeurs roue absentes sont vides. Un nouveau segment commence après chaque pause.
 * Le résumé (`rides/<id>.meta`, clé=valeur) est réécrit à l'arrêt ; s'il manque, il est recalculé.
 */
data class RidePoint(
    val time: Long,
    val lat: Double,
    val lon: Double,
    val alt: Double,
    /** km/h */
    val gpsKmh: Float,
    /** km/h, NaN si aucune roue connectée */
    val wheelKmh: Float = Float.NaN,
    /** %, NaN si inconnu */
    val pwm: Float = Float.NaN,
    /** %, -1 si inconnu */
    val battery: Int = -1,
    /** V, NaN si inconnu */
    val voltage: Float = Float.NaN,
    val segment: Int = 0,
) {
    val hasTelemetry: Boolean get() = !wheelKmh.isNaN()
}

data class RideWaypoint(val time: Long, val lat: Double, val lon: Double, val label: String)

data class RideStats(
    val startTime: Long,
    val endTime: Long,
    /** Temps enregistré (pauses exclues), ms */
    val durationMs: Long,
    /** Temps en mouvement, ms */
    val movingMs: Long,
    val distanceM: Double,
    val maxKmh: Double,
    val elevationGainM: Double,
    val elevationLossM: Double,
    val minAlt: Double,
    val maxAlt: Double,
    val pointCount: Int,
    val maxWheelKmh: Double,
    val maxPwm: Double,
    val batteryStart: Int,
    val batteryEnd: Int,
) {
    /** Vitesse moyenne en mouvement (km/h). */
    val avgMovingKmh: Double get() = if (movingMs > 0) distanceM / 1000.0 / (movingMs / 3_600_000.0) else 0.0
    val hasAltitude: Boolean get() = maxAlt > minAlt || minAlt != 0.0
    val hasTelemetry: Boolean get() = maxWheelKmh >= 0
    /** Vitesse max affichée : celle de la roue si elle est connue (plus fiable que le GPS). */
    val topKmh: Double get() = if (hasTelemetry) maxWheelKmh else maxKmh
}

data class RideSummary(
    val id: String,
    val name: String,
    val stats: RideStats,
    val waypointCount: Int,
    /** Roue connectée pendant le parcours (vide : sans roue). */
    val wheel: String = "",
    /** Journal CSV de la roue enregistré en même temps (nom de fichier, vide si aucun). */
    val logFile: String = "",
)

data class RideData(val points: List<RidePoint>, val waypoints: List<RideWaypoint>)

object RideMath {
    /** En dessous, l'arrêt ne compte pas dans le temps en mouvement. */
    const val MOVING_KMH = 2.0
    /** Écart de temps au-delà duquel un intervalle n'est pas compté comme « en mouvement ». */
    const val MAX_MOVING_GAP_MS = 30_000L
    /** Seuil d'altitude pour le dénivelé (filtre le bruit du GPS). */
    const val ELEVATION_STEP_M = 4.0
    /** Au-delà, un déplacement entre deux points est un saut GPS (aucune gyroroue n'y roule). */
    const val MAX_PLAUSIBLE_KMH = 120.0

    /** Le point compte-t-il comme « en mouvement » ? Vitesse roue si connue, sinon GPS. */
    fun isMoving(p: RidePoint, stepKmh: Double): Boolean =
        if (p.hasTelemetry) p.wheelKmh >= MOVING_KMH
        else stepKmh >= MOVING_KMH || p.gpsKmh >= MOVING_KMH

    /** Distance cumulée (m) à chaque point ; rien n'est ajouté entre deux segments (pause). */
    fun cumulativeDistance(points: List<RidePoint>): DoubleArray {
        val out = DoubleArray(points.size)
        for (i in 1 until points.size) {
            val a = points[i - 1]
            val b = points[i]
            out[i] = out[i - 1] + if (a.segment == b.segment) distance(a.lat, a.lon, b.lat, b.lon) else 0.0
        }
        return out
    }

    fun distance(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_008.8
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * r * asin(min(1.0, sqrt(a)))
    }

    fun stats(points: List<RidePoint>): RideStats {
        if (points.isEmpty()) return RideStats(0, 0, 0, 0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0, -1.0, -1.0, -1, -1)
        var distance = 0.0
        var duration = 0L
        var moving = 0L
        var maxKmh = 0.0
        var gain = 0.0
        var loss = 0.0
        var minAlt = Double.MAX_VALUE
        var maxAlt = -Double.MAX_VALUE
        var refAlt = Double.NaN
        var maxWheel = -1.0
        var maxPwm = -1.0
        var batStart = -1
        var batEnd = -1
        for (i in points.indices) {
            val p = points[i]
            maxKmh = max(maxKmh, p.gpsKmh.toDouble())
            if (p.alt != 0.0) {
                minAlt = min(minAlt, p.alt)
                maxAlt = max(maxAlt, p.alt)
                // Dénivelé par hystérésis : seuls les écarts de plus de ELEVATION_STEP_M comptent.
                if (refAlt.isNaN()) refAlt = p.alt
                else if (p.alt - refAlt >= ELEVATION_STEP_M) { gain += p.alt - refAlt; refAlt = p.alt }
                else if (refAlt - p.alt >= ELEVATION_STEP_M) { loss += refAlt - p.alt; refAlt = p.alt }
            }
            if (p.hasTelemetry) maxWheel = max(maxWheel, p.wheelKmh.toDouble())
            if (!p.pwm.isNaN()) maxPwm = max(maxPwm, p.pwm.toDouble())
            if (p.battery >= 0) { if (batStart < 0) batStart = p.battery; batEnd = p.battery }
            if (i == 0) continue
            val prev = points[i - 1]
            if (prev.segment != p.segment) continue
            val dt = p.time - prev.time
            val d = distance(prev.lat, prev.lon, p.lat, p.lon)
            distance += d
            if (dt > 0) {
                duration += dt
                val kmh = d / 1000.0 / (dt / 3_600_000.0)
                if (dt <= MAX_MOVING_GAP_MS && isMoving(p, kmh)) moving += dt
            }
        }
        if (minAlt == Double.MAX_VALUE) { minAlt = 0.0; maxAlt = 0.0 }
        return RideStats(points.first().time, points.last().time, duration, moving, distance, maxKmh,
            gain, loss, minAlt, maxAlt, points.size, maxWheel, maxPwm, batStart, batEnd)
    }
}

object RideCodec {
    fun pointLine(p: RidePoint): String = buildString {
        append("p,").append(p.time).append(',')
        append(fmt(p.lat, 7)).append(',').append(fmt(p.lon, 7)).append(',').append(fmt(p.alt, 1)).append(',')
        append(fmt(p.gpsKmh.toDouble(), 1)).append(',')
        if (!p.wheelKmh.isNaN()) append(fmt(p.wheelKmh.toDouble(), 1)); append(',')
        if (!p.pwm.isNaN()) append(fmt(p.pwm.toDouble(), 1)); append(',')
        if (p.battery >= 0) append(p.battery); append(',')
        if (!p.voltage.isNaN()) append(fmt(p.voltage.toDouble(), 2)); append(',')
        append(p.segment)
    }

    fun waypointLine(w: RideWaypoint): String =
        "w,${w.time},${fmt(w.lat, 7)},${fmt(w.lon, 7)},${w.label.replace(',', ' ').replace('\n', ' ')}"

    /** Lit un fichier de parcours ; les lignes abîmées (fin coupée par un arrêt brutal) sont ignorées. */
    fun parse(lines: Sequence<String>): RideData {
        val points = ArrayList<RidePoint>()
        val waypoints = ArrayList<RideWaypoint>()
        for (line in lines) {
            val f = line.split(',')
            try {
                when (f.firstOrNull()) {
                    "p" -> if (f.size >= 11) points.add(RidePoint(
                        time = f[1].toLong(), lat = f[2].toDouble(), lon = f[3].toDouble(), alt = f[4].toDouble(),
                        gpsKmh = f[5].toFloat(),
                        wheelKmh = f[6].toFloatOrNull() ?: Float.NaN,
                        pwm = f[7].toFloatOrNull() ?: Float.NaN,
                        battery = f[8].toIntOrNull() ?: -1,
                        voltage = f[9].toFloatOrNull() ?: Float.NaN,
                        segment = f[10].trim().toInt(),
                    ))
                    "w" -> if (f.size >= 5) waypoints.add(RideWaypoint(
                        f[1].toLong(), f[2].toDouble(), f[3].toDouble(), f.subList(4, f.size).joinToString(",")))
                }
            } catch (_: NumberFormatException) {
            }
        }
        return RideData(points, waypoints)
    }

    fun writeMeta(s: RideSummary): String = buildString {
        appendLine("name=${s.name.replace('\n', ' ')}")
        appendLine("waypoints=${s.waypointCount}")
        val t = s.stats
        appendLine("start=${t.startTime}")
        appendLine("end=${t.endTime}")
        appendLine("duration=${t.durationMs}")
        appendLine("moving=${t.movingMs}")
        appendLine("distance=${fmt(t.distanceM, 1)}")
        appendLine("maxKmh=${fmt(t.maxKmh, 1)}")
        appendLine("gain=${fmt(t.elevationGainM, 1)}")
        appendLine("loss=${fmt(t.elevationLossM, 1)}")
        appendLine("minAlt=${fmt(t.minAlt, 1)}")
        appendLine("maxAlt=${fmt(t.maxAlt, 1)}")
        appendLine("points=${t.pointCount}")
        appendLine("maxWheel=${fmt(t.maxWheelKmh, 1)}")
        appendLine("maxPwm=${fmt(t.maxPwm, 1)}")
        appendLine("batStart=${t.batteryStart}")
        appendLine("batEnd=${t.batteryEnd}")
        if (s.wheel.isNotEmpty()) appendLine("wheel=${oneLine(s.wheel)}")
        if (s.logFile.isNotEmpty()) appendLine("log=${oneLine(s.logFile)}")
    }

    fun readMeta(id: String, text: String): RideSummary? {
        val m = text.lineSequence().mapNotNull { l ->
            val i = l.indexOf('='); if (i <= 0) null else l.substring(0, i) to l.substring(i + 1)
        }.toMap()
        return try {
            RideSummary(
                id = id,
                name = m["name"] ?: id,
                waypointCount = m["waypoints"]?.toInt() ?: 0,
                wheel = m["wheel"].orEmpty(),
                logFile = m["log"].orEmpty(),
                stats = RideStats(
                    m.getValue("start").toLong(), m.getValue("end").toLong(),
                    m.getValue("duration").toLong(), m.getValue("moving").toLong(),
                    m.getValue("distance").toDouble(), m.getValue("maxKmh").toDouble(),
                    m.getValue("gain").toDouble(), m.getValue("loss").toDouble(),
                    m.getValue("minAlt").toDouble(), m.getValue("maxAlt").toDouble(),
                    m.getValue("points").toInt(),
                    m["maxWheel"]?.toDouble() ?: -1.0, m["maxPwm"]?.toDouble() ?: -1.0,
                    m["batStart"]?.toInt() ?: -1, m["batEnd"]?.toInt() ?: -1,
                ),
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun fmt(v: Double, decimals: Int) = String.format(Locale.US, "%.${decimals}f", v)
    private fun oneLine(v: String) = v.replace('\n', ' ').replace('\r', ' ')
}

/** Export GPX 1.1 (Strava, Komoot, OsmAnd…) : un segment par portion entre deux pauses. */
object RideGpx {
    fun write(name: String, data: RideData, out: Writer) {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun f(v: Double, d: Int) = String.format(Locale.US, "%.${d}f", v)
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.write("<gpx version=\"1.1\" creator=\"Xtremwheel EUC\" xmlns=\"http://www.topografix.com/GPX/1/1\" xmlns:xw=\"https://xtremwheel.app/gpx/1\">\n")
        out.write("  <metadata><name>${escape(name)}</name>")
        data.points.firstOrNull()?.let { out.write("<time>${iso.format(Date(it.time))}</time>") }
        out.write("</metadata>\n")
        for (w in data.waypoints) {
            out.write("  <wpt lat=\"${f(w.lat, 7)}\" lon=\"${f(w.lon, 7)}\"><time>${iso.format(Date(w.time))}</time><name>${escape(w.label)}</name></wpt>\n")
        }
        out.write("  <trk>\n    <name>${escape(name)}</name>\n    <type>EUC</type>\n")
        var segment = Int.MIN_VALUE
        for (p in data.points) {
            if (p.segment != segment) {
                if (segment != Int.MIN_VALUE) out.write("    </trkseg>\n")
                out.write("    <trkseg>\n")
                segment = p.segment
            }
            out.write("      <trkpt lat=\"${f(p.lat, 7)}\" lon=\"${f(p.lon, 7)}\">")
            if (p.alt != 0.0) out.write("<ele>${f(p.alt, 1)}</ele>")
            out.write("<time>${iso.format(Date(p.time))}</time><extensions>")
            out.write("<xw:gpsSpeed>${f(p.gpsKmh.toDouble(), 1)}</xw:gpsSpeed>")
            if (!p.wheelKmh.isNaN()) out.write("<xw:wheelSpeed>${f(p.wheelKmh.toDouble(), 1)}</xw:wheelSpeed>")
            if (!p.pwm.isNaN()) out.write("<xw:pwm>${f(p.pwm.toDouble(), 1)}</xw:pwm>")
            if (p.battery >= 0) out.write("<xw:battery>${p.battery}</xw:battery>")
            if (!p.voltage.isNaN()) out.write("<xw:voltage>${f(p.voltage.toDouble(), 2)}</xw:voltage>")
            out.write("</extensions></trkpt>\n")
        }
        if (segment != Int.MIN_VALUE) out.write("    </trkseg>\n")
        out.write("  </trk>\n</gpx>\n")
    }

    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
