package com.xtremwheel.euc.trace

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlin.math.cos

/**
 * Position et tracé pour l'écran « Trace » de la montre.
 *
 * La position vient du fournisseur de localisation de Wear OS : quand le téléphone est relié,
 * Wear OS utilise le GPS du téléphone (moins de batterie montre) ; sinon le GPS de la montre.
 * Suivi actif seulement quand l'app montre est au premier plan et que la page Trace est activée.
 * Le tracé reste en mémoire tant que l'app tourne (effacé par un appui long sur l'écran Trace).
 */
object TraceTracker {
    /** Point du tracé (degrés). */
    class Point(val lat: Double, val lon: Double)

    class Fix(
        val lat: Double,
        val lon: Double,
        val speedKmh: Double,
        /** Cap en degrés (0 = nord), ou NaN si inconnu. */
        val bearing: Float,
        val accuracy: Float,
        val receivedAt: Long,
    ) {
        val isFresh get() = SystemClock.elapsedRealtime() - receivedAt < FIX_TIMEOUT_MS
    }

    private const val FIX_TIMEOUT_MS = 8_000L
    private const val MAX_ACCURACY_M = 35f
    private const val MIN_STEP_M = 4f
    private const val MAX_POINTS = 3000
    private const val MAX_PLAUSIBLE_SPEED_MS = 70f

    private val points = ArrayList<Point>()
    private var lastTrack: Location? = null

    @Volatile var fix: Fix? = null
        private set
    @Volatile var distanceM = 0.0
        private set
    /** Dernier cap connu (conservé à l'arrêt pour ne pas faire tourner la vue). */
    @Volatile var heading = 0f
        private set
    @Volatile var running = false
        private set

    private var client: FusedLocationProviderClient? = null
    private val listeners = java.util.concurrent.CopyOnWriteArraySet<() -> Unit>()

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun points(): List<Point> = synchronized(points) { ArrayList(points) }

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            result.locations.forEach { onLocation(it) }
            listeners.forEach { it() }
        }
    }

    @SuppressLint("MissingPermission")
    fun start(context: Context) {
        if (running || !hasPermission(context)) return
        val c = LocationServices.getFusedLocationProviderClient(context.applicationContext)
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1_000L)
            .setMinUpdateIntervalMillis(1_000L)
            .build()
        try {
            c.requestLocationUpdates(request, callback, Looper.getMainLooper())
            client = c
            running = true
            c.lastLocation.addOnSuccessListener { loc ->
                if (loc != null && fix == null) {
                    fix = Fix(loc.latitude, loc.longitude, 0.0, Float.NaN, loc.accuracy, 0L)
                    listeners.forEach { it() }
                }
            }
        } catch (_: Exception) {
            running = false
        }
    }

    fun stop() {
        try { client?.removeLocationUpdates(callback) } catch (_: Exception) { }
        client = null
        running = false
    }

    fun reset() {
        synchronized(points) { points.clear() }
        lastTrack = null
        distanceM = 0.0
        listeners.forEach { it() }
    }

    private fun onLocation(loc: Location) {
        val prev = fix
        val speedMs = if (loc.hasSpeed()) loc.speed else 0f
        var bearing = if (loc.hasBearing() && speedMs > 1.5f) loc.bearing else Float.NaN
        if (bearing.isNaN() && prev != null && prev.isFresh) {
            // Cap calculé entre deux positions assez éloignées.
            val d = FloatArray(2)
            Location.distanceBetween(prev.lat, prev.lon, loc.latitude, loc.longitude, d)
            if (d[0] > 6f) bearing = (d[1] + 360f) % 360f
        }
        if (!bearing.isNaN()) heading = bearing
        fix = Fix(loc.latitude, loc.longitude, speedMs * 3.6, bearing, loc.accuracy, SystemClock.elapsedRealtime())

        if (loc.hasAccuracy() && loc.accuracy > MAX_ACCURACY_M) return
        val last = lastTrack
        if (last == null) {
            add(loc)
            return
        }
        val step = last.distanceTo(loc)
        val dt = (loc.time - last.time) / 1000f
        if (step < MIN_STEP_M) return
        if (dt > 0f && step / dt > MAX_PLAUSIBLE_SPEED_MS) return
        // Grand trou (app en pause) : pas de distance comptée, le tracé reprend simplement.
        if (dt < 30f) distanceM += step
        add(loc)
    }

    private fun add(loc: Location) {
        lastTrack = loc
        synchronized(points) {
            points.add(Point(loc.latitude, loc.longitude))
            // Trajet très long : on garde un point sur deux dans la plus ancienne moitié.
            if (points.size > MAX_POINTS) {
                val half = points.size / 2
                val thinned = ArrayList<Point>(points.size)
                for (i in 0 until half) if (i % 2 == 0) thinned.add(points[i])
                thinned.addAll(points.subList(half, points.size))
                points.clear()
                points.addAll(thinned)
            }
        }
    }

    /** Position en mètres (est, nord) de [p] par rapport à ([lat0], [lon0]). */
    fun toMeters(lat0: Double, lon0: Double, lat: Double, lon: Double, out: DoubleArray) {
        out[0] = (lon - lon0) * 111_320.0 * cos(Math.toRadians(lat0))
        out[1] = (lat - lat0) * 110_574.0
    }
}
