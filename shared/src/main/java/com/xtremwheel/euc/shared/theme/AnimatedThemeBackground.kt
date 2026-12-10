package com.xtremwheel.euc.shared.theme

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.DrawableRes
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * Fond d'écran animé d'un thème (téléphone et montre).
 *
 * Posé comme fond de fenêtre (téléphone) ou de la vue racine (montre) : aucune vue n'est ajoutée,
 * la mise en page ne bouge pas. Animation volontairement discrète :
 *  - lueur qui « respire » sur l'emblème X (deux couleurs en alternance pour le thème Carbone) ;
 *  - reflet lumineux qui fait lentement le tour de l'anneau ([ThemeSpec.phoneSweep]) ;
 *  - braises qui montent lentement ([ThemeSpec.embers], thème Batman) ;
 *  - voile sombre par-dessus pour garder la télémétrie lisible.
 *
 * Économie : cadence limitée ([frameMs]), arrêt avec [stop] (appelé en arrière-plan, écran éteint,
 * montre en veille) ou quand le drawable devient invisible ; image fixe si l'économiseur de
 * batterie est actif ou si les animations système sont désactivées ([shouldAnimate]).
 */
class AnimatedThemeBackground(
    private val res: Resources,
    @DrawableRes private val imageRes: Int,
    val spec: ThemeSpec,
    private val forWatch: Boolean,
) : Drawable(), Animatable {

    private val frameMs = if (forWatch) WATCH_FRAME_MS else PHONE_FRAME_MS
    private var bitmap: Bitmap? = null
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val imageMatrix = Matrix()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    }
    private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    }
    private val scrimPaint = Paint()

    // Géométrie de l'image une fois mise à l'échelle de l'écran
    private var ringCx = 0f
    private var ringCy = 0f
    private var ringR = 0f
    private var emblemY = 0f

    private var running = false
    private var animate = true
    private val startTime = SystemClock.uptimeMillis()

    private val frame = object : Runnable {
        override fun run() {
            invalidateSelf()
            if (running) scheduleSelf(this, SystemClock.uptimeMillis() + frameMs)
        }
    }

    /** Active ou non l'animation (false = image fixe, aucune image par seconde redessinée). */
    fun setAnimationEnabled(enabled: Boolean) {
        animate = enabled
        if (!enabled) stop()
        invalidateSelf()
    }

    override fun start() {
        if (running || !animate || !isVisible) return
        running = true
        scheduleSelf(frame, SystemClock.uptimeMillis() + frameMs)
    }

    override fun stop() {
        if (!running) return
        running = false
        unscheduleSelf(frame)
    }

    override fun isRunning() = running

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (!visible) stop()
        return changed
    }

    override fun onBoundsChange(bounds: Rect) {
        super.onBoundsChange(bounds)
        if (bounds.isEmpty) return
        val bmp = bitmap ?: decode()?.also { bitmap = it } ?: return
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        val bw = bmp.width.toFloat()
        val bh = bmp.height.toFloat()
        val scale = max(w / bw, h / bh)
        val dx = bounds.left + (w - bw * scale) / 2f
        // Recadrage vers le haut : l'anneau de l'image reste près du compteur.
        var dy = bounds.top + (h - bh * scale) * (if (forWatch) 0.5f else 0.3f)
        if (!forWatch && w > h) {
            // Téléphone à l'horizontale : l'image (verticale) est recadrée pour que son anneau soit
            // à mi-hauteur, autour du compteur, sans laisser de bord vide.
            val wanted = bounds.top + h * 0.56f - spec.phoneRingY * bh * scale
            dy = wanted.coerceIn(bounds.top + h - bh * scale, bounds.top.toFloat())
        }
        imageMatrix.setScale(scale, scale)
        imageMatrix.postTranslate(dx, dy)

        if (forWatch) {
            ringCx = dx + bw * scale / 2f
            ringCy = dy + spec.watchRingY * bh * scale
            ringR = spec.watchRingR * bw * scale
            emblemY = dy + spec.watchEmblemY * bh * scale
        } else {
            ringCx = dx + spec.phoneRingX * bw * scale
            ringCy = dy + spec.phoneRingY * bh * scale
            ringR = spec.phoneRingR * bw * scale
            emblemY = dy + spec.phoneEmblemY * bh * scale
        }

        val glowR = ringR * (if (forWatch) 0.75f else 0.9f) * spec.glowScale
        if (spec.dualColor) {
            glow1 = makeGlow(ringCx - glowR * 0.35f, emblemY, glowR, spec.accent)
            glow2 = makeGlow(ringCx + glowR * 0.35f, emblemY, glowR, spec.accent2)
        } else {
            glow1 = makeGlow(ringCx, emblemY, glowR, spec.accent)
            glow2 = null
        }

        val light = blend(spec.accent, Color.WHITE, 0.45f)
        sweepPaint.strokeWidth = ringR * 0.07f
        sweepPaint.shader = SweepGradient(
            ringCx, ringCy,
            intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, withAlpha(light, 150), Color.TRANSPARENT),
            floatArrayOf(0f, 0.80f, 0.90f, 0.97f),
        )
        if (spec.embers) setupEmbers(bounds)
        // Voile : la montre assombrit surtout le centre (vitesse), le téléphone surtout le bas (blocs).
        scrimPaint.shader = if (forWatch) {
            RadialGradient(ringCx, ringCy, max(w, h) / 2f,
                intArrayOf(0xA6000000.toInt(), 0x8C000000.toInt(), 0x59000000),
                floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        } else {
            LinearGradient(0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(),
                intArrayOf(0x80000000.toInt(), 0x80000000.toInt(), 0xA6000000.toInt()),
                floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        }
    }

    override fun draw(canvas: Canvas) {
        val bmp = bitmap ?: run { canvas.drawColor(Color.BLACK); return }
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(bmp, imageMatrix, bitmapPaint)

        val t = if (animate) (SystemClock.uptimeMillis() - startTime) / 1000f else 0f
        val pulse = if (animate) 0.5f + 0.5f * sin(2f * PI.toFloat() * t / PULSE_S) else 0.5f

        // Lueur sur l'emblème (deux couleurs en opposition de phase pour le thème bicolore).
        drawGlow(canvas, glow1, pulse)
        if (spec.dualColor) drawGlow(canvas, glow2, 1f - pulse)

        if (spec.embers) drawEmbers(canvas, t)

        // Reflet qui fait le tour de l'anneau.
        if (animate && (forWatch || spec.phoneSweep)) {
            canvas.save()
            canvas.rotate(360f * (t % SWEEP_S) / SWEEP_S, ringCx, ringCy)
            canvas.drawCircle(ringCx, ringCy, ringR * 0.93f, sweepPaint)
            canvas.restore()
        }

        // Voile de lisibilité par-dessus tout.
        canvas.drawRect(bounds, scrimPaint)
    }

    // Braises : positions tirées une fois (graine fixe), seule la hauteur avance avec le temps.
    private val emberCount = if (forWatch) 10 else 22
    private val emberX = FloatArray(emberCount)
    private val emberSpeed = FloatArray(emberCount)
    private val emberPhase = FloatArray(emberCount)
    private val emberSize = FloatArray(emberCount)
    private val emberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    }
    private var emberTop = 0f
    private var emberSpan = 0f

    private fun setupEmbers(bounds: Rect) {
        val rnd = java.util.Random(spec.id.toLong())
        val w = bounds.width().toFloat()
        val unit = w / (if (forWatch) 160f else 360f)
        for (i in 0 until emberCount) {
            emberX[i] = bounds.left + w * (0.04f + 0.92f * rnd.nextFloat())
            emberSpeed[i] = 1f / (EMBER_MIN_S + (EMBER_MAX_S - EMBER_MIN_S) * rnd.nextFloat())
            emberPhase[i] = rnd.nextFloat()
            emberSize[i] = unit * (0.8f + 1.4f * rnd.nextFloat())
        }
        // Les braises naissent en bas et s'éteignent vers le tiers supérieur.
        emberSpan = bounds.height() * 0.75f
        emberTop = bounds.bottom.toFloat()
        emberPaint.color = blend(spec.accent, 0xFFFF8A3D.toInt(), 0.35f)
    }

    private fun drawEmbers(canvas: Canvas, t: Float) {
        for (i in 0 until emberCount) {
            // Image fixe (animations coupées) : braises figées à leur position de départ.
            val life = (emberPhase[i] + t * emberSpeed[i]) % 1f
            val fade = sin(PI.toFloat() * life)   // 0 → 1 → 0 sur la montée
            emberPaint.alpha = (EMBER_ALPHA * fade).toInt()
            val drift = emberSize[i] * 3f * sin(2f * PI.toFloat() * (life * 1.5f + emberPhase[i]))
            canvas.drawCircle(emberX[i] + drift, emberTop - life * emberSpan, emberSize[i], emberPaint)
        }
    }

    /** Lueur précalculée : seule son opacité change d'une image à l'autre (aucune allocation). */
    private class Glow(val x: Float, val y: Float, val r: Float, val shader: Shader)

    private var glow1: Glow? = null
    private var glow2: Glow? = null

    private fun makeGlow(x: Float, y: Float, r: Float, color: Int) = Glow(x, y, r,
        RadialGradient(x, y, r,
            intArrayOf(withAlpha(color, 255), withAlpha(color, 85), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP))

    private fun drawGlow(canvas: Canvas, glow: Glow?, level: Float) {
        glow ?: return
        glowPaint.shader = glow.shader
        glowPaint.alpha = (GLOW_MIN + (GLOW_MAX - GLOW_MIN) * level).toInt()
        canvas.drawCircle(glow.x, glow.y, glow.r, glowPaint)
    }

    private fun decode(): Bitmap? = try {
        BitmapFactory.decodeResource(res, imageRes, BitmapFactory.Options().apply { inScaled = false })
    } catch (_: OutOfMemoryError) {
        null
    }

    override fun setAlpha(alpha: Int) {
        bitmapPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        bitmapPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    companion object {
        private const val PHONE_FRAME_MS = 40L   // ~25 i/s : largement assez pour un mouvement lent
        private const val WATCH_FRAME_MS = 66L   // ~15 i/s sur la montre
        private const val PULSE_S = 4.5f         // respiration de la lueur
        private const val SWEEP_S = 9f           // un tour de l'anneau
        private const val GLOW_MIN = 18
        private const val GLOW_MAX = 85
        private const val EMBER_MIN_S = 9f       // durée de montée d'une braise
        private const val EMBER_MAX_S = 16f
        private const val EMBER_ALPHA = 170

        /** Faut-il animer ? Non si économiseur de batterie ou animations désactivées. */
        fun shouldAnimate(context: Context): Boolean {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP && pm?.isPowerSaveMode == true) return false
            val scale = try {
                Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            } catch (_: Exception) { 1f }
            return scale > 0f
        }

        private fun withAlpha(color: Int, alpha: Int) =
            (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

        private fun blend(a: Int, b: Int, f: Float): Int {
            val r = (Color.red(a) + (Color.red(b) - Color.red(a)) * f).toInt()
            val g = (Color.green(a) + (Color.green(b) - Color.green(a)) * f).toInt()
            val bl = (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f).toInt()
            return Color.rgb(r, g, bl)
        }
    }
}
