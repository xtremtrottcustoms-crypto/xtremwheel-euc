package com.xtremwheel.euc.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.WheelData
import com.xtremwheel.euc.databinding.ActivityLiveMapBinding
import com.xtremwheel.euc.gps.GpsTracker
import com.xtremwheel.euc.rides.RideFormat
import com.xtremwheel.euc.rides.RideListActivity
import com.xtremwheel.euc.rides.RideRecorder
import com.xtremwheel.euc.rides.RideRecorderService
import com.xtremwheel.euc.rides.RideReviewActivity
import com.xtremwheel.euc.rides.RideTrackOverlay
import com.xtremwheel.euc.rides.TrackColorMode
import com.xtremwheel.euc.rides.TrackColors
import com.xtremwheel.euc.utils.MathsUtil
import com.xtremwheel.euc.utils.PermissionsUtil
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.ScaleBarOverlay
import java.util.Locale

/**
 * Carte en direct : position actuelle, cap, tracé en cours et centrage auto/manuel.
 * Enregistrement de parcours (bouton rouge) : pause, repères, arrêt avec nom, via
 * [RideRecorderService] qui continue en arrière-plan. Petits boutons à droite : « Mes parcours » et couleur du tracé.
 * Écran séparé pour ne pas encombrer l'écran de conduite. Les données viennent de
 * [GpsTracker] ; si aucun enregistrement n'est en cours, la carte démarre le GPS
 * elle-même et le libère en quittant l'écran.
 */
class LiveMapActivity : AppCompatActivity() {
    private val appConfig: AppConfig by inject()
    private lateinit var binding: ActivityLiveMapBinding
    private lateinit var map: MapView
    private lateinit var trackLine: Polyline
    private lateinit var trackGlow: Polyline
    private lateinit var positionMarker: Marker

    private var followPosition = true
    private var drawnPoints = 0
    private var firstFix = true
    private var centeredOnFix = false
    private var gpsDialogShown = false
    private var permissionAsked = false
    private var tileWarning: String? = null
    private lateinit var colors: MapTheme.Colors
    private lateinit var rideTrack: RideTrackOverlay
    private lateinit var fmt: RideFormat
    private val waypointMarkers = ArrayList<Marker>()
    private var colorMode = TrackColorMode.THEME
    /** Dernier geste sur la carte (elapsedRealtime) : le suivi reprend après [FOLLOW_RESUME_MS]. */
    private var lastTouchAt = 0L
    private var lastRideStatus = RideRecorder.Status.IDLE
    private var lastDot = 0

