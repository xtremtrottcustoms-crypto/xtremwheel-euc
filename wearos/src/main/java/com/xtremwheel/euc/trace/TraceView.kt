package com.xtremwheel.euc.trace

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.os.Build
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.core.content.res.ResourcesCompat
import com.xtremwheel.euc.R
import com.xtremwheel.euc.WearData
import com.xtremwheel.euc.shared.theme.ThemeSpec
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Écran « Trace » de la montre : tracé GPS du trajet au style HUD, sans fond de carte.
 *
 * - Vue orientée dans le sens de la marche (le haut de l'écran = devant), repère N sur le bord.
 * - Marqueur X (logo) un peu sous le centre pour voir plus loin devant.
 * - Anneaux de distance, échelle et pastille d'état GPS en haut ; vitesse GPS et distance en bas.
 * - Toucher : change le zoom (3 niveaux). Appui long : efface le tracé.
 *   Sans autorisation de localisation, le toucher la demande ([onRequestPermission]).
 */
@SuppressLint("ClickableViewAccessibility", "ViewConstructor")
class TraceView(context: Context, private val wd: WearData) : View(context) {

    var theme: ThemeSpec? = null
        set(value) { field = value; invalidate() }

    /** Demande d'autorisation de localisation (gérée par l'activité). */
    var onRequestPermission: (() -> Unit)? = null
    /** Retour léger (vibration + message) après un geste. */
    var onFeedback: ((String) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val font: Typeface =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) resources.getFont(R.font.prime)
        else ResourcesCompat.getFont(context, R.font.prime)!!
    private val logo: Bitmap? = try {
        BitmapFactory.decodeResource(resources, R.drawable.x_logo)?.let { b ->
            if (b.width <= 160) b else Bitmap.createScaledBitmap(b, 160, 160 * b.height / b.width, true).also { b.recycle() }
        }
    } catch (_: Throwable) { null }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = font
    }
    private val path = Path()
    private val clip = Path()
    private val tmp = DoubleArray(2)
    private val dash = DashPathEffect(floatArrayOf(4f * density, 5f * density), 0f)

    private var zoomIndex = 1
    private val mapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val mapRect = RectF()

    private val listener: () -> Unit = { postInvalidate() }

    init {
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        keepScreenOn = true
        setOnTouchListener { _, e -> gestures.onTouchEvent(e); true }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        TraceTracker.addListener(listener)
        TraceMap.addListener(listener)
    }

    override fun onDetachedFromWindow() {
        TraceTracker.removeListener(listener)
        TraceMap.removeListener(listener)
        super.onDetachedFromWindow()
    }

    private fun accent() = theme?.accent ?: context.getColor(R.color.accent)
    private fun accent2() = theme?.let { if (it.dualColor) it.accent2 else lighten(it.accent) } ?: lighten(accent())
    private fun withAlpha(c: Int, a: Int) = (c and 0x00FFFFFF) or (a.coerceIn(0, 255) shl 24)
    private fun lighten(c: Int) = Color.rgb(Color.red(c) + (255 - Color.red(c)) / 3,
        Color.green(c) + (255 - Color.green(c)) / 3, Color.blue(c) + (255 - Color.blue(c)) / 3)

    private val mph get() = wd.mainUnit.contains("mph", ignoreCase = true)

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val r = min(w, h) / 2f
        val cx = w / 2f
        val cy = h / 2f
        val radius = r * 0.97f
        val accent = accent()
        val light = accent2()
        val hasPermission = TraceTracker.hasPermission(context)
        val fix = TraceTracker.fix
        val fresh = fix?.isFresh == true

        // --- Fond : disque sombre translucide (le fond du thème reste visible au bord) ---------
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(cx, cy, radius,
            intArrayOf(0xE6050709.toInt(), 0xCC07090C.toInt(), 0x8C000000.toInt()),
            floatArrayOf(0f, 0.7f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.shader = null

        // Marqueur un peu sous le centre : on voit plus loin devant.
        val mx = cx
        val my = cy + r * 0.16f
        val rangeM = ZOOMS[zoomIndex]
        val scale = (r * 0.78f) / rangeM
        val heading = Math.toRadians(TraceTracker.heading.toDouble())
        val ch = cos(heading)
        val sh = sin(heading)

        canvas.save()
        clip.reset(); clip.addCircle(cx, cy, radius, Path.Direction.CW)
        canvas.clipPath(clip)

        // --- Fond de carte (image du téléphone), orienté et décalé comme le tracé -----------------
        if (fix != null) {
            // Image 1,5 fois moins fine que l'écran : couvre plus large pour la même taille d'envoi.
            val imgMpp = 1.5 / scale
            TraceMap.maybeRequest(context, fix.lat, fix.lon, imgMpp, MAP_SIZE, (r * 1.2f / 1.5f))
            TraceMap.image?.let { img ->
                TraceTracker.toMeters(fix.lat, fix.lon, img.lat, img.lon, tmp)
                val k = (img.mpp * scale).toFloat() // pixels écran par pixel d'image
                val half = img.size / 2f * k
                val ex = (tmp[0] * scale).toFloat()
                val ny = (-tmp[1] * scale).toFloat()
                canvas.save()
                canvas.translate(mx, my)
                canvas.rotate(-TraceTracker.heading)
                mapPaint.alpha = if (fresh) 0xFF else 0xB0
                mapRect.set(ex - half, ny - half, ex + half, ny + half)
                canvas.drawBitmap(img.bitmap, null, mapRect, mapPaint)
                canvas.restore()
                // Voile sombre : le tracé et les textes restent lisibles sur la carte.
                paint.style = Paint.Style.FILL
                paint.shader = RadialGradient(mx, my, r * 1.3f, 0x1F000000, 0x80000000.toInt(), Shader.TileMode.CLAMP)
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.shader = null
            }
        }

        // --- Grille HUD : anneaux de distance autour du marqueur + réticule -----------------------
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.2f * density
        paint.color = withAlpha(accent, 0x55)
        paint.pathEffect = dash
        canvas.drawCircle(mx, my, rangeM / 2f * scale, paint)
        canvas.drawCircle(mx, my, rangeM * scale, paint)
        paint.pathEffect = null
        paint.color = withAlpha(accent, 0x26)
        canvas.drawLine(mx, my - r * 2, mx, my + r * 2, paint)
        canvas.drawLine(mx - r * 2, my, mx + r * 2, my, paint)
        // Légende de l'anneau intérieur.
        textPaint.textSize = r * 0.085f
        textPaint.color = withAlpha(light, 0xB0)
        textPaint.clearShadowLayer()
        // Sur l'anneau intérieur, en bas à droite (loin des messages et de l'échelle du haut).
        val ringR = rangeM / 2f * scale
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(formatRange(rangeM / 2f), mx + ringR * 0.74f + r * 0.03f, my + ringR * 0.74f + r * 0.06f, textPaint)
        textPaint.textAlign = Paint.Align.CENTER

        // --- Tracé ------------------------------------------------------------------------------
        if (fix != null) {
            val pts = TraceTracker.points()
            path.reset()
            var started = false
            for (p in pts) {
                TraceTracker.toMeters(fix.lat, fix.lon, p.lat, p.lon, tmp)
                val sx = (tmp[0] * ch - tmp[1] * sh).toFloat()
                val up = (tmp[0] * sh + tmp[1] * ch).toFloat()
                val x = mx + sx * scale
                val y = my - up * scale
                if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
            }
            if (started) {
                path.lineTo(mx, my)
                trackPaint.color = withAlpha(accent, 0x30)
                trackPaint.strokeWidth = r * 0.09f
                canvas.drawPath(path, trackPaint)
                trackPaint.color = withAlpha(accent, 0x80)
                trackPaint.strokeWidth = r * 0.045f
                canvas.drawPath(path, trackPaint)
                trackPaint.color = light
                trackPaint.strokeWidth = r * 0.018f
                canvas.drawPath(path, trackPaint)
                // Point de départ : petit anneau.
                pts.firstOrNull()?.let { p ->
                    TraceTracker.toMeters(fix.lat, fix.lon, p.lat, p.lon, tmp)
                    val x = mx + (tmp[0] * ch - tmp[1] * sh).toFloat() * scale
                    val y = my - (tmp[0] * sh + tmp[1] * ch).toFloat() * scale
                    paint.style = Paint.Style.FILL
                    paint.color = 0xFF0A0C10.toInt()
                    canvas.drawCircle(x, y, r * 0.035f, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2f * density
                    paint.color = light
                    canvas.drawCircle(x, y, r * 0.035f, paint)
                }
            }
        }

        // --- Bandeau bas assombri (lisibilité de la vitesse) -------------------------------------
        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(0f, cy + r * 0.38f, 0f, cy + r,
            0x00000000, 0xE6000000.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, cy + r * 0.38f, w, h, paint)
        paint.shader = null
        canvas.restore()

        // --- Repère Nord sur le bord (tourne avec le cap) ---------------------------------------
        val nx = cx + (-sh).toFloat() * radius * 0.84f
        val ny = cy - ch.toFloat() * radius * 0.84f
        paint.style = Paint.Style.FILL
        paint.color = 0xCC0A0C10.toInt()
        canvas.drawCircle(nx, ny, r * 0.075f, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * density
        paint.color = withAlpha(accent, 0xCC)
        canvas.drawCircle(nx, ny, r * 0.075f, paint)
        textPaint.textSize = r * 0.09f
        textPaint.color = Color.WHITE
        canvas.drawText("N", nx, ny + textPaint.textSize * 0.36f, textPaint)

        // --- Cerclage ---------------------------------------------------------------------------
        paint.strokeWidth = 2f * density
        paint.color = withAlpha(accent, 0x99)
        canvas.drawCircle(cx, cy, radius - density, paint)
        paint.strokeWidth = 1f * density
        paint.color = 0x40FFFFFF
        canvas.drawCircle(cx, cy, radius - 4 * density, paint)
        // Graduations tous les 30° (le repère N les complète).
        paint.strokeWidth = 1.5f * density
        paint.color = withAlpha(accent, 0x70)
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            val x1 = cx + sin(a).toFloat() * (radius - 6 * density)
            val y1 = cy - cos(a).toFloat() * (radius - 6 * density)
            val x2 = cx + sin(a).toFloat() * (radius - (if (i % 3 == 0) 14 else 10) * density)
            val y2 = cy - cos(a).toFloat() * (radius - (if (i % 3 == 0) 14 else 10) * density)
            canvas.drawLine(x1, y1, x2, y2, paint)
        }

        drawMarker(canvas, mx, my, r * 0.15f, accent, light, fresh)

        // --- Haut : échelle + pastille GPS -----------------------------------------------------
        val dotColor = when {
            !hasPermission -> 0xFFFF3B3B.toInt()
            fresh -> 0xFF35E06F.toInt()
            fix != null -> 0xFFFFB020.toInt()
            else -> 0xFFFF3B3B.toInt()
        }
        textPaint.textSize = r * 0.1f
        textPaint.color = light
        textPaint.setShadowLayer(3f * density, 0f, 0f, 0xCC000000.toInt())
        val topLabel = "GPS · " + formatRange(rangeM)
        val topY = cy - r * 0.6f
        canvas.drawText(topLabel, cx + r * 0.05f, topY, textPaint)
        val labelW = textPaint.measureText(topLabel)
        paint.style = Paint.Style.FILL
        paint.color = withAlpha(dotColor, 0x55)
        val dotX = cx + r * 0.05f - labelW / 2f - r * 0.08f
        val dotY = topY - textPaint.textSize * 0.35f
        canvas.drawCircle(dotX, dotY, r * 0.05f, paint)
        paint.color = dotColor
        canvas.drawCircle(dotX, dotY, r * 0.028f, paint)

        // --- Bas : vitesse GPS + distance du tracé ----------------------------------------------
        val speedKmh = if (fresh) fix!!.speedKmh else 0.0
        val speed = if (mph) speedKmh * 0.621371 else speedKmh
        val speedText = if (!fresh) "--" else if (speed < 10) String.format(Locale.US, "%.1f", speed)
            else String.format(Locale.US, "%d", speed.toInt())
        textPaint.textSize = r * 0.27f
        val speedY = cy + r * 0.69f
        textPaint.shader = LinearGradient(0f, speedY - textPaint.textSize * 0.8f, 0f, speedY,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFD9DCE1.toInt(), 0xFF8E939B.toInt(), 0xFFE8EAED.toInt(), 0xFFB5B9C0.toInt()),
            floatArrayOf(0f, 0.35f, 0.55f, 0.75f, 1f), Shader.TileMode.CLAMP)
        textPaint.textSkewX = -0.12f
        textPaint.setShadowLayer(7f * density, 0f, 0f, withAlpha(accent, 200))
        canvas.drawText(speedText, cx, speedY, textPaint)
        textPaint.shader = null
        textPaint.textSkewX = 0f
        textPaint.setShadowLayer(3f * density, 0f, 0f, 0xCC000000.toInt())

        val dist = TraceTracker.distanceM
        val distText = if (mph) String.format(Locale.US, "%.2f mi", dist / 1609.344)
            else if (dist < 1000) String.format(Locale.US, "%d m", dist.toInt())
            else String.format(Locale.US, "%.2f km", dist / 1000.0)
        textPaint.textSize = r * 0.085f
        textPaint.color = light
        canvas.drawText((if (mph) "mph" else "km/h") + "  ·  " + distText, cx, cy + r * 0.83f, textPaint)

        // --- Messages d'état --------------------------------------------------------------------
        val message = when {
            !hasPermission -> context.getString(R.string.trace_need_permission)
            fix == null -> context.getString(R.string.trace_searching)
            !fresh -> context.getString(R.string.trace_signal_lost)
            else -> null
        }
        if (message != null) {
            textPaint.textSize = r * 0.085f
            textPaint.color = Color.WHITE
            val lines = message.split("\n")
            var y = cy - r * 0.32f
            lines.forEach { canvas.drawText(it, cx, y, textPaint); y += textPaint.textSize * 1.25f }
        }
        textPaint.clearShadowLayer()
    }

    /** Marqueur : halo, chevron de direction, disque sombre cerclé d'accent et logo X. */
    private fun drawMarker(canvas: Canvas, x: Float, y: Float, s: Float, accent: Int, light: Int, fresh: Boolean) {
        val a = if (fresh) 0xFF else 0x80
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(x, y, s * 2.2f, withAlpha(accent, if (fresh) 0x70 else 0x30), 0x00000000, Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, s * 2.2f, paint)
        paint.shader = null
        // Chevron vers le haut (= sens de la marche).
        path.reset()
        path.moveTo(x, y - s * 1.75f)
        path.lineTo(x + s * 0.62f, y - s * 0.78f)
        path.lineTo(x, y - s * 1.05f)
        path.lineTo(x - s * 0.62f, y - s * 0.78f)
        path.close()
        paint.color = withAlpha(light, a)
        canvas.drawPath(path, paint)
        paint.color = withAlpha(0xFF0A0C10.toInt(), 0xF0)
        canvas.drawCircle(x, y, s, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2.2f * density
        paint.color = withAlpha(accent, a)
        canvas.drawCircle(x, y, s, paint)
        logo?.let {
            val d = s * 1.45f
            paint.style = Paint.Style.FILL
            paint.alpha = a
            canvas.drawBitmap(it, null, RectF(x - d / 2, y - d / 2, x + d / 2, y + d / 2), paint.apply { isFilterBitmap = true })
            paint.alpha = 0xFF
        }
    }

    private fun formatRange(m: Float): String =
        if (m >= 1000) String.format(Locale.US, if (m % 1000 == 0f) "%.0f km" else "%.1f km", m / 1000f)
        else String.format(Locale.US, "%d m", m.toInt())

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (!TraceTracker.hasPermission(context)) {
                onRequestPermission?.invoke()
                return true
            }
            zoomIndex = (zoomIndex + 1) % ZOOMS.size
            onFeedback?.invoke(formatRange(ZOOMS[zoomIndex]))
            invalidate()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            TraceTracker.reset()
            onFeedback?.invoke(context.getString(R.string.trace_cleared))
        }
    })

    companion object {
        /** Distance (m) entre le marqueur et l'anneau extérieur, par niveau de zoom. */
        private val ZOOMS = floatArrayOf(100f, 300f, 1000f)
        /** Côté (px) de l'image de fond demandée au téléphone (envoi < 100 Ko). */
        private const val MAP_SIZE = 480
    }
}
