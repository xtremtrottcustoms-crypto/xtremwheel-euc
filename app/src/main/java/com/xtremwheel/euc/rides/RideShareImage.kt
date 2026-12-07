package com.xtremwheel.euc.rides

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import com.xtremwheel.euc.R
import com.xtremwheel.euc.map.MapTheme
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Image à partager (réseaux, messagerie) : la carte telle qu'affichée (tracé coloré, départ,
 * arrivée, repères) et une carte de statistiques aux couleurs du thème actif.
 */
object RideShareImage {
    private const val W = 1080

    /**
     * Zone à garder de la capture : le tracé ([points], en pixels écran) avec une marge, élargie
     * au format voulu sans sortir de la capture. Sans tracé visible : toute la capture.
     */
    internal fun cropFor(points: List<Pair<Float, Float>>, snapW: Int, snapH: Int): Rect {
        val inside = points.filter { (x, y) -> x in 0f..snapW.toFloat() && y in 0f..snapH.toFloat() }
        if (inside.size < 2) return Rect(0, 0, snapW, snapH)
        var l = inside.minOf { it.first }; var r = inside.maxOf { it.first }
        var t = inside.minOf { it.second }; var b = inside.maxOf { it.second }
        val margin = maxOf(r - l, b - t) * 0.12f + 24f
        l -= margin; r += margin; t -= margin; b += margin
        // Format visé entre paysage (1,6) et un peu vertical (0,8) : W / mapH.
        val aspect = ((r - l) / (b - t)).coerceIn(0.8f, 1.6f)
        if ((r - l) / (b - t) < aspect) { val w = (b - t) * aspect; val cx = (l + r) / 2; l = cx - w / 2; r = cx + w / 2 }
        else { val h = (r - l) / aspect; val cy = (t + b) / 2; t = cy - h / 2; b = cy + h / 2 }
        // Décale dans la capture, puis rogne si la zone reste plus grande.
        if (l < 0) { r -= l; l = 0f }
        if (r > snapW) { l -= r - snapW; r = snapW.toFloat() }
        if (t < 0) { b -= t; t = 0f }
        if (b > snapH) { t -= b - snapH; b = snapH.toFloat() }
        return Rect(l.coerceAtLeast(0f).toInt(), t.coerceAtLeast(0f).toInt(),
            r.coerceAtMost(snapW.toFloat()).toInt(), b.coerceAtMost(snapH.toFloat()).toInt())
    }

    fun render(context: Context, map: MapView, s: RideSummary, colors: MapTheme.Colors, fmt: RideFormat,
               track: List<RidePoint> = emptyList()): Bitmap {
        // Capture de la carte sans les boutons de zoom.
        map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        val snap = Bitmap.createBitmap(map.width.coerceAtLeast(1), map.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            map.draw(Canvas(snap))
        } finally {
            map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.SHOW_AND_FADEOUT)
        }

