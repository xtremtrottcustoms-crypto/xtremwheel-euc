package com.xtremwheel.euc.rides

import android.content.Context
import android.location.Location
import android.os.SystemClock
import com.xtremwheel.euc.WheelData
import com.xtremwheel.euc.gps.GpsTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import java.io.BufferedWriter
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Enregistrement du parcours en cours (démarrer / pause / reprendre / arrêter).
 *
 * Indépendant du journal CSV de la roue (LoggingService) : il fonctionne avec ou sans roue
 * connectée et ajoute la télémétrie quand elle est disponible. Les positions viennent de
 * [GpsTracker] (propriétaire [GpsTracker.OWNER_RIDE]) et arrivent sur le thread GPS ; chaque
 * point est écrit tout de suite dans le fichier du parcours (vidé toutes les 10 s) : un arrêt
 * brutal ne perd au plus que les dernières secondes. [RideRecorderService] garde le processus
 * au premier plan (type « location ») pour continuer écran éteint.
 */
object RideRecorder {
    enum class Status { IDLE, RECORDING, PAUSED }

    data class State(
        val status: Status = Status.IDLE,
        val id: String? = null,
        val distanceM: Double = 0.0,
        /** Temps enregistré avant la reprise en cours (ms). */
        val recordedMs: Long = 0,
        /** elapsedRealtime du début de la portion en cours (0 si pas en cours). */
        val activeSince: Long = 0,
        val maxKmh: Double = 0.0,
        /** Temps en mouvement (même règle que [RideMath.stats]). */
        val movingMs: Long = 0,
        val pointCount: Int = 0,
        val waypointCount: Int = 0,
    ) {
        val isActive: Boolean get() = status != Status.IDLE

        /** Durée enregistrée, pauses exclues. */
        fun elapsedMs(now: Long = SystemClock.elapsedRealtime()): Long =
            recordedMs + if (status == Status.RECORDING && activeSince > 0) now - activeSince else 0

        /** Vitesse moyenne en mouvement (km/h), comme dans la revue du parcours. */
        fun avgKmh(): Double =
            if (movingMs < 1000) 0.0 else distanceM / 1000.0 / (movingMs / 3_600_000.0)
    }

    /** Précision au-delà de laquelle une position est ignorée. */
    private const val MAX_ACCURACY_M = 30f
    /** Distance minimale entre deux points enregistrés. */
    private const val MIN_STEP_M = 3.0
    /** Vitesse implicite au-delà de laquelle un point est un saut GPS (120 km/h). */
    private const val MAX_PLAUSIBLE_MS = RideMath.MAX_PLAUSIBLE_KMH / 3.6
    private const val FLUSH_MS = 10_000L

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    /** Identifiant du parcours en cours (exclu de la liste des parcours enregistrés). */
    val currentId: String? get() = mutableState.value.id

    private val lock = Any()
    private val points = ArrayList<RidePoint>()
    private val waypoints = ArrayList<RideWaypoint>()
    private var writer: BufferedWriter? = null
    private var segment = 0
    private var last: RidePoint? = null
    private var lastFlush = 0L
    private var appContext: Context? = null
    /** Gel pendant le dialogue d'arrêt (pause sans coupure du tracé). */
    private var held = false
    private var wheelName = ""
    private var logFile = ""

    private val listener: (Location) -> Unit = { onLocation(it) }

    fun defaultName(time: Long): String =
        SimpleDateFormat("'Parcours du' dd/MM/yyyy 'à' HH:mm", Locale.FRANCE).format(Date(time))

    /** @return false si le GPS n'est pas autorisé ou si un parcours est déjà en cours. */
    fun start(context: Context): Boolean = synchronized(lock) {
        if (mutableState.value.isActive) return false
        val ctx = context.applicationContext
        val id = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        try {
            writer = BufferedWriter(FileWriter(RideStore.dataFile(ctx, id), true))
        } catch (e: Exception) {
            Timber.e(e, "Parcours : fichier impossible à créer")
            return false
        }
        appContext = ctx
        points.clear()
        waypoints.clear()
        segment = 0
        last = null
        held = false
        wheelName = ""
        logFile = ""
        lastFlush = SystemClock.elapsedRealtime()
        mutableState.value = State(Status.RECORDING, id, activeSince = SystemClock.elapsedRealtime())
        GpsTracker.addLocationListener(listener)
        if (GpsTracker.acquire(ctx, GpsTracker.OWNER_RIDE, preferGps = true) == GpsTracker.Status.NO_PERMISSION) {
            closeAndReset()
            RideStore.dataFile(ctx, id).delete()
            return false
        }
        Timber.i("Parcours %s démarré", id)
        true
    }

