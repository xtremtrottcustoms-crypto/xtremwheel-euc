package com.xtremwheel.euc.data

import android.content.Context
import android.net.Uri
import android.os.Build
import com.xtremwheel.euc.R
import com.xtremwheel.euc.utils.LogHeaderEnum
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import timber.log.Timber
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.ArrayList
import java.util.Locale

object TripParser: KoinComponent {
    private val dao: TripDao by inject()
    @Volatile
    private var lastErrorValue: String? = null

    val lastError: String
        get() {
            val res = lastErrorValue ?: ""
            lastErrorValue = null
            return res
        }

    fun parseFile(context: Context, fileName: String, path: String, uri: Uri): Pair<List<LogTick>, TripDataDbEntry?> {
        lastErrorValue = null
        val inputStream: InputStream?
        try {
            inputStream = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                // Android 9 or less
                FileInputStream(File(path))
            } else {
                // Android 10+
                context.contentResolver.openInputStream(uri)
            }
        } catch (ex: Exception) {
            lastErrorValue = ex.localizedMessage
            Timber.wtf(lastErrorValue)
            return Pair(emptyList(), null)
        }
        return parseFile(context, fileName, inputStream)
    }

    fun parseFile(context: Context, fileName: String, inputStream: InputStream?): Pair<List<LogTick>, TripDataDbEntry?> {
        lastErrorValue = null
        if (inputStream == null) {
            lastErrorValue = context.getString(R.string.error_inputstream_null)
            Timber.wtf(lastErrorValue)
            return Pair(emptyList(), null)
        }

        // En-tête local : TripParser est appelé en parallèle par la liste des trajets.
        val header = HashMap<LogHeaderEnum, Int>()
        val reader = BufferedReader(InputStreamReader(inputStream))
        val headerLine = reader.readLine()?.split(",")?.toTypedArray()
        if (headerLine == null) {
            inputStream.close()
            lastErrorValue = context.getString(R.string.error_inputstream_null)
            return Pair(emptyList(), null)
        }
        for (i in headerLine.indices) {
            try {
                header[LogHeaderEnum.valueOf(headerLine[i].trim().uppercase())] = i
            } catch (ignored: IllegalArgumentException) {
            }
        }
        if (!header.containsKey(LogHeaderEnum.DATE) || !header.containsKey(LogHeaderEnum.TIME)) {
            inputStream.close()
            lastErrorValue = context.getString(R.string.error_this_file_without_gps, fileName)
            Timber.wtf(lastErrorValue)
            return Pair(emptyList(), null)
        }

        fun List<String>.str(col: LogHeaderEnum): String? = header[col]?.let { getOrNull(it) }
        fun List<String>.dbl(col: LogHeaderEnum): Double = str(col)?.toDoubleOrNull() ?: 0.0
        fun List<String>.int(col: LogHeaderEnum): Int = str(col)?.let { it.toIntOrNull() ?: it.toDoubleOrNull()?.toInt() } ?: 0

        val sdfTime = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        val sdfFullDate = SimpleDateFormat("dd HH:mm:ss.SSS", Locale.US)
        val resultList = ArrayList<LogTick>()

        try {
            reader.forEachLine { line ->
                if (line.isNotEmpty()) {
                    val row = line.split(",")
                    val timeString = row.str(LogHeaderEnum.TIME) ?: return@forEachLine
                    val dateString = row.str(LogHeaderEnum.DATE) ?: return@forEachLine
                    // Ligne tronquée (coupure pendant l'écriture) : ignorée au lieu de faire échouer tout le fichier.
                    val fullDate = sdfFullDate.parse("$dateString $timeString", ParsePosition(8)) ?: return@forEachLine
                    val time = sdfTime.parse(timeString, ParsePosition(0)) ?: return@forEachLine
                    val logTick = LogTick(
                        timeString = timeString,
                        timePlusDayOfWeek = fullDate.time / 100f,
                        time = time.time / 100f,
                        latitude = row.dbl(LogHeaderEnum.LATITUDE),
                        longitude = row.dbl(LogHeaderEnum.LONGITUDE),
                        altitude = row.dbl(LogHeaderEnum.GPS_ALT),
                        batteryLevel = row.int(LogHeaderEnum.BATTERY_LEVEL),
                        voltage = row.dbl(LogHeaderEnum.VOLTAGE),
                        current = row.dbl(LogHeaderEnum.CURRENT),
                        power = row.dbl(LogHeaderEnum.POWER),
                        speed = row.dbl(LogHeaderEnum.SPEED),
                        speedGps = row.dbl(LogHeaderEnum.GPS_SPEED),
                        temperature = row.int(LogHeaderEnum.SYSTEM_TEMP),
                        pwm = row.dbl(LogHeaderEnum.PWM),
                        distance = row.int(LogHeaderEnum.DISTANCE),
                        totalDistance = row.int(LogHeaderEnum.TOTALDISTANCE)
                    )
                    resultList.add(logTick)
                }
            }
        } catch (ex: Exception) {
            lastErrorValue = ex.localizedMessage
            Timber.wtf(lastErrorValue)
            return Pair(resultList, null)
        } finally {
            inputStream.close()
        }

        if (resultList.isEmpty()) {
            return Pair(resultList, null)
        }

        var trip = dao.getTripByFileName(fileName)
        if (trip == null) {
            dao.insert(TripDataDbEntry(fileName = fileName))
            // Relecture pour obtenir l'id auto-généré, sinon update() ne trouve pas la ligne.
            trip = dao.getTripByFileName(fileName) ?: TripDataDbEntry(fileName = fileName)
        }
        try {
            val first = resultList.first()
            val last = resultList.last()
            trip.apply {
                duration = ((last.time - first.time) / 600.0).toInt()
                if (duration < 0) {
                    // +24 hours in minutes
                    duration += 1440
                }
                var timeToExclude = 0f
                var beforeTime = first.time // 1/10 sec
                var firstTotalDistance = 0

                resultList.forEach {
                    // If time between ticks more than 1 sec, we need to exclude this time
                    // or if time between ticks more than -1 hour (360 sec) next day ticks will be excluded
                    val timeBetween = it.time - beforeTime
                    if (-3600_0 > timeBetween || timeBetween > 10) {
                        timeToExclude += timeBetween
                    }
                    beforeTime = it.time

                    if (firstTotalDistance == 0 && it.totalDistance > 0) {
                        firstTotalDistance = it.totalDistance
                    }
                    maxSpeedGps = maxSpeedGps.coerceAtLeast(it.speedGps.toFloat())
                    maxCurrent = maxCurrent.coerceAtLeast(it.current.toFloat())
                    maxPwm = maxPwm.coerceAtLeast(it.pwm.toFloat())
                }

                val maxTotalDistance = resultList.subList(0.coerceAtLeast(resultList.size - 10), resultList.size).maxOf { it.totalDistance }
                val logDuration = (last.time - first.time - timeToExclude) / 600
                distance = maxTotalDistance - firstTotalDistance
                if (distance <= 0) {
                    // Roue sans compteur total : on se rabat sur la distance GPS.
                    distance = gpsDistance(resultList).toInt()
                }
                val powers = resultList.map { it.power }
                maxPower = powers.max().toFloat()
                val speeds = resultList.map { it.speed }
                maxSpeed = speeds.max().toFloat()
                avgSpeed = speeds.average().toFloat()
                consumptionTotal = powers.average().toFloat() * logDuration / 60F
                consumptionByKm = if (distance > 0) {
                    consumptionTotal * 1000F / distance
                } else {
                    0F
                }
            }
            dao.update(trip)
        } catch (ex: Exception) {
            lastErrorValue = ex.localizedMessage
            Timber.wtf(lastErrorValue)
        }

        return Pair(resultList, trip)
    }

    /** Distance GPS (m) calculée à partir des points valides, en ignorant les sauts aberrants. */
    fun gpsDistance(ticks: List<LogTick>): Double {
        var total = 0.0
        var prev: LogTick? = null
        val res = FloatArray(1)
        for (t in ticks) {
            if (t.latitude == 0.0 && t.longitude == 0.0) continue
            val p = prev
            if (p != null && (p.latitude != t.latitude || p.longitude != t.longitude)) {
                android.location.Location.distanceBetween(p.latitude, p.longitude, t.latitude, t.longitude, res)
                if (res[0] < 500f) total += res[0]
            }
            prev = t
        }
        return total
    }
}