        val t = s.stats
        val extras = buildList {
            if (t.hasAltitude) add(context.getString(R.string.ride_stat_elevation) to
                "+${fmt.altitude(t.elevationGainM)} / −${fmt.altitude(t.elevationLossM)}")
            if (t.maxPwm >= 0) add(context.getString(R.string.ride_stat_pwm_max) to String.format(Locale.getDefault(), "%.0f %%", t.maxPwm))
            if (t.batteryStart >= 0) add(context.getString(R.string.ride_stat_battery) to "${t.batteryStart} → ${t.batteryEnd} %")
        }.take(3)
        // Carte recadrée sur le tracé (départ et arrivée compris), sans déformation.
        val proj = map.projection
        val px = track.map { p ->
            val pt = proj.toPixels(org.osmdroid.util.GeoPoint(p.lat, p.lon), null)
            pt.x.toFloat() to pt.y.toFloat()
        }
        val crop = cropFor(px, snap.width, snap.height)
        val mapH = (W * crop.height() / crop.width().toFloat().coerceAtLeast(1f)).toInt().coerceIn((W * 0.6f).toInt(), (W * 1.3f).toInt())
        val cardH = 470 + if (extras.isNotEmpty()) 150 else 0
        val out = Bitmap.createBitmap(W, mapH + cardH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val bg = ColorUtils.compositeColors(ColorUtils.setAlphaComponent(colors.accent, 0x14), 0xFF0E1118.toInt())
        c.drawColor(bg)
        c.drawBitmap(snap, crop, Rect(0, 0, W, mapH), Paint(Paint.FILTER_BITMAP_FLAG))
        snap.recycle()
        // Fondu de la carte vers la carte de statistiques.
        c.drawRect(0f, mapH - 140f, W.toFloat(), mapH.toFloat(), Paint().apply {
            shader = LinearGradient(0f, mapH - 140f, 0f, mapH.toFloat(), Color.TRANSPARENT, bg, Shader.TileMode.CLAMP)
        })
        c.drawRect(0f, mapH.toFloat(), W.toFloat(), mapH + 6f, Paint().apply { color = colors.accent })

        val pad = 56f
        val white = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD }
        val dim = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB0FFFFFF.toInt() }
        var y = mapH + 90f
        white.textSize = 54f
        c.drawText(TextUtils.ellipsize(s.name, white, W - 2 * pad, TextUtils.TruncateAt.END).toString(), pad, y, white)
        y += 56f
        dim.textSize = 32f
        val date = SimpleDateFormat("EEEE d MMMM yyyy, HH:mm", Locale.FRANCE).format(Date(t.startTime))
            .replaceFirstChar { it.uppercase() } + if (s.wheel.isNotEmpty()) " · ${s.wheel}" else ""
        c.drawText(TextUtils.ellipsize(date, dim, W - 2 * pad, TextUtils.TruncateAt.END).toString(), pad, y, dim)

        y += 90f
        val main = listOf(
            context.getString(R.string.ride_stat_distance) to fmt.distance(t.distanceM),
            context.getString(R.string.ride_stat_duration) to fmt.duration(t.durationMs),
            context.getString(R.string.ride_stat_avg) to fmt.speed(t.avgMovingKmh),
            context.getString(if (t.hasTelemetry) R.string.ride_stat_wheel_max else R.string.ride_stat_max) to fmt.speed(t.topKmh),
        )
        drawCells(c, main, y, pad, 46f, colors.accent, white, dim)
        if (extras.isNotEmpty()) drawCells(c, extras, y + 150f, pad, 42f, Color.WHITE, white, dim)

        // Signature.
        val brand = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = colors.accent; textSize = 30f; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.RIGHT
        }
        c.drawText("XTREMWHEEL EUC", W - pad, out.height - 36f, brand)
        c.drawRoundRect(RectF(pad, out.height - 52f, pad + 90f, out.height - 44f), 4f, 4f, Paint().apply { color = colors.accent })
        return out
    }

    private fun drawCells(
        c: Canvas, cells: List<Pair<String, String>>, top: Float, pad: Float, valueSize: Float,
        firstColor: Int, white: TextPaint, dim: TextPaint,
    ) {
        val cellW = (W - 2 * pad) / maxOf(cells.size, 3)
        cells.forEachIndexed { i, (label, value) ->
            val x = pad + i * cellW
            dim.textSize = 28f
            c.drawText(TextUtils.ellipsize(label, dim, cellW - 12, TextUtils.TruncateAt.END).toString(), x, top, dim)
            white.textSize = valueSize
            val color = white.color
            if (i == 0) white.color = firstColor
            c.drawText(TextUtils.ellipsize(value, white, cellW - 12, TextUtils.TruncateAt.END).toString(), x, top + valueSize + 14f, white)
            white.color = color
        }
    }

    /** Enregistre l'image dans le cache (dossier partagé via FileProvider). */
    fun save(context: Context, id: String, bmp: Bitmap): Uri {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "parcours_$id.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}
