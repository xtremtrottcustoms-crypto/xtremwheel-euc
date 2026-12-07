package com.xtremwheel.euc.rides

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Statistiques globales des parcours enregistrés (Kotlin pur, testable) : totaux par période,
 * records, kilométrage par roue et rappels d'entretien.
 */
data class RideTotalsSummary(
    val count: Int,
    val distanceM: Double,
    val durationMs: Long,
    val movingMs: Long,
    val elevationGainM: Double,
) {
    val avgMovingKmh: Double get() = if (movingMs > 0) distanceM / 1000.0 / (movingMs / 3_600_000.0) else 0.0
}

data class RideRecords(
    val longest: RideSummary?,
    val fastest: RideSummary?,
    val longestTime: RideSummary?,
    val mostClimb: RideSummary?,
)

enum class RidePeriod { WEEK, MONTH, YEAR, ALL }

object RideTotals {
    fun totals(rides: List<RideSummary>, from: Long = Long.MIN_VALUE): RideTotalsSummary {
        val r = rides.filter { it.stats.startTime >= from }
        return RideTotalsSummary(
            count = r.size,
            distanceM = r.sumOf { it.stats.distanceM },
            durationMs = r.sumOf { it.stats.durationMs },
            movingMs = r.sumOf { it.stats.movingMs },
            elevationGainM = r.sumOf { it.stats.elevationGainM },
        )
    }

    fun records(rides: List<RideSummary>) = RideRecords(
        longest = rides.maxByOrNull { it.stats.distanceM },
        fastest = rides.filter { it.stats.topKmh > 0 }.maxByOrNull { it.stats.topKmh },
        longestTime = rides.maxByOrNull { it.stats.durationMs },
        mostClimb = rides.filter { it.stats.elevationGainM > 0 }.maxByOrNull { it.stats.elevationGainM },
    )

    /** Kilométrage par roue (« » = parcours sans roue connectée), du plus grand au plus petit. */
    fun perWheel(rides: List<RideSummary>): List<Pair<String, RideTotalsSummary>> =
        rides.groupBy { it.wheel }
            .map { (wheel, list) -> wheel to totals(list) }
            .sortedByDescending { it.second.distanceM }

    /** Distance totale (m), pour une roue ou toutes ([wheel] vide). */
    fun distanceFor(rides: List<RideSummary>, wheel: String = ""): Double =
        rides.filter { wheel.isEmpty() || it.wheel == wheel }.sumOf { it.stats.distanceM }

    /** Début de la période (semaine du lundi, mois, année) contenant [now]. */
    fun periodStart(period: RidePeriod, now: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        if (period == RidePeriod.ALL) return Long.MIN_VALUE
        val c = Calendar.getInstance(zone, Locale.FRANCE).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        when (period) {
            RidePeriod.WEEK -> {
                // Lundi = premier jour de la semaine en France.
                val back = (c.get(Calendar.DAY_OF_WEEK) - Calendar.MONDAY + 7) % 7
                c.add(Calendar.DAY_OF_MONTH, -back)
            }
            RidePeriod.MONTH -> c.set(Calendar.DAY_OF_MONTH, 1)
            RidePeriod.YEAR -> c.set(Calendar.DAY_OF_YEAR, 1)
            RidePeriod.ALL -> Unit
        }
        return c.timeInMillis
    }
}

/**
 * Rappel d'entretien (pression des pneus, pneu, plaquettes…) : à refaire tous les
 * [intervalKm] km, comptés sur les parcours enregistrés depuis la dernière fois ([doneAtKm]).
 */
data class MaintenanceItem(
    val id: String,
    val name: String,
    val intervalKm: Double,
    /** Roue concernée (vide : toutes les roues). */
    val wheel: String,
    /** Kilométrage des parcours (de cette roue) au moment où l'entretien a été fait. */
    val doneAtKm: Double,
) {
    fun sinceKm(totalKm: Double): Double = (totalKm - doneAtKm).coerceAtLeast(0.0)
    fun progress(totalKm: Double): Double = if (intervalKm > 0) sinceKm(totalKm) / intervalKm else 0.0
    fun isDue(totalKm: Double): Boolean = progress(totalKm) >= 1.0
}

object MaintenanceCodec {
    private const val SEP = '\u001F'

    fun encode(items: List<MaintenanceItem>): String = items.joinToString("\n") {
        listOf(it.id, clean(it.name), it.intervalKm.toString(), clean(it.wheel), it.doneAtKm.toString())
            .joinToString(SEP.toString())
    }

    fun decode(text: String?): List<MaintenanceItem> = text.orEmpty().lineSequence().mapNotNull { line ->
        val f = line.split(SEP)
        if (f.size < 5) return@mapNotNull null
        try {
            MaintenanceItem(f[0], f[1], f[2].toDouble(), f[3], f[4].toDouble())
        } catch (_: NumberFormatException) {
            null
        }
    }.toList()

    private fun clean(s: String) = s.replace(SEP, ' ').replace('\n', ' ').replace('\r', ' ')
}