    /** Android 13+ : notification du parcours en cours (l'enregistrement marche aussi sans). */
    private val notificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { startRide() }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (PermissionsUtil.checkLocationPermission(this)) {
            startTracking()
        } else {
            showPermissionDenied()
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OsmConfig.init(this)
        binding = ActivityLiveMapBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = getString(R.string.live_map_title)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        colors = MapTheme.colors()
        fmt = RideFormat(this, appConfig.useMph)
        colorMode = TrackColorMode.load(this)
        setupMap()
        applyTheme()
        setupRecording()

        binding.recenterButton.setOnClickListener {
            followPosition = true
            binding.recenterButton.isVisible = false
            GpsTracker.state.value.fix?.let {
                map.controller.animateTo(GeoPoint(it.latitude, it.longitude))
            }
        }
        binding.recenterButton.isVisible = false

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { GpsTracker.state.collect { render(it) } }
                launch { RideRecorder.state.collect { renderRide(it) } }
                // Rafraîchit la vitesse roue et détecte la perte de signal même sans nouvelle position.
                launch {
                    while (true) {
                        renderWheelAndSignal(GpsTracker.state.value)
                        renderRide(RideRecorder.state.value)
                        autoResumeFollow()
                        delay(1000)
                    }
                }
                launch { watchTiles() }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupMap() {
        map = binding.mapView
        map.apply {
            OsmConfig.attachTiles(this)
            // Zoom par les boutons HUD de la colonne de droite (et le pincement).
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setMultiTouchControls(true)
            minZoomLevel = 4.0
            maxZoomLevel = 20.0
            overlays.add(ScaleBarOverlay(this).apply {
                val d = resources.displayMetrics.density
                setAlignBottom(true)
                setScaleBarOffset((96 * d).toInt(), (34 * d).toInt())
                barPaint.color = com.xtremwheel.euc.theme.ThemeSkin.lighten(colors.accent)
                barPaint.strokeWidth = 2 * d
                textPaint.color = android.graphics.Color.WHITE
                textPaint.textSize = 11 * d
                textPaint.setShadowLayer(3 * d, 0f, 0f, android.graphics.Color.BLACK)
            })

            // Tracé lumineux : halo large et transparent sous un trait net.
            trackGlow = Polyline(this).apply {
                outlinePaint.apply {
                    color = com.xtremwheel.euc.theme.ThemeSkin.withAlpha(colors.accent, 70)
                    isAntiAlias = true
                    strokeWidth = MathsUtil.dpToPx(context, 12).toFloat()
                    strokeCap = android.graphics.Paint.Cap.ROUND
                }
            }
            overlays.add(trackGlow)
            trackLine = Polyline(this).apply {
                outlinePaint.apply {
                    color = com.xtremwheel.euc.theme.ThemeSkin.lighten(colors.accent)
                    isAntiAlias = true
                    strokeWidth = MathsUtil.dpToPx(context, 4).toFloat()
                    strokeCap = android.graphics.Paint.Cap.ROUND
                    strokeJoin = android.graphics.Paint.Join.ROUND
                }
            }
            overlays.add(trackLine)
            rideTrack = RideTrackOverlay(this, colors.accent, colorMode)

            positionMarker = Marker(this).apply {
                icon = MapTheme.positionArrow(context, colors)
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                isFlat = true
                setInfoWindow(null)
                setOnMarkerClickListener { _, _ -> true }
            }

            val lat = appConfig.lastLocationLaltitude
            val lon = appConfig.lastLocationLongitude
            if (lat != 0.0 || lon != 0.0) {
                controller.setZoom(DEFAULT_ZOOM)
                controller.setCenter(GeoPoint(lat, lon))
            } else {
                controller.setZoom(5.0)
                controller.setCenter(GeoPoint(46.6, 2.4))
            }

            // Un geste de l'utilisateur sur la carte passe en centrage manuel.
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_MOVE) {
                    lastTouchAt = android.os.SystemClock.elapsedRealtime()
                    if (followPosition) {
                        followPosition = false
                        binding.recenterButton.isVisible = true
                    }
                }
                false
            }
        }
    }

    /** Habillage HUD assorti au thème : panneaux biseautés lumineux, boutons, textes du compteur. */
    private fun applyTheme() {
        MapTheme.styleActionBar(this, colors)
        val d = resources.displayMetrics.density
        binding.infoPanel.background = MapHud.Panel(colors, d)
        binding.recordPanel.background = MapHud.Panel(colors, d)
        listOf(binding.labelGpsSpeed, binding.labelWheelSpeed, binding.labelDistance).forEach { MapHud.styleLabel(it) }
        MapHud.styleValue(binding.gpsSpeed, colors, accent = true)
        MapHud.styleValue(binding.wheelSpeed, colors)
        MapHud.styleValue(binding.gpsDistance, colors)
        MapHud.styleValue(binding.recordMain, colors)
        listOf(binding.divider1, binding.divider2).forEach {
            it.background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0, com.xtremwheel.euc.theme.ThemeSkin.withAlpha(colors.accent, 0x90), 0))
        }
        listOf(binding.ridesButton, binding.colorButton, binding.styleButton, binding.zoomInButton,
            binding.zoomOutButton, binding.waypointButton, binding.pauseButton).forEach { MapHud.styleButton(it, colors) }
        MapHud.styleButton(binding.recenterButton, colors, MapHud.Kind.ACTIVE)
        MapHud.styleButton(binding.recordButton, colors, MapHud.Kind.DANGER)
        MapHud.styleButton(binding.stopButton, colors, MapHud.Kind.DANGER)
        TrackColors.styleLegend(binding.trackLegend, colorMode, appConfig.useMph)
    }

    /** Pastille d'état devant le texte GPS (vert : position, ambre : recherche, rouge : problème). */
    private fun statusDot(color: Int) = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        val s = MathsUtil.dpToPx(this@LiveMapActivity, 8)
        setSize(s, s)
        setColor(color)
        setStroke(MathsUtil.dpToPx(this@LiveMapActivity, 2), com.xtremwheel.euc.theme.ThemeSkin.withAlpha(color, 0x55))
    }

    private fun chooseMapStyle() {
        val styles = MapStyle.entries
        MapHud.choose(this, colors, getString(R.string.map_style_title), styles.map { getString(it.label) },
            MapStyle.load(this).ordinal) { which ->
            MapStyle.save(this, styles[which])
            MapStyle.apply(map, styles[which], colors)
        }
    }

    // --- Parcours -------------------------------------------------------------------------

    private fun setupRecording() {
        binding.recordButton.setOnClickListener { requestStartRide() }
        binding.pauseButton.setOnClickListener {
            val paused = RideRecorder.state.value.status == RideRecorder.Status.PAUSED
            RideRecorderService.send(this,
                if (paused) RideRecorderService.ACTION_RESUME else RideRecorderService.ACTION_PAUSE)
        }
        binding.waypointButton.setOnClickListener {
            val w = RideRecorder.addWaypoint()
            android.widget.Toast.makeText(this,
                if (w != null) getString(R.string.ride_waypoint_added, w.label) else getString(R.string.ride_waypoint_no_fix),
                android.widget.Toast.LENGTH_SHORT).show()
            syncWaypoints()
        }
        binding.stopButton.setOnClickListener { confirmStop() }
        binding.ridesButton.setOnClickListener { startActivity(Intent(this, RideListActivity::class.java)) }
        binding.colorButton.setOnClickListener { chooseColorMode() }
        binding.styleButton.setOnClickListener { chooseMapStyle() }
        binding.zoomInButton.setOnClickListener { map.controller.zoomIn() }
        binding.zoomOutButton.setOnClickListener { map.controller.zoomOut() }
    }

    private fun requestStartRide() {
        if (!PermissionsUtil.checkLocationPermission(this)) {
            permissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION))
            return
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        startRide()
    }

    private fun startRide() {
        if (RideRecorder.state.value.isActive) return
        if (!PermissionsUtil.checkLocationPermission(this)) { showPermissionDenied(); return }
        rideTrack.clear()
        clearWaypointMarkers()
        RideRecorderService.send(this, RideRecorderService.ACTION_START)
        followPosition = true
        binding.recenterButton.isVisible = false
    }

    private fun confirmStop() {
        if (!RideRecorder.state.value.isActive) return
        // Gel du parcours pendant le choix : ce qui est enregistré = ce qui est affiché.
        RideRecorder.hold()
        val s = RideRecorder.state.value
        val first = RideRecorder.points(0).firstOrNull()
        val input = android.widget.EditText(this).apply {
            setText(RideRecorder.defaultName(first?.time ?: System.currentTimeMillis()))
            setSelectAllOnFocus(true)
            isSingleLine = true
        }
        val pad = MathsUtil.dpToPx(this, 20)
        val box = android.widget.FrameLayout(this).apply { setPadding(pad, pad / 2, pad, 0); addView(input) }
        AlertDialog.Builder(this)
            .setTitle(R.string.ride_stop_title)
            .setMessage(getString(R.string.ride_stop_message, fmt.distance(s.distanceM), fmt.duration(s.elapsedMs())))
            .setView(box)
            .setPositiveButton(R.string.ride_save) { _, _ -> stopRide(input.text.toString()) }
            .setNeutralButton(R.string.ride_discard) { _, _ -> confirmDiscard() }
            .setNegativeButton(R.string.ride_continue) { _, _ -> RideRecorder.unhold() }
            .setOnCancelListener { RideRecorder.unhold() }
            .show()
    }

    private fun confirmDiscard() {
        AlertDialog.Builder(this)
            .setMessage(R.string.ride_discard_confirm)
            .setPositiveButton(R.string.ride_discard) { _, _ ->
                RideRecorderService.send(this, RideRecorderService.ACTION_DISCARD)
                rideTrack.clear()
                clearWaypointMarkers()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> RideRecorder.unhold() }
            .setOnCancelListener { RideRecorder.unhold() }
            .show()
    }

    private fun stopRide(name: String) {
        val summary = RideRecorder.stop(name)
        // Le service voit qu'il n'y a plus de parcours et se termine (notification retirée).
        RideRecorderService.send(this, RideRecorderService.ACTION_DISCARD)
        if (summary == null) {
            android.widget.Toast.makeText(this, R.string.ride_too_short, android.widget.Toast.LENGTH_LONG).show()
            rideTrack.clear()
            clearWaypointMarkers()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.ride_saved, summary.name))
            .setMessage(getString(R.string.ride_saved_details, fmt.distance(summary.stats.distanceM),
                fmt.duration(summary.stats.durationMs), fmt.speed(summary.stats.avgMovingKmh)))
            .setPositiveButton(R.string.ride_view) { _, _ ->
                startActivity(RideReviewActivity.intent(this, summary.id))
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
        rideTrack.clear()
        clearWaypointMarkers()
    }

    /** Panneau d'enregistrement, tracé et repères du parcours en cours. */
    private fun renderRide(s: RideRecorder.State) {
        val active = s.isActive
        binding.recordPanel.isVisible = active
        binding.recordButton.isVisible = !active
        if (active) {
            val paused = s.status == RideRecorder.Status.PAUSED
            binding.recordStatus.text = getString(if (paused) R.string.ride_status_paused else R.string.ride_status_recording)
            val recColor = if (paused) 0xFFFFC107.toInt() else 0xFFFF5252.toInt()
            binding.recordStatus.setTextColor(recColor)
            binding.recordStatus.text = binding.recordStatus.text.toString().uppercase(Locale.getDefault())
            binding.recordStatus.setCompoundDrawablesRelativeWithIntrinsicBounds(statusDot(recColor), null, null, null)
            binding.recordMain.text = getString(R.string.ride_main_line, fmt.duration(s.elapsedMs()), fmt.distance(s.distanceM))
            binding.recordSub.text = getString(R.string.ride_sub_line, fmt.speed(s.avgKmh()), fmt.speed(s.maxKmh), s.waypointCount)
            binding.pauseButton.setImageResource(if (paused) R.drawable.ic_play_arrow_24 else R.drawable.ic_pause_24)
            binding.pauseButton.contentDescription = getString(if (paused) R.string.ride_resume else R.string.ride_pause)
            if (s.pointCount > rideTrack.pointCount) {
                rideTrack.addPoints(RideRecorder.points(rideTrack.pointCount))
                map.invalidate()
            }
            if (waypointMarkers.size != s.waypointCount) syncWaypoints()
        } else if (lastRideStatus != RideRecorder.Status.IDLE) {
            rideTrack.clear()
            clearWaypointMarkers()
            map.invalidate()
        }
        // Le tracé du parcours remplace la ligne du suivi GPS général pendant l'enregistrement.
        trackLine.isEnabled = !active
        trackGlow.isEnabled = !active
        // Recentrage au-dessus du panneau d'enregistrement.
        binding.recenterButton.translationY = if (active) -(binding.recordPanel.height + MathsUtil.dpToPx(this, 8)).toFloat() else 0f
        lastRideStatus = s.status
    }

    private fun syncWaypoints() {
        clearWaypointMarkers()
        RideRecorder.waypoints().forEach { w ->
            waypointMarkers.add(MapTheme.waypointMarker(map, colors, w.lat, w.lon, w.label).also { map.overlays.add(it) })
        }
        map.invalidate()
    }

    private fun clearWaypointMarkers() {
        waypointMarkers.forEach { map.overlays.remove(it) }
        waypointMarkers.clear()
    }

    /** Caméra libérée par un geste : le suivi de la position reprend après 20 s sans toucher. */
    private fun autoResumeFollow() {
        if (followPosition || lastTouchAt == 0L) return
        if (android.os.SystemClock.elapsedRealtime() - lastTouchAt < FOLLOW_RESUME_MS) return
        val fix = GpsTracker.freshFix ?: return
        followPosition = true
        binding.recenterButton.isVisible = false
        map.controller.animateTo(GeoPoint(fix.latitude, fix.longitude))
    }

    private fun chooseColorMode() {
        val modes = TrackColorMode.entries
        MapHud.choose(this, colors, getString(R.string.ride_color_title), modes.map { getString(it.label) },
            colorMode.ordinal) { which ->
            colorMode = modes[which]
            TrackColorMode.save(this, colorMode)
            rideTrack.mode = colorMode
            rideTrack.setPoints(RideRecorder.points(0))
            TrackColors.styleLegend(binding.trackLegend, colorMode, appConfig.useMph)
            map.invalidate()
        }
    }



    /**
     * Diagnostic des tuiles (Logcat, tag XwMap) : état du réseau et des tuiles affichées
     * pendant les 30 premières secondes, puis message visible si aucune tuile n'arrive.
     */
    private suspend fun watchTiles() {
        val tilesOverlay = map.overlayManager.tilesOverlay
        for (step in 1..6) {
            delay(5000)
            val online = OsmConfig.isOnline(this)
            val ts = tilesOverlay.tileStates
            val shown = ts.upToDate + ts.expired + ts.scaled
            Log.i(OsmConfig.TAG, "Carte en direct ${step * 5}s : tuiles total=${ts.total} " +
                "à jour=${ts.upToDate} expirées=${ts.expired} approx=${ts.scaled} " +
                "manquantes=${ts.notFound}, réseau=${OsmConfig.networkSummary(this)}, " +
                "taille=${map.width}x${map.height}, zoom=${map.zoomLevelDouble}")
            tileWarning = when {
                ts.total > 0 && shown > 0 -> null
                !online -> getString(R.string.live_map_tiles_offline)
                step >= 3 && ts.total > 0 -> getString(R.string.live_map_tiles_failed)
                else -> tileWarning
            }
            if (tileWarning != null && step >= 3) {
                Log.w(OsmConfig.TAG, "Aucune tuile affichée : $tileWarning")
            }
            if (ts.total > 0 && shown == ts.total) break
        }
    }

    override fun onStart() {
        super.onStart()
        if (PermissionsUtil.checkLocationPermission(this)) {
            startTracking()
        } else if (!permissionAsked) {
            permissionAsked = true
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    override fun onStop() {
        super.onStop()
        // Dernière position mémorisée : la carte rouvrira directement en vue rapprochée dessus.
        GpsTracker.state.value.fix?.let {
            appConfig.lastLocationLaltitude = it.latitude
            appConfig.lastLocationLongitude = it.longitude
        }
        // Si un enregistrement est en cours, il garde le GPS actif ; sinon le GPS s'arrête.
        GpsTracker.release(GpsTracker.OWNER_LIVE_MAP)
    }

    override fun onResume() {
        super.onResume()
        map.onResume()
    }

    override fun onPause() {
        super.onPause()
        map.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        map.onDetach()
    }

    private fun startTracking() {
        val status = GpsTracker.acquire(this, GpsTracker.OWNER_LIVE_MAP, preferGps = true)
        if (status == GpsTracker.Status.PROVIDER_DISABLED) {
            showGpsDisabled()
        }
    }

    private fun render(state: GpsTracker.State) {
        // Tracé : ajout incrémental des nouveaux points uniquement.
        if (state.trackSize < drawnPoints) {
            trackLine.setPoints(emptyList())
            trackGlow.setPoints(emptyList())
            drawnPoints = 0
        }
        if (state.trackSize > drawnPoints) {
            val newPoints = GpsTracker.trackPoints(drawnPoints)
            newPoints.forEach { trackLine.addPoint(it); trackGlow.addPoint(it) }
            drawnPoints += newPoints.size
        }

        val fix = state.fix
        if (fix != null && (fix.isFresh || firstFix)) {
            val point = GeoPoint(fix.latitude, fix.longitude)
            positionMarker.position = point
            if (fix.hasBearing && fix.speedKmh > 2.0) {
                positionMarker.rotation = -fix.bearing
            }
            if (!map.overlays.contains(positionMarker)) {
                map.overlays.add(positionMarker)
            }
            if (!centeredOnFix) {
                // Première position connue (même ancienne) : vue rapprochée sur elle tout de suite,
                // sans attendre le premier relevé frais du GPS.
                centeredOnFix = true
                map.controller.setZoom(DEFAULT_ZOOM)
                map.controller.setCenter(point)
            }
            if (fix.isFresh && firstFix) {
                firstFix = false
                if (map.zoomLevelDouble < DEFAULT_ZOOM - 0.5) map.controller.setZoom(DEFAULT_ZOOM)
                map.controller.setCenter(point)
            } else if (followPosition && fix.isFresh) {
                map.controller.animateTo(point)
            }
            binding.gpsSpeed.text = formatSpeed(if (fix.isFresh) fix.speedKmh else 0.0)
            binding.gpsAltitude.text = getString(R.string.live_map_altitude, fix.altitude.toInt())
        }
        binding.gpsDistance.text = formatDistance(state.distance)
        renderWheelAndSignal(state)
        map.invalidate()
    }

    private fun renderWheelAndSignal(state: GpsTracker.State) {
        val wd = WheelData.getInstance()
        binding.wheelSpeed.text = if (wd != null && wd.isConnected) formatSpeed(wd.speedDouble) else "--"

        val fix = state.fix
        val statusText = when (state.status) {
            GpsTracker.Status.NO_PERMISSION -> getString(R.string.live_map_status_no_permission)
            GpsTracker.Status.PROVIDER_DISABLED -> getString(R.string.live_map_status_disabled)
            GpsTracker.Status.STOPPED -> getString(R.string.live_map_status_stopped)
            GpsTracker.Status.SEARCHING -> getString(R.string.live_map_status_searching)
            GpsTracker.Status.FIX ->
                if (fix != null && fix.isFresh) getString(R.string.live_map_status_fix, fix.accuracy.toInt())
                else getString(R.string.live_map_status_lost)
        }
        val recording = if (GpsTracker.isActive(GpsTracker.OWNER_LOGGING)) " • " + getString(R.string.live_map_recording) else ""
        binding.gpsStatus.text = statusText + recording + (tileWarning?.let { "\n$it" } ?: "")
        val dot = when {
            state.status == GpsTracker.Status.FIX && fix != null && fix.isFresh && tileWarning == null -> 0xFF3DDC84.toInt()
            state.status == GpsTracker.Status.SEARCHING || state.status == GpsTracker.Status.FIX -> 0xFFFFC107.toInt()
            else -> MapHud.DANGER
        }
        if (dot != lastDot) {
            lastDot = dot
            binding.gpsStatus.setCompoundDrawablesRelativeWithIntrinsicBounds(statusDot(dot), null, null, null)
        }
        if (fix == null || !fix.isFresh) {
            binding.gpsSpeed.text = "--"
        }
        binding.infoPanel.isVisible = true
    }

    private fun formatSpeed(kmh: Double): String {
        return if (appConfig.useMph) {
            String.format(Locale.getDefault(), "%.1f %s", MathsUtil.kmToMiles(kmh), getString(R.string.mph))
        } else {
            String.format(Locale.getDefault(), "%.1f %s", kmh, getString(R.string.kmh))
        }
    }

    private fun formatDistance(meters: Double): String {
        return if (appConfig.useMph) {
            String.format(Locale.getDefault(), "%.2f %s", MathsUtil.kmToMiles(meters / 1000.0), getString(R.string.miles))
        } else {
            String.format(Locale.getDefault(), "%.2f %s", meters / 1000.0, getString(R.string.km))
        }
    }

    private fun showGpsDisabled() {
        if (gpsDialogShown || isFinishing) return
        gpsDialogShown = true
        AlertDialog.Builder(this)
            .setMessage(R.string.live_map_gps_disabled)
            .setPositiveButton(R.string.gotosettings) { _, _ ->
                startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private companion object {
        const val FOLLOW_RESUME_MS = 20_000L
        /** Vue rapprochée par défaut (rues et noms lisibles). */
        const val DEFAULT_ZOOM = 17.5
    }

    private fun showPermissionDenied() {
        binding.gpsStatus.text = getString(R.string.live_map_status_no_permission)
        if (isFinishing) return
        AlertDialog.Builder(this)
            .setTitle(R.string.permisson_error)
            .setMessage(R.string.live_map_permission_needed)
            .setPositiveButton(R.string.gotosettings) { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", packageName, null)
                })
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}
