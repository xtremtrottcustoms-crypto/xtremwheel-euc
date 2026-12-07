package com.xtremwheel.euc.weather

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.gps.GpsTracker
import com.xtremwheel.euc.utils.PermissionsUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Météo en direct géolocalisée (Xtremwheel EUC), via Open-Meteo (gratuit, sans clé).
 *
 * - Position : celle déjà connue de l'application ([GpsTracker], ou dernière position connue
 *   d'Android, ou dernière position enregistrée). Aucun suivi GPS supplémentaire n'est lancé.
 * - Réseau : uniquement au démarrage, puis toutes les [REFRESH_MS] ou après [MOVE_REFRESH_M]
 *   de déplacement (ou sur demande). Requêtes hors thread UI.
 * - Hors-ligne : la dernière météo est gardée en cache avec son horodatage et reste affichée,
 *   marquée « ancienne » au-delà de [STALE_MS].
 */
object WeatherService : KoinComponent {
    const val REFRESH_MS = 15 * 60_000L
    const val STALE_MS = 30 * 60_000L
    private const val MOVE_REFRESH_M = 5_000f
    private const val CHECK_INTERVAL_MS = 60_000L
    private const val RETRY_AFTER_FAILURE_MS = 5 * 60_000L
    private const val PREFS = "xtremwheel_weather"

    data class Weather(
        val temperatureC: Double,
        val weatherCode: Int,
        val windKmh: Double,
        val isDay: Boolean,
        /** Heure de réception (ms, horloge murale). */
        val fetchedAt: Long,
        val latitude: Double,
        val longitude: Double,
    ) {
        val ageMs: Long get() = System.currentTimeMillis() - fetchedAt
        val isStale: Boolean get() = ageMs > STALE_MS
    }

    private val appConfig: AppConfig get() = get()
    private val mutableWeather = MutableStateFlow<Weather?>(null)
    val weather: StateFlow<Weather?> = mutableWeather.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null
    @Volatile private var forceRefresh = false
    @Volatile private var lastFailureAt = 0L
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    /** Météo à afficher (null si désactivée ou jamais reçue). */
    val current: Weather?
        get() = if (isEnabled()) mutableWeather.value else null

    fun isEnabled(): Boolean = try {
        appConfig.showWeather
    } catch (_: Exception) {
        false
    }

    /** Démarre la boucle (sans effet si la météo est désactivée ou déjà démarrée). */
    @Synchronized
    fun start(context: Context) {
        if (!isEnabled()) {
            stop()
            return
        }
        val appContext = context.applicationContext
        if (mutableWeather.value == null) {
            mutableWeather.value = loadCache(appContext)
        }
        if (loop?.isActive == true) return
        loop = scope.launch {
            while (isActive) {
                try {
                    refreshIfNeeded(appContext)
                } catch (e: Exception) {
                    Timber.w(e, "Météo : échec de la mise à jour")
                }
                delay(CHECK_INTERVAL_MS)
            }
        }
    }

    /** Arrête toute requête réseau (météo désactivée ou application fermée). */
    @Synchronized
    fun stop() {
        loop?.cancel()
        loop = null
    }

    /** Force une mise à jour dès que possible. */
    fun refreshNow(context: Context) {
        forceRefresh = true
        lastFailureAt = 0L
        scope.launch {
            try {
                refreshIfNeeded(context.applicationContext)
            } catch (e: Exception) {
                Timber.w(e, "Météo : échec de la mise à jour forcée")
            }
        }
    }

    private suspend fun refreshIfNeeded(context: Context) {
        if (!isEnabled()) return
        val position = currentPosition(context) ?: return
        val cached = mutableWeather.value
        val now = System.currentTimeMillis()
        val moved = cached?.let {
            val res = FloatArray(1)
            Location.distanceBetween(it.latitude, it.longitude, position.first, position.second, res)
            res[0] > MOVE_REFRESH_M
        } ?: true
        val needed = forceRefresh || cached == null || cached.ageMs >= REFRESH_MS || moved
        if (!needed) return
        if (!forceRefresh && now - lastFailureAt < RETRY_AFTER_FAILURE_MS) return
        forceRefresh = false
        val fresh = fetch(position.first, position.second)
        if (fresh != null) {
            lastFailureAt = 0L
            mutableWeather.value = fresh
            saveCache(context, fresh)
        } else {
            lastFailureAt = now
        }
    }

    /** Position déjà connue de l'application, sans démarrer de suivi GPS. */
    @SuppressLint("MissingPermission")
    private fun currentPosition(context: Context): Pair<Double, Double>? {
        GpsTracker.state.value.fix?.let { return it.latitude to it.longitude }
        if (PermissionsUtil.checkLocationPermission(context)) {
            try {
                val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
                listOf(LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
                    .maxByOrNull { it.time }
                    ?.let { return it.latitude to it.longitude }
            } catch (_: Exception) {
            }
        }
        val lat = appConfig.lastLocationLaltitude
        val lon = appConfig.lastLocationLongitude
        return if (lat != 0.0 || lon != 0.0) lat to lon else null
    }

    private fun fetch(lat: Double, lon: Double): Weather? {
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f" +
                    "&current=temperature_2m,weather_code,wind_speed_10m,is_day&wind_speed_unit=kmh&timezone=auto",
            lat, lon
        )
        return try {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return null
                parse(response.body.string(), lat, lon)
            }
        } catch (e: Exception) {
            Timber.i("Météo indisponible (hors-ligne ?) : %s", e.localizedMessage)
            null
        }
    }

    /** Analyse la réponse Open-Meteo (exposé pour les tests). */
    fun parse(json: String, lat: Double, lon: Double, now: Long = System.currentTimeMillis()): Weather? = try {
        val c = JSONObject(json).getJSONObject("current")
        Weather(
            temperatureC = c.getDouble("temperature_2m"),
            weatherCode = c.optInt("weather_code", 0),
            windKmh = c.optDouble("wind_speed_10m", 0.0),
            isDay = c.optInt("is_day", 1) == 1,
            fetchedAt = now,
            latitude = lat,
            longitude = lon,
        )
    } catch (e: Exception) {
        Timber.w("Météo : réponse illisible")
        null
    }

    private fun saveCache(context: Context, w: Weather) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putFloat("temp", w.temperatureC.toFloat())
            .putInt("code", w.weatherCode)
            .putFloat("wind", w.windKmh.toFloat())
            .putBoolean("day", w.isDay)
            .putLong("at", w.fetchedAt)
            .putFloat("lat", w.latitude.toFloat())
            .putFloat("lon", w.longitude.toFloat())
            .apply()
    }

    private fun loadCache(context: Context): Weather? {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.contains("at")) return null
        return Weather(
            temperatureC = p.getFloat("temp", 0f).toDouble(),
            weatherCode = p.getInt("code", 0),
            windKmh = p.getFloat("wind", 0f).toDouble(),
            isDay = p.getBoolean("day", true),
            fetchedAt = p.getLong("at", 0L),
            latitude = p.getFloat("lat", 0f).toDouble(),
            longitude = p.getFloat("lon", 0f).toDouble(),
        )
    }
}
