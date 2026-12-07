package com.xtremwheel.euc.weather

import java.util.Locale
import kotlin.math.roundToInt

/** Mise en forme compacte de la météo (téléphone et montre). */
object WeatherFormat {
    /** Vent au-delà duquel l'icône « vent » remplace un ciel calme (km/h). */
    private const val WINDY_KMH = 40.0

    /** Icône selon le code météo WMO d'Open-Meteo. */
    fun icon(code: Int, isDay: Boolean, windKmh: Double = 0.0): String = when (code) {
        0, 1 -> if (windKmh >= WINDY_KMH) "💨" else if (isDay) "☀️" else "🌙"
        2 -> if (windKmh >= WINDY_KMH) "💨" else if (isDay) "⛅" else "☁️"
        3 -> if (windKmh >= WINDY_KMH) "💨" else "☁️"
        45, 48 -> "🌫️"
        in 51..57 -> "🌦️"
        in 61..67, in 80..82 -> "🌧️"
        in 71..77, 85, 86 -> "❄️"
        in 95..99 -> "⛈️"
        else -> "🌡️"
    }

    fun temperature(celsius: Double, fahrenheit: Boolean): String =
        if (fahrenheit) "${(celsius * 9 / 5 + 32).roundToInt()}°F" else "${celsius.roundToInt()}°C"

    fun wind(kmh: Double, mph: Boolean): String =
        if (mph) String.format(Locale.US, "%d mph", (kmh * 0.62137119223733).roundToInt())
        else String.format(Locale.US, "%d km/h", kmh.roundToInt())

    /** Âge court : « 45 min », « 2 h ». */
    fun age(ageMs: Long): String {
        val min = (ageMs / 60_000L).coerceAtLeast(0)
        return if (min < 60) "$min min" else "${min / 60} h"
    }

    /** Ligne principale : icône + température. */
    fun main(w: WeatherService.Weather, fahrenheit: Boolean): String =
        icon(w.weatherCode, w.isDay, w.windKmh) + " " + temperature(w.temperatureC, fahrenheit)

    /** Ligne secondaire : vent, ou âge de la donnée si elle est ancienne (hors-ligne). */
    fun secondary(w: WeatherService.Weather, mph: Boolean): String =
        if (w.isStale) "⏱ " + age(w.ageMs) else "💨 " + wind(w.windKmh, mph)
}
