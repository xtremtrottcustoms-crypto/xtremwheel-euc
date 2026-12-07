package com.xtremwheel.euc.utils

import com.google.common.truth.Truth.assertThat
import com.xtremwheel.euc.weather.WeatherFormat
import com.xtremwheel.euc.weather.WeatherService
import org.junit.Test

class WeatherTest {

    private val sample = """
        {"latitude":48.86,"longitude":2.35,"current_units":{"temperature_2m":"°C"},
         "current":{"time":"2026-12-04T10:00","interval":900,"temperature_2m":17.6,
         "weather_code":61,"wind_speed_10m":12.4,"is_day":1}}
    """.trimIndent()

    @Test
    fun `parse lit la reponse Open-Meteo`() {
        val w = WeatherService.parse(sample, 48.86, 2.35, now = 1000L)!!
        assertThat(w.temperatureC).isEqualTo(17.6)
        assertThat(w.weatherCode).isEqualTo(61)
        assertThat(w.windKmh).isEqualTo(12.4)
        assertThat(w.isDay).isTrue()
        assertThat(w.fetchedAt).isEqualTo(1000L)
    }

    @Test
    fun `parse renvoie null sur une reponse invalide`() {
        assertThat(WeatherService.parse("{}", 0.0, 0.0)).isNull()
        assertThat(WeatherService.parse("pas du json", 0.0, 0.0)).isNull()
    }

    @Test
    fun `format compact et unites`() {
        val w = WeatherService.parse(sample, 48.86, 2.35)!!
        assertThat(WeatherFormat.main(w, fahrenheit = false)).isEqualTo("🌧️ 18°C")
        assertThat(WeatherFormat.main(w, fahrenheit = true)).isEqualTo("🌧️ 64°F")
        assertThat(WeatherFormat.secondary(w, mph = false)).isEqualTo("💨 12 km/h")
        assertThat(WeatherFormat.secondary(w, mph = true)).isEqualTo("💨 8 mph")
    }

    @Test
    fun `icones selon le code WMO et le vent`() {
        assertThat(WeatherFormat.icon(0, isDay = true)).isEqualTo("☀️")
        assertThat(WeatherFormat.icon(0, isDay = false)).isEqualTo("🌙")
        assertThat(WeatherFormat.icon(0, isDay = true, windKmh = 50.0)).isEqualTo("💨")
        assertThat(WeatherFormat.icon(45, isDay = true)).isEqualTo("🌫️")
        assertThat(WeatherFormat.icon(95, isDay = true)).isEqualTo("⛈️")
    }

    @Test
    fun `donnee ancienne affiche son age`() {
        val old = WeatherService.parse(sample, 0.0, 0.0, now = System.currentTimeMillis() - 2 * 3_600_000L)!!
        assertThat(old.isStale).isTrue()
        assertThat(WeatherFormat.secondary(old, mph = false)).isEqualTo("⏱ 2 h")
        assertThat(WeatherFormat.age(45 * 60_000L)).isEqualTo("45 min")
    }
}
