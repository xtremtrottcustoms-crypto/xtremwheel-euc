package com.xtremwheel.euc.gps

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import com.xtremwheel.euc.utils.PermissionsUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.osmdroid.util.GeoPoint
import timber.log.Timber

/**
 * Source unique de la position GPS en direct (Xtremwheel EUC).
 *
 * - Les mises à jour arrivent sur un thread dédié : le thread UI n'est jamais bloqué.
 * - Comptage de références par « propriétaire » : l'enregistreur de trajet ([OWNER_LOGGING])
 *   et la carte en direct ([OWNER_LIVE_MAP]) peuvent l'utiliser en même temps ; le GPS
 *   s'arrête quand plus personne n'en a besoin (économie de batterie).
 * - Le tracé en cours est filtré (précision, distance minimale, sauts aberrants) pour
 *   rester léger en mémoire même sur un long trajet.
 */
object GpsTracker {
    const val OWNER_LOGGING = "logging"
    const val OWNER_LIVE_MAP = "live_map"
    /** Enregistrement d'un parcours depuis la carte (rides/RideRecorder). */
    const val OWNER_RIDE = "ride"

    /** Intervalle de relevé : 1 s, bon compromis précision / batterie. */
    private const val UPDATE_INTERVAL_MS = 1000L
    /** Au-delà, la position est considérée comme perdue. */
    const val FIX_TIMEOUT_MS = 6000L
    /** Distance minimale entre deux points du tracé. */
    private const val MIN_TRACK_STEP_M = 4f
    /** Précision au-delà de laquelle un point est ignoré pour le tracé. */
    private const val MAX_ACCURACY_M = 35f
    /** Vitesse implicite au-delà de laquelle un point est considéré comme un saut GPS. */
    private const val MAX_PLAUSIBLE_SPEED_MS = 70f // ~250 km/h

    enum class Status { STOPPED, NO_PERMISSION, PROVIDER_DISABLED, SEARCHING, FIX }

    data class GpsFix(
        val latitude: Double,
        val longitude: Double,
        /** km/h */
        val speedKmh: Double,
        val bearing: Float,
        val hasBearing: Boolean,
        val altitude: Double,
        val accuracy: Float,
        /** Horodatage système de la position (ms). */
        val time: Long,
        /** SystemClock.elapsedRealtime() à la réception (ms). */
        val receivedAt: Long,
    ) {
        val isFresh: Boolean
            get() = SystemClock.elapsedRealtime() - receivedAt <= FIX_TIMEOUT_MS
    }

    data class State(
        val status: Status = Status.STOPPED,
        val fix: GpsFix? = null,
        val provider: String = "",
        /** Distance GPS cumulée du tracé en cours (m). */
        val distance: Double = 0.0,
        /** Nombre de points du tracé (sert de « version » pour l'affichage incrémental). */
        val trackSize: Int = 0,
    )

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    private val owners = HashSet<String>()
    private val track = ArrayList<GeoPoint>()
    private var lastTrackLocation: Location? = null
    private var distance = 0.0
    private var provider = LocationManager.GPS_PROVIDER
    private var thread: HandlerThread? = null
    private var locationManager: LocationManager? = null

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = onNewLocation(location)

        override fun onProviderEnabled(provider: String) {
            if (provider == this@GpsTracker.provider) {
                update { it.copy(status = if (it.fix?.isFresh == true) Status.FIX else Status.SEARCHING) }
            }
        }

        override fun onProviderDisabled(provider: String) {
            if (provider == this@GpsTracker.provider) {
                update { it.copy(status = Status.PROVIDER_DISABLED) }
            }
        }

        @Deprecated("Requis pour l'API 28 et inférieure.")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    /** Positions brutes (thread GPS), pour l'enregistreur de parcours. */
    private val locationListeners = java.util.concurrent.CopyOnWriteArraySet<(Location) -> Unit>()

    fun addLocationListener(l: (Location) -> Unit) { locationListeners.add(l) }
    fun removeLocationListener(l: (Location) -> Unit) { locationListeners.remove(l) }

    /** Dernière position encore valide (moins de [FIX_TIMEOUT_MS]), sinon null. */
    val freshFix: GpsFix?
        get() = mutableState.value.fix?.takeIf { it.isFresh }