    fun pause(): Unit = synchronized(lock) {
        val s = mutableState.value
        if (s.status != Status.RECORDING) return
        flush()
        mutableState.value = s.copy(status = Status.PAUSED, recordedMs = s.elapsedMs(), activeSince = 0)
    }

    fun resume(): Unit = synchronized(lock) {
        val s = mutableState.value
        if (s.status != Status.PAUSED) return
        // Nouveau segment : pas de ligne droite ni de distance entre le point de pause et la reprise.
        segment++
        last = null
        held = false
        mutableState.value = s.copy(status = Status.RECORDING, activeSince = SystemClock.elapsedRealtime())
    }

    /**
     * Dialogue d'arrêt ouvert : chronomètre et points gelés pour que le parcours enregistré
     * corresponde à ce qui est affiché. Sans effet si le parcours est déjà en pause.
     */
    fun hold(): Unit = synchronized(lock) {
        if (mutableState.value.status != Status.RECORDING) return
        pause()
        held = true
    }

    /** « Continuer » : reprend après [hold], dans le même segment (pas une vraie pause). */
    fun unhold(): Unit = synchronized(lock) {
        val s = mutableState.value
        if (!held || s.status != Status.PAUSED) { held = false; return }
        held = false
        mutableState.value = s.copy(status = Status.RECORDING, activeSince = SystemClock.elapsedRealtime())
    }

    /** Repère à la position actuelle (ou au dernier point). @return le repère, ou null sans position. */
    fun addWaypoint(label: String? = null): RideWaypoint? = synchronized(lock) {
        val s = mutableState.value
        if (!s.isActive) return null
        val fix = GpsTracker.freshFix
        val (lat, lon) = when {
            fix != null -> fix.latitude to fix.longitude
            last != null -> last!!.lat to last!!.lon
            else -> return null
        }
        val w = RideWaypoint(System.currentTimeMillis(), lat, lon,
            label?.takeIf { it.isNotBlank() } ?: "Repère ${s.waypointCount + 1}")
        waypoints.add(w)
        write(RideCodec.waypointLine(w))
        flush()
        mutableState.value = s.copy(waypointCount = waypoints.size)
        w
    }

    /**
     * Arrête et enregistre. @return le résumé, ou null si le parcours est trop court (moins de
     * deux points : fichier supprimé).
     */
    fun stop(name: String? = null): RideSummary? = synchronized(lock) {
        val s = mutableState.value
        val id = s.id ?: return null
        val ctx = appContext ?: return null
        val snapshot = ArrayList(points)
        val wpCount = waypoints.size
        closeAndReset()
        if (snapshot.size < 2) {
            RideStore.dataFile(ctx, id).delete()
            Timber.i("Parcours %s trop court : supprimé", id)
            return null
        }
        // Durée = chronomètre affiché pendant l'enregistrement (pauses exclues), pas seulement
        // l'écart entre le premier et le dernier point.
        val stats = RideMath.stats(snapshot).let { it.copy(durationMs = maxOf(it.durationMs, s.elapsedMs())) }
        val log = logFile.ifEmpty { com.xtremwheel.euc.LoggingService.currentFileName().orEmpty() }
        val summary = RideSummary(id, name?.trim()?.takeIf { it.isNotEmpty() } ?: defaultName(snapshot.first().time),
            stats, wpCount, wheel = wheelName, logFile = log)
        RideStore.saveMeta(ctx, summary)
        Timber.i("Parcours %s enregistré : %d points, %.0f m", id, snapshot.size, summary.stats.distanceM)
        summary
    }

    /** Arrête sans enregistrer (fichier supprimé). */
    fun discard(): Unit = synchronized(lock) {
        val id = mutableState.value.id
        val ctx = appContext
        closeAndReset()
        if (id != null && ctx != null) RideStore.dataFile(ctx, id).delete()
    }

