package com.xtremwheel.euc.rides

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.databinding.ActivityRideReviewBinding
import com.xtremwheel.euc.map.MapTheme
import com.xtremwheel.euc.map.OsmConfig
import com.xtremwheel.euc.utils.MathsUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.android.inject
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.ScaleBarOverlay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Revue d'un parcours : tracé coloré, départ / arrivée, repères, statistiques, graphique
 * (vitesse / PWM / batterie / altitude selon la distance, relié à la carte) et image à partager.
 */
class RideReviewActivity : AppCompatActivity() {
    private val appConfig: AppConfig by inject()
    private lateinit var binding: ActivityRideReviewBinding
    private lateinit var colors: MapTheme.Colors
    private lateinit var fmt: RideFormat
    private lateinit var track: RideTrackOverlay
    private var summary: RideSummary? = null
    private var data = RideData(emptyList(), emptyList())
    private var colorMode = TrackColorMode.THEME
    private var detailsShown = false
    private var distances = DoubleArray(0)
    private var series = ChartSeries.SPEED
    private var chartShown = true
    private var cursorMarker: Marker? = null
    private var menu: Menu? = null

    /** Grandeurs affichables dans le graphique. */
    private enum class ChartSeries(val label: Int) { SPEED(R.string.ride_chart_speed), PWM(R.string.ride_chart_pwm),
        BATTERY(R.string.ride_chart_battery), ALTITUDE(R.string.ride_chart_altitude) }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(LocaleManager.setLocale(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        OsmConfig.init(this)
        binding = ActivityRideReviewBinding.inflate(layoutInflater)
        setContentView(binding.root)
        colors = MapTheme.colors()
        fmt = RideFormat(this, appConfig.useMph)
        colorMode = TrackColorMode.load(this)
        MapTheme.setupToolbar(this, binding.rideToolbar, colors)
        binding.statsPanel.background = MapTheme.panelBackground(this, colors)
        binding.statsToggle.setTextColor(colors.accent)
        binding.statsPanel.setOnClickListener {
            detailsShown = !detailsShown
            renderToggle()
        }
        binding.chartPanel.background = MapTheme.panelBackground(this, colors)
        binding.chartToggle.setTextColor(colors.accent)
        binding.chartToggle.setOnClickListener { chartShown = !chartShown; renderChartVisibility() }
        binding.chart.onSelect = { showCursor(it) }
        binding.mapView.apply {
            OsmConfig.attachTiles(this)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            setMultiTouchControls(true)
            minZoomLevel = 3.0
            maxZoomLevel = 20.0
            overlays.add(ScaleBarOverlay(this))
        }
        track = RideTrackOverlay(binding.mapView, colors.accent, colorMode)
        TrackColors.styleLegend(binding.trackLegend, colorMode, appConfig.useMph)
        load(intent.getStringExtra(EXTRA_ID) ?: run { finish(); return })
    }

    private fun load(id: String) {
        lifecycleScope.launch {
            val (s, d) = withContext(Dispatchers.IO) {
                RideStore.summary(this@RideReviewActivity, id) to RideStore.load(this@RideReviewActivity, id)
            }
            if (s == null || d.points.isEmpty()) {
                Toast.makeText(this@RideReviewActivity, R.string.ride_not_found, Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            summary = s
            data = d
            distances = RideMath.cumulativeDistance(d.points)
            title = s.name
            menu?.findItem(R.id.action_open_log)?.isVisible = s.logFile.isNotEmpty()
            renderStats(s)
            drawRide()
            setupChart()
        }
    }

    private fun drawRide() {
        val map = binding.mapView
        track.setPoints(data.points)
        val first = data.points.first()
        val last = data.points.last()
        map.overlays.add(MapTheme.endpointMarker(map, 0xFF2ECC71.toInt(), first.lat, first.lon, getString(R.string.ride_start_point)))
        map.overlays.add(MapTheme.endpointMarker(map, 0xFFE53935.toInt(), last.lat, last.lon, getString(R.string.ride_end_point)))
        data.waypoints.forEach { map.overlays.add(MapTheme.waypointMarker(map, colors, it.lat, it.lon, it.label)) }
        val box = BoundingBox.fromGeoPoints(data.points.map { GeoPoint(it.lat, it.lon) })
        val zoom = {
            if (box.latitudeSpan < 1e-6 && box.longitudeSpanWithDateLine < 1e-6) {
                map.controller.setZoom(17.0); map.controller.setCenter(box.centerWithDateLine)
            } else {
                map.zoomToBoundingBox(box.increaseByScale(1.25f), false, 48)
            }
        }
        if (map.width > 0 && map.height > 0) zoom() else map.addOnFirstLayoutListener { _, _, _, _, _ -> zoom() }
        map.invalidate()
    }

    // --- Graphique ----------------------------------------------------------------------------

    private fun available(): List<ChartSeries> {
        val t = summary?.stats ?: return emptyList()
        return buildList {
            add(ChartSeries.SPEED)
            if (t.maxPwm >= 0) add(ChartSeries.PWM)
            if (t.batteryStart >= 0) add(ChartSeries.BATTERY)
            if (t.hasAltitude) add(ChartSeries.ALTITUDE)
        }
    }

    private fun setupChart() {
        if (data.points.size < 2) return
        binding.chartPanel.isVisible = true
        val list = available()
        if (series !in list) series = ChartSeries.SPEED
        binding.chartChips.removeAllViews()
        val d = resources.displayMetrics.density
        list.forEach { s ->
            binding.chartChips.addView(TextView(this).apply {
                text = getString(s.label)
                textSize = 12f
                setPadding((10 * d).toInt(), (4 * d).toInt(), (10 * d).toInt(), (4 * d).toInt())
                tag = s
                setOnClickListener { series = s; renderChart() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginEnd = (6 * d).toInt() })
        }
        renderChart()
        renderChartVisibility()
    }

    private fun renderChartVisibility() {
        binding.chart.isVisible = chartShown
        binding.chartReadout.isVisible = chartShown
        binding.chartToggle.text = getString(if (chartShown) R.string.ride_chart_hide else R.string.ride_chart_show)
        if (!chartShown) cursorMarker?.let { it.setVisible(false); binding.mapView.invalidate() }
    }

    private fun renderChart() {
        val d = resources.displayMetrics.density
        for (i in 0 until binding.chartChips.childCount) {
            val chip = binding.chartChips.getChildAt(i) as TextView
            val selected = chip.tag == series
            chip.background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 14 * d
                if (selected) setColor(this@RideReviewActivity.colors.accent) else setStroke((1 * d).toInt().coerceAtLeast(1), this@RideReviewActivity.colors.panelStroke)
            }
            val darkText = androidx.core.graphics.ColorUtils.calculateLuminance(colors.accent) > 0.45
            chip.setTextColor(if (!selected) colors.textDim else if (darkText) 0xFF0A0C10.toInt() else android.graphics.Color.WHITE)
        }
        val pts = data.points
        val values = FloatArray(pts.size) { i -> valueOf(pts[i]) }
        val color = when (series) {
            ChartSeries.SPEED -> colors.accent
            ChartSeries.PWM -> 0xFFFF7043.toInt()
            ChartSeries.BATTERY -> 0xFF66BB6A.toInt()
            ChartSeries.ALTITUDE -> 0xFFB39DDB.toInt()
        }
        binding.chart.setData(distances, values, color, { formatValue(it, short = true) }, { fmt.distance(it) })
        val sel = binding.chart.selected
        if (sel >= 0) showCursor(sel) else binding.chartReadout.setText(R.string.ride_chart_hint)
    }

    private fun valueOf(p: RidePoint): Float = when (series) {
        // Vitesse roue si connue, sinon GPS (même règle que les statistiques).
        ChartSeries.SPEED -> {
            val kmh = if (p.hasTelemetry) p.wheelKmh else p.gpsKmh
            if (appConfig.useMph) MathsUtil.kmToMiles(kmh.toDouble()).toFloat() else kmh
        }
        ChartSeries.PWM -> p.pwm
        ChartSeries.BATTERY -> if (p.battery >= 0) p.battery.toFloat() else Float.NaN
        ChartSeries.ALTITUDE -> if (p.alt != 0.0) p.alt.toFloat() else Float.NaN
    }

    private fun formatValue(v: Float, short: Boolean = false): String = when (series) {
        ChartSeries.SPEED -> if (short) String.format(Locale.getDefault(), "%.0f", v)
            else String.format(Locale.getDefault(), "%.1f %s", v, getString(if (appConfig.useMph) R.string.mph else R.string.kmh))
        ChartSeries.PWM, ChartSeries.BATTERY -> String.format(Locale.getDefault(), "%.0f %%", v)
        ChartSeries.ALTITUDE -> String.format(Locale.getDefault(), "%.0f m", v)
    }

    /** Point sélectionné sur le graphique : repère sur la carte et valeur lue. */
    private fun showCursor(i: Int) {
        val p = data.points.getOrNull(i) ?: return
        val map = binding.mapView
        // Blanc : distinct du départ (vert), de l'arrivée (rouge) et du tracé, quel que soit le thème.
        val m = cursorMarker ?: MapTheme.endpointMarker(map, android.graphics.Color.WHITE, p.lat, p.lon, "").also {
            it.setInfoWindow(null)
            it.setOnMarkerClickListener { _, _ -> true }
            map.overlays.add(it)
            cursorMarker = it
        }
        m.position = GeoPoint(p.lat, p.lon)
        m.setVisible(true)
        if (!map.boundingBox.contains(m.position)) map.controller.animateTo(m.position)
        map.invalidate()
        val v = valueOf(p)
        val time = SimpleDateFormat("HH:mm:ss", Locale.FRANCE).format(Date(p.time))
        binding.chartReadout.text = listOf(fmt.distance(distances[i]), time,
            if (v.isNaN()) "—" else formatValue(v)).joinToString(" · ")
    }

    // --- Statistiques -------------------------------------------------------------------------

    private fun renderStats(s: RideSummary) {
        val t = s.stats
        val df = SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.FRANCE)
        binding.statsDate.text = df.format(Date(t.startTime)).replaceFirstChar { it.uppercase() } +
            " → " + SimpleDateFormat("HH:mm", Locale.FRANCE).format(Date(t.endTime)) +
            if (s.wheel.isNotEmpty()) " · ${s.wheel}" else ""
        binding.statsMain.removeAllViews()
        listOf(
            R.string.ride_stat_distance to fmt.distance(t.distanceM),
            R.string.ride_stat_duration to fmt.duration(t.durationMs),
            R.string.ride_stat_avg to fmt.speed(t.avgMovingKmh),
            // Vitesse max de la roue si elle est connue (plus fiable que le GPS).
            (if (t.hasTelemetry) R.string.ride_stat_wheel_max else R.string.ride_stat_max) to fmt.speed(t.topKmh),
        ).forEachIndexed { i, (label, value) -> binding.statsMain.addView(cell(label, value, i == 0)) }

        val details = mutableListOf(R.string.ride_stat_moving to fmt.duration(t.movingMs))
        if (t.hasAltitude) {
            details += R.string.ride_stat_elevation to "+${fmt.altitude(t.elevationGainM)} / −${fmt.altitude(t.elevationLossM)}"
            details += R.string.ride_stat_altitude to "${fmt.altitude(t.minAlt)} → ${fmt.altitude(t.maxAlt)}"
        }
        if (t.hasTelemetry) details += R.string.ride_stat_max to fmt.speed(t.maxKmh)
        if (t.maxPwm >= 0) details += R.string.ride_stat_pwm_max to String.format(Locale.getDefault(), "%.0f %%", t.maxPwm)
        if (t.batteryStart >= 0) details += R.string.ride_stat_battery to "${t.batteryStart} % → ${t.batteryEnd} %"
        details += R.string.ride_stat_waypoints to s.waypointCount.toString()
        details += R.string.ride_stat_points to t.pointCount.toString()
        binding.statsDetails.removeAllViews()
        details.chunked(3).forEach { row ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, (6 * resources.displayMetrics.density).toInt(), 0, 0)
            }
            row.forEach { (label, value) -> line.addView(cell(label, value, false, small = true)) }
            repeat(3 - row.size) { line.addView(android.view.View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            binding.statsDetails.addView(line)
        }
        renderToggle()
    }

    private fun renderToggle() {
        binding.statsDetails.isVisible = detailsShown
        binding.statsToggle.text = getString(if (detailsShown) R.string.ride_less else R.string.ride_more)
    }

    private fun cell(label: Int, value: String, accent: Boolean, small: Boolean = false): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(context).apply {
                text = getString(label); textSize = 11f; setTextColor(colors.textDim)
            })
            addView(TextView(context).apply {
                text = value
                textSize = if (small) 14f else 17f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(if (accent) colors.accent else android.graphics.Color.WHITE)
            })
        }