    /**
     * Démarre (ou partage) le suivi GPS.
     * @param preferGps utilise le GPS si disponible, sinon la localisation réseau.
     * @return l'état après démarrage (permet d'afficher la bonne erreur).
     */
    @Synchronized
    fun acquire(context: Context, owner: String, preferGps: Boolean = true): Status {
        val appContext = context.applicationContext
        if (!PermissionsUtil.checkLocationPermission(appContext)) {
            update { it.copy(status = Status.NO_PERMISSION) }
            return Status.NO_PERMISSION
        }
        owners.add(owner)
        if (locationManager != null) {
            return mutableState.value.status
        }
        val lm = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val gpsEnabled = runCatching { lm.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        val netEnabled = runCatching { lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
        provider = when {
            preferGps && gpsEnabled -> LocationManager.GPS_PROVIDER
            netEnabled -> LocationManager.NETWORK_PROVIDER
            else -> LocationManager.GPS_PROVIDER
        }
        val handlerThread = HandlerThread("XtremwheelGps").apply { start() }
        return try {
            requestUpdates(lm, handlerThread.looper)
            thread = handlerThread
            locationManager = lm
            val status = if (gpsEnabled || netEnabled) Status.SEARCHING else Status.PROVIDER_DISABLED
            update { it.copy(status = status, provider = provider) }
            lastKnown(lm)?.let { seed -> update { it.copy(fix = seed.toFix(stale = true)) } }
            status
        } catch (e: SecurityException) {
            Timber.wtf(e, "GPS : permission refusée")
            handlerThread.quitSafely()
            owners.remove(owner)
            update { it.copy(status = Status.NO_PERMISSION) }
            Status.NO_PERMISSION
        } catch (e: Exception) {
            Timber.wtf(e, "GPS : impossible de démarrer")
            handlerThread.quitSafely()
            owners.remove(owner)
            update { it.copy(status = Status.PROVIDER_DISABLED) }
            Status.PROVIDER_DISABLED
        }
    }

    /** Libère le suivi pour ce propriétaire ; arrête le GPS si plus personne ne l'utilise. */
    @Synchronized
    fun release(owner: String) {
        owners.remove(owner)
        if (owners.isNotEmpty()) return
        try {
            locationManager?.removeUpdates(listener)
        } catch (_: Exception) {
        }
        thread?.quitSafely()
        thread = null
        locationManager = null
        update { it.copy(status = Status.STOPPED) }
    }

    fun isActive(owner: String): Boolean = synchronized(this) { owners.contains(owner) }

    /** Remet à zéro le tracé en cours (début d'un nouveau trajet). */
    fun resetTrack() {
        synchronized(track) {
            track.clear()
            lastTrackLocation = null
            distance = 0.0
        }
        update { it.copy(distance = 0.0, trackSize = 0) }
    }

    /** Copie des points du tracé à partir de [fromIndex] (affichage incrémental). */
    fun trackPoints(fromIndex: Int = 0): List<GeoPoint> = synchronized(track) {
        if (fromIndex >= track.size || fromIndex < 0) emptyList()
        else ArrayList(track.subList(fromIndex, track.size))
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates(lm: LocationManager, looper: Looper) {
        lm.requestLocationUpdates(provider, UPDATE_INTERVAL_MS, 0f, listener, looper)
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(lm: LocationManager): Location? = try {
        listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    } catch (_: Exception) {
        null
    }

    private fun onNewLocation(location: Location) {
        val fix = location.toFix(stale = false)
        locationListeners.forEach {
            try { it(location) } catch (e: Exception) { Timber.w(e, "GPS : écouteur en erreur") }
        }
        var newDistance: Double
        var size: Int
        synchronized(track) {
            val accurateEnough = !location.hasAccuracy() || location.accuracy <= MAX_ACCURACY_M
            val last = lastTrackLocation
            if (accurateEnough) {
                if (last == null) {
                    addPoint(location)
                } else {
                    val step = last.distanceTo(location)
                    val dt = (location.time - last.time) / 1000f
                    val plausible = dt <= 0f || step / dt <= MAX_PLAUSIBLE_SPEED_MS
                    if (step >= MIN_TRACK_STEP_M && plausible) {
                        distance += step
                        addPoint(location)
                    }
                }
            }
            newDistance = distance
            size = track.size
        }
        update {
            it.copy(status = Status.FIX, fix = fix, distance = newDistance, trackSize = size)
        }
    }

    private fun addPoint(location: Location) {
        track.add(GeoPoint(location.latitude, location.longitude, location.altitude))
        lastTrackLocation = location
    }

    private fun Location.toFix(stale: Boolean) = GpsFix(
        latitude = latitude,
        longitude = longitude,
        speedKmh = if (hasSpeed()) speed * 3.6 else 0.0,
        bearing = bearing,
        hasBearing = hasBearing(),
        altitude = altitude,
        accuracy = if (hasAccuracy()) accuracy else 0f,
        time = time,
        receivedAt = if (stale) 0L else SystemClock.elapsedRealtime(),
    )

    private fun update(block: (State) -> State) {
        while (true) {
            val prev = mutableState.value
            if (mutableState.compareAndSet(prev, block(prev))) return
        }
    }
}
