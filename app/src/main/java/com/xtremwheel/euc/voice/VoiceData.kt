package com.xtremwheel.euc.voice

import android.content.Context
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.WheelData
import com.xtremwheel.euc.utils.SpeedLimiter
import com.xtremwheel.euc.weather.WeatherService
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber

/**
 * Lecture centralisée des valeurs interrogeables à la voix (Xtremwheel EUC) : simple lecture des
 * getters existants de WheelData, du cache météo et de l'état du bridage. Rien n'est envoyé à la
 * roue, la télémétrie n'est pas touchée.
 */
object VoiceData : KoinComponent {

    private val appConfig: AppConfig get() = get()

    fun snapshot(context: Context): VoiceQueries.Snapshot {
        val mph = safe(false) { appConfig.useMph }
        val fahrenheit = safe(false) { appConfig.useFahrenheit }
        val weatherEnabled = safe(false) { WeatherService.isEnabled() }
        val weather = safe(null) {
            WeatherService.current?.let {
                VoiceQueries.WeatherInfo(it.temperatureC, it.weatherCode, it.windKmh, it.isStale)
            }
        }
        val limiter = safe(false) { SpeedLimiter.isActive(context) }
        val wd = WheelData.getInstance()
        if (wd == null || !wd.isConnected) {
            return VoiceQueries.Snapshot(
                connected = false, mph = mph, fahrenheit = fahrenheit,
                weatherEnabled = weatherEnabled, weather = weather, limiterActive = limiter,
            )
        }
        return safe(VoiceQueries.Snapshot(connected = false)) {
            VoiceQueries.Snapshot(
                connected = true,
                battery = wd.batteryLevel,
                pwm = wd.calculatedPwm,
                maxPwm = wd.maxPwm,
                speedKmh = wd.speedDouble,
                topSpeedKmh = wd.topSpeedDouble,
                avgSpeedKmh = wd.averageRidingSpeedDouble,
                voltage = wd.voltageDouble,
                distanceKm = wd.distanceDouble,
                mph = mph,
                fahrenheit = fahrenheit,
                weatherEnabled = weatherEnabled,
                weather = weather,
                limiterActive = limiter,
                rideKm = safe(0.0) { wd.distanceFromStart / 1000.0 },
                batteryUsedPct = safe(0.0) { wd.averageBatteryConsumption },
                learnedPctPerKm = safe(0.0) { RangeLearner.learnedRate(context, wd.mac) },
                capacityWh = safe(0) { appConfig.batteryCapacity },
                wheelTempC = safe(0) { wd.temperature },
                maxWheelTempC = safe(0) { wd.maxTemp },
                ridingSeconds = safe(0) { wd.ridingTimeSeconds },
                powerW = safe(0.0) { wd.powerDouble },
            )
        }
    }

    private inline fun <T> safe(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        Timber.w(e, "Réponse vocale : valeur illisible")
        fallback
    }
}
