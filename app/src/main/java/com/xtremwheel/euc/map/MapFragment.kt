package com.xtremwheel.euc.map

import android.graphics.Point
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import com.xtremwheel.euc.XtremwheelApp
import com.xtremwheel.euc.databinding.MapFragmentBinding
import com.xtremwheel.euc.utils.MathsUtil
import com.xtremwheel.euc.utils.SomeUtil.getColorEx
import com.xtremwheel.euc.utils.SomeUtil.getDrawableEx
import org.koin.android.ext.android.inject
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.ScaleBarOverlay
import org.osmdroid.views.overlay.compass.CompassOverlay
import timber.log.Timber

class MapFragment : Fragment() {
    private val appConfig: AppConfig by inject()
    lateinit var map: MapView
    private lateinit var binding: MapFragmentBinding
    private val viewModel: MapViewModel by activityViewModels()
    private val colors by lazy { MapTheme.colors() }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = MapFragmentBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        map = binding.mapView
        // Thème actif : panneau de relecture, curseur et bouton lecture (couleurs seulement).
        binding.replayPanel.background = MapTheme.panelBackground(requireContext(), colors)
        MapTheme.styleSeekBar(binding.replaySeek, colors)
        binding.replayPlay.imageTintList = android.content.res.ColorStateList.valueOf(colors.accent)
        map.apply {
            OsmConfig.attachTiles(this)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
            minZoomLevel = 8.0
            maxZoomLevel = 20.0
            setMultiTouchControls(true)
            val compassProvider = CompassOrientationProvider()
            overlays.add(RotationOverlay(map, compassProvider)) // enable rotation
            overlays.add(ScaleBarOverlay(map)) // scale bar in top-left corner
            val compass = object : CompassOverlay(context, compassProvider, map) {
                override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
                    val reuse = Point()
                    mapView.projection.rotateAndScalePoint(e.x.toInt(), e.y.toInt(), reuse)
                    if (reuse.x < mCompassFrameCenterX * 2 && reuse.y < mCompassFrameCenterY * 2) {
                        mapView.controller?.animateTo(null, null, 300, 0f)
                        compassProvider.onChanged(0f)
                        return true
                    }

                    return super.onSingleTapConfirmed(e, mapView)
                }
            }.apply {
                azimuthOffset = 180f
                enableCompass()
            }
            overlays.add(compass)
//            overlays.add(MyLocationNewOverlay(GpsMyLocationProvider(context), map).apply {
//                enableFollowLocation()
//                enableMyLocation()
//            })
//            overlays.add(MinimapOverlay(context, map.tileRequestCompleteHandler).apply {
//                zoomDifference = 3
//            })
            controller.apply {
                setZoom(10.0)
                setCenter(GeoPoint(appConfig.lastLocationLaltitude, appConfig.lastLocationLongitude))
            }
        }

        viewModel.selectedItem.observe(viewLifecycleOwner) { tripData ->
            if (tripData.geoLine.isEmpty()) {
                // show error
                AlertDialog.Builder(requireContext())
                    .setTitle("Impossible d'ouvrir la carte.")
                    .setMessage(tripData.errorMessage.ifEmpty { getString(R.string.error_this_file_without_gps, tripData.title) })
                    .setPositiveButton(android.R.string.ok) { _, _ -> }
                    .show()
            } else {
                drawMap(tripData)
            }
        }
    }

    private fun drawMap(tripData: TripData) {
        val polyLine = Polyline(map, true).apply {
            outlinePaint.apply {
                color = colors.accent
                isAntiAlias = true
                strokeWidth = 15f
            }
            title = tripData.title
            setOnClickListener { polyline, mapView, eventPos ->
                try {
                    val pointOnLine = polyline.getCloseTo(eventPos, MathsUtil.dpToPx(requireContext(), 24).toDouble(), mapView)
                    if (pointOnLine != null) {
                        val logGeoPoint = polyline.actualPoints.firstOrNull { p ->
                            p.distanceToAsDouble(pointOnLine) < 1.0
                        } as LogGeoPoint?
                        if (logGeoPoint != null) {
                            polyline.apply {
                                snippet = getPointTitle(logGeoPoint)
                                infoWindowLocation = logGeoPoint
                                showInfoWindow()
                            }
                        }
                    }
                } catch (ex: java.lang.Exception) {
                    Timber.wtf(ex)
                }
                true
            }
        }

        if (tripData.geoLine.isEmpty()) {
            return
        }

        map.apply {
            isVisible = true
            tripData.geoLine.forEach {
                polyLine.addPoint(it)
            }
            overlays.add(polyLine)
            val startPoint = tripData.geoLine.first()

            Marker(this).apply {
                title = "Départ"
                snippet = getPointTitle( startPoint)
                position = startPoint
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                icon = getDrawableEx(R.drawable.ic_start_marker)
                overlays.add(this)
            }

            val finishPoint = tripData.geoLine.last()
            Marker(this).apply {
                title = "Arrivée"
                snippet = getPointTitle(finishPoint)
                position = finishPoint
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                icon = getDrawableEx(R.drawable.ic_finish_marker)
                overlays.add(this)
            }
            try {
                if (tripData.geoLine.size > 100) {
                    val maxSpeedPoint = tripData.geoLine.maxByOrNull { it.speed }
                    if (maxSpeedPoint != null && maxSpeedPoint.speed > 20) {
                        Marker(this).apply {
                            title = "Vitesse max"
                            snippet = getPointTitle(maxSpeedPoint)
                            position = maxSpeedPoint
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                            icon = getDrawableEx(R.drawable.ic_maxspeed_marker)
                            overlays.add(this)
                        }
                    }
                }
            } catch (ex: Exception) {
                Timber.wtf(ex.localizedMessage)
            }
            if (tripData.geoLine.size < 2) {
                controller.setZoom(17.0)
                controller.setCenter(startPoint)
                Toast.makeText(context, R.string.map_trip_too_short, Toast.LENGTH_SHORT).show()
            } else {
                // Après la mise en page, sinon la carte n'a pas encore de taille.
                post { zoomToBoundingBox(polyLine.bounds, false, MathsUtil.dpToPx(context, 32)) }
                setupReplay(tripData.geoLine)
            }
        }
    }

    private fun getPointTitle(geoPoint: LogGeoPoint): String {
        return "🚀 ${getString(R.string.speed)}: <b>${"%.2f".format(geoPoint.speed)}</b> ${getString(R.string.kmh)}<br/>" +
                "🔋 ${getString(R.string.battery)}: <b>${geoPoint.battery}</b> %<br/>" +
                "⚡ ${getString(R.string.voltage)}: <b>${"%.2f".format(geoPoint.voltage)}</b> ${getString(R.string.volt)}<br/>" +
                "📏 ${getString(R.string.distance)}: <b>${"%.2f".format(geoPoint.distance / 1000.0)}</b> ${getString(R.string.km)}<br/>" +
                "🌡 ${getString(R.string.temperature_title)}: <b>${geoPoint.temperature}</b> °C<br/><br/>" +
                "⌚ <b>${geoPoint.timeDate?.let { DateFormat.getTimeFormat(context).format(it) }}</b>"
    }

    // region Relecture du trajet
    private val replayHandler = Handler(Looper.getMainLooper())
    private var replayMarker: Marker? = null
    private var replayPoints: List<LogGeoPoint> = emptyList()
    private var replayIndex = 0
    private var replayPlaying = false

    private val replayTick = object : Runnable {
        override fun run() {
            if (!replayPlaying || replayPoints.isEmpty()) return
            // Lecture complète en ~60 s quelle que soit la longueur du trajet.
            val step = (replayPoints.size / 600).coerceAtLeast(1)
            val next = replayIndex + step
            if (next >= replayPoints.size) {
                showReplayPoint(replayPoints.size - 1, follow = true)
                setReplayPlaying(false)
                return
            }
            showReplayPoint(next, follow = true)
            replayHandler.postDelayed(this, 100)
        }
    }

    private fun setupReplay(points: List<LogGeoPoint>) {
        replayPoints = points
        replayIndex = 0
        replayMarker = Marker(map).apply {
            icon = MapTheme.positionArrow(requireContext(), colors)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            isFlat = true
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ -> true }
        }
        binding.replayPanel.isVisible = true
        binding.replaySeek.max = points.size - 1
        binding.replaySeek.progress = 0
        binding.replayInfo.text = getString(R.string.replay_play)
        binding.replaySeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) showReplayPoint(progress, follow = false)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = setReplayPlaying(false)
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        binding.replayPlay.setOnClickListener {
            if (!replayPlaying && replayIndex >= replayPoints.size - 1) {
                replayIndex = 0
            }
            setReplayPlaying(!replayPlaying)
        }
    }

    private fun setReplayPlaying(play: Boolean) {
        if (!::binding.isInitialized) return
        replayPlaying = play
        binding.replayPlay.setImageResource(if (play) R.drawable.ic_pause_24 else R.drawable.ic_play_arrow_24)
        replayHandler.removeCallbacks(replayTick)
        if (play) {
            showReplayPoint(replayIndex, follow = true)
            replayHandler.postDelayed(replayTick, 100)
        }
    }

    private fun showReplayPoint(index: Int, follow: Boolean) {
        val marker = replayMarker ?: return
        if (replayPoints.isEmpty()) return
        replayIndex = index.coerceIn(0, replayPoints.size - 1)
        val point = replayPoints[replayIndex]
        marker.position = point
        if (replayIndex > 0) {
            val prev = replayPoints[replayIndex - 1]
            if (prev.distanceToAsDouble(point) > 0.5) {
                marker.rotation = -prev.bearingTo(point).toFloat()
            }
        }
        if (!map.overlays.contains(marker)) map.overlays.add(marker)
        if (follow && !map.boundingBox.contains(point)) map.controller.animateTo(point)
        binding.replaySeek.progress = replayIndex
        val time = point.timeDate?.let { DateFormat.getTimeFormat(context).format(it) } ?: point.timeString
        val distKm = "%.2f".format(point.distance / 1000.0)
        binding.replayInfo.text = "⌚ $time   🚀 ${"%.1f".format(point.speed)} ${getString(R.string.kmh)}   " +
                "🔋 ${point.battery} %   📏 $distKm ${getString(R.string.km)}"
        map.invalidate()
    }
    // endregion

    override fun onResume() {
        super.onResume()
        map.onResume()
    }

    override fun onPause() {
        super.onPause()
        setReplayPlaying(false)
        map.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        replayHandler.removeCallbacks(replayTick)
        map.onDetach()
    }
}