    /** Copie des points à partir de [from] (affichage incrémental sur la carte). */
    fun points(from: Int = 0): List<RidePoint> = synchronized(lock) {
        if (from < 0 || from >= points.size) emptyList() else ArrayList(points.subList(from, points.size))
    }

    fun waypoints(): List<RideWaypoint> = synchronized(lock) { ArrayList(waypoints) }

    private fun closeAndReset() {
        GpsTracker.removeLocationListener(listener)
        GpsTracker.release(GpsTracker.OWNER_RIDE)
        try { writer?.close() } catch (_: Exception) { }
        writer = null
        held = false
        mutableState.value = State()
    }

    private fun onLocation(location: Location): Unit = synchronized(lock) {
        val s = mutableState.value
        if (s.status != Status.RECORDING) return
        if (location.hasAccuracy() && location.accuracy > MAX_ACCURACY_M) return
        var p = RidePoint(
            time = if (location.time > 0) location.time else System.currentTimeMillis(),
            lat = location.latitude, lon = location.longitude,
            alt = if (location.hasAltitude()) location.altitude else 0.0,
            gpsKmh = if (location.hasSpeed()) location.speed * 3.6f else 0f,
            segment = segment,
        ).withTelemetry()
        val prev = last
        var step = 0.0
        var movingDt = 0L
        if (prev != null) {
            step = RideMath.distance(prev.lat, prev.lon, p.lat, p.lon)
            val dtMs = p.time - prev.time
            val dt = dtMs / 1000.0
            if (step < MIN_STEP_M) return
            if (dt > 0 && step / dt > MAX_PLAUSIBLE_MS) return
            // Vitesse absente ou nulle malgré un déplacement réel (certains GPS, localisation
            // réseau, positions simulées) : déduite du déplacement.
            if ((!location.hasSpeed() || location.speed <= 0f) && dt > 0) p = p.copy(gpsKmh = (step / dt * 3.6).toFloat())
            val kmh = if (dt > 0) step / dt * 3.6 else 0.0
            if (dtMs in 1..RideMath.MAX_MOVING_GAP_MS && RideMath.isMoving(p, kmh)) movingDt = dtMs
        }
        if (p.hasTelemetry) {
            if (wheelName.isEmpty()) wheelName = currentWheelName()
            if (logFile.isEmpty()) logFile = com.xtremwheel.euc.LoggingService.currentFileName().orEmpty()
        }
        points.add(p)
        last = p
        write(RideCodec.pointLine(p))
        if (SystemClock.elapsedRealtime() - lastFlush >= FLUSH_MS) flush()
        mutableState.value = s.copy(
            distanceM = s.distanceM + step,
            // Vitesse roue si connue (plus fiable que le GPS), sinon GPS.
            maxKmh = maxOf(s.maxKmh, if (p.hasTelemetry) p.wheelKmh.toDouble() else p.gpsKmh.toDouble()),
            movingMs = s.movingMs + movingDt,
            pointCount = points.size,
        )
    }

    /** Nom de la roue connectée (modèle, sinon nom Bluetooth). */
    private fun currentWheelName(): String = try {
        val wd = WheelData.getInstance()
        listOf(wd?.model, wd?.name).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
    } catch (_: Exception) {
        ""
    }

    /** Ajoute vitesse roue, PWM, batterie et tension si une roue est connectée. */
    private fun RidePoint.withTelemetry(): RidePoint = try {
        val wd = WheelData.getInstance()
        if (wd == null || !wd.isConnected) this
        else copy(
            wheelKmh = wd.speedDouble.toFloat(),
            pwm = wd.calculatedPwm.toFloat(),
            battery = wd.batteryLevel,
            voltage = wd.voltageDouble.toFloat(),
        )
    } catch (_: Exception) {
        this
    }

    private fun write(line: String) {
        try {
            writer?.apply { write(line); newLine() }
        } catch (e: Exception) {
            Timber.w(e, "Parcours : écriture impossible")
        }
    }

    private fun flush() {
        try { writer?.flush() } catch (_: Exception) { }
        lastFlush = SystemClock.elapsedRealtime()
    }
}