    // --- Actions ------------------------------------------------------------------------------

    private fun chooseColorMode() {
        val modes = TrackColorMode.entries
        AlertDialog.Builder(this)
            .setTitle(R.string.ride_color_title)
            .setSingleChoiceItems(modes.map { getString(it.label) }.toTypedArray(), colorMode.ordinal) { d, which ->
                colorMode = modes[which]
                TrackColorMode.save(this, colorMode)
                track.mode = colorMode
                track.setPoints(data.points)
                TrackColors.styleLegend(binding.trackLegend, colorMode, appConfig.useMph)
                binding.mapView.invalidate()
                d.dismiss()
            }
            .show()
    }

    /** Image carte + statistiques : aperçu, puis partage. */
    private fun shareImage(s: RideSummary) {
        val bmp = try {
            RideShareImage.render(this, binding.mapView, s, colors, fmt, data.points)
        } catch (e: Exception) {
            Toast.makeText(this, R.string.ride_share_failed, Toast.LENGTH_LONG).show()
            return
        }
        val preview = ImageView(this).apply {
            setImageBitmap(bmp)
            adjustViewBounds = true
            val pad = MathsUtil.dpToPx(this@RideReviewActivity, 12)
            setPadding(pad, pad, pad, 0)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.ride_share_preview)
            .setView(preview)
            .setPositiveButton(R.string.ride_share) { _, _ ->
                lifecycleScope.launch {
                    val uri = withContext(Dispatchers.IO) {
                        try { RideShareImage.save(this@RideReviewActivity, s.id, bmp) } catch (e: Exception) { null }
                    }
                    if (uri == null) {
                        Toast.makeText(this@RideReviewActivity, R.string.ride_share_failed, Toast.LENGTH_LONG).show()
                        return@launch
                    }
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "image/png"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_TEXT, s.name)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    startActivity(Intent.createChooser(share, getString(R.string.ride_share)))
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.ride_review, menu)
        this.menu = menu
        for (i in 0 until menu.size()) menu.getItem(i).let { it.icon = MapTheme.tint(it.icon, android.graphics.Color.WHITE) }
        menu.findItem(R.id.action_open_log)?.isVisible = summary?.logFile?.isNotEmpty() == true
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        if (item.itemId == android.R.id.home) { finish(); return true }
        val s = summary ?: return super.onOptionsItemSelected(item)
        when (item.itemId) {
            R.id.action_track_color -> chooseColorMode()
            R.id.action_share_image -> shareImage(s)
            R.id.action_export -> RideActions.export(this, s.id)
            R.id.action_open_log -> RideActions.openLog(this, s.logFile)
            R.id.action_rename -> RideActions.rename(this, s) { name ->
                summary = s.copy(name = name); title = name
            }
            R.id.action_delete -> RideActions.delete(this, s) { finish() }
            else -> return super.onOptionsItemSelected(item)
        }
        return true
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.mapView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        binding.mapView.onDetach()
    }

    companion object {
        private const val EXTRA_ID = "ride_id"
        fun intent(context: Context, id: String): Intent =
            Intent(context, RideReviewActivity::class.java).putExtra(EXTRA_ID, id)
    }
}
