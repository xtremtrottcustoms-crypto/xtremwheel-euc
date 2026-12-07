package com.xtremwheel.euc.rides

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import androidx.core.content.edit
import com.xtremwheel.euc.R
import com.xtremwheel.euc.utils.MathsUtil
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.advancedpolyline.ColorMapping
import org.osmdroid.views.overlay.advancedpolyline.PolychromaticPaintList
import java.util.Locale

/** Coloration du tracé sur les cartes (option mémorisée, commune à la carte en direct et à la revue). */
enum class TrackColorMode(val label: Int) {
    THEME(R.string.ride_color_theme),
    SPEED(R.string.ride_color_speed),
    PWM(R.string.ride_color_pwm);

    companion object {
        private const val PREFS = "xtremwheel_map"
        private const val KEY = "track_color"

        fun load(context: Context): TrackColorMode =
            entries.getOrNull(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, 0)) ?: THEME

        fun save(context: Context, mode: TrackColorMode) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putInt(KEY, mode.ordinal) }
    }
}

object TrackColors {
    /** Vitesse (km/h) affichée en rouge. */
    const val SPEED_RED_KMH = 45f
    /** PWM (%) : vert en dessous de PWM_GREEN, rouge à partir de PWM_RED. */
    const val PWM_GREEN = 20f
    const val PWM_RED = 85f
    private const val NO_DATA = 0xFF8A8F98.toInt()

    /** Vert → jaune → rouge selon une fraction 0..1. */
    fun heat(fraction: Float): Int =
        Color.HSVToColor(floatArrayOf(120f * (1f - fraction.coerceIn(0f, 1f)), 0.9f, 1f))

    fun colorFor(mode: TrackColorMode, p: RidePoint, accent: Int): Int = when (mode) {
        TrackColorMode.THEME -> accent
        TrackColorMode.SPEED -> heat(p.gpsKmh / SPEED_RED_KMH)
        TrackColorMode.PWM -> if (p.pwm.isNaN()) NO_DATA else heat((p.pwm - PWM_GREEN) / (PWM_RED - PWM_GREEN))
    }

    /** Légende sous forme de bandeau dégradé (masquée pour le mode thème). */
    fun styleLegend(view: TextView, mode: TrackColorMode, useMph: Boolean) {
        if (mode == TrackColorMode.THEME) { view.visibility = android.view.View.GONE; return }
        view.visibility = android.view.View.VISIBLE
        view.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(heat(0f), heat(0.5f), heat(1f))).apply { cornerRadius = 6 * view.resources.displayMetrics.density }
        view.text = if (mode == TrackColorMode.SPEED) {
            if (useMph) view.context.getString(R.string.ride_legend_speed_mph, MathsUtil.kmToMiles(SPEED_RED_KMH.toDouble()).toInt())
            else view.context.getString(R.string.ride_legend_speed, SPEED_RED_KMH.toInt())
        } else view.context.getString(R.string.ride_legend_pwm, PWM_GREEN.toInt(), PWM_RED.toInt())
    }
}

/** Couleurs par point : la couleur du tronçon i est celle de son point d'arrivée. */
private class PointColors : ColorMapping {
    val colors = ArrayList<Int>()
    override fun getColorForIndex(index: Int): Int =
        colors.getOrNull(index + 1) ?: colors.lastOrNull() ?: Color.WHITE
}

/**
 * Tracé d'un parcours sur une carte : une ligne par segment (pas de trait entre une pause et la
 * reprise), colorée point par point. Ajout incrémental pour la carte en direct.
 */
class RideTrackOverlay(private val map: MapView, private val accent: Int, var mode: TrackColorMode) {
    private val lines = ArrayList<Pair<Polyline, PointColors>>()
    private var segment = Int.MIN_VALUE
    private val width = MathsUtil.dpToPx(map.context, 5).toFloat()
    var pointCount = 0
        private set

    fun clear() {
        lines.forEach { map.overlays.remove(it.first) }
        lines.clear()
        segment = Int.MIN_VALUE
        pointCount = 0
    }

    fun setPoints(points: List<RidePoint>) {
        clear()
        addPoints(points)
    }

    fun addPoints(points: List<RidePoint>) {
        for (p in points) {
            if (p.segment != segment || lines.isEmpty()) newLine(p.segment)
            val (line, colors) = lines.last()
            colors.colors.add(TrackColors.colorFor(mode, p, accent))
            line.addPoint(GeoPoint(p.lat, p.lon))
            pointCount++
        }
    }

    private fun newLine(seg: Int) {
        segment = seg
        val colors = PointColors()
        val line = Polyline(map).apply {
            outlinePaint.apply {
                color = accent
                isAntiAlias = true
                strokeWidth = width
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            if (mode != TrackColorMode.THEME) {
                val paint = Paint(outlinePaint)
                outlinePaintLists.add(PolychromaticPaintList(paint, colors, false))
            }
            setOnClickListener { _, _, _ -> true }
        }
        // Sous les marqueurs (position, repères) : insertion juste après le fond de carte.
        map.overlays.add(minOf(1, map.overlays.size), line)
        lines.add(line to colors)
    }
}

/** Mise en forme des valeurs de parcours (km ou miles selon le réglage). */
class RideFormat(private val context: Context, private val useMph: Boolean) {
    fun distance(m: Double): String = if (useMph)
        String.format(Locale.getDefault(), "%.2f %s", MathsUtil.kmToMiles(m / 1000.0), context.getString(R.string.miles))
    else String.format(Locale.getDefault(), "%.2f %s", m / 1000.0, context.getString(R.string.km))

    fun speed(kmh: Double): String = if (useMph)
        String.format(Locale.getDefault(), "%.1f %s", MathsUtil.kmToMiles(kmh), context.getString(R.string.mph))
    else String.format(Locale.getDefault(), "%.1f %s", kmh, context.getString(R.string.kmh))

    fun duration(ms: Long): String = RideRecorderService.formatDuration(ms)

    fun altitude(m: Double): String = String.format(Locale.getDefault(), "%.0f m", m)
}
