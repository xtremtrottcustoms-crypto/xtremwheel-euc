package com.xtremwheel.euc.theme

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import com.xtremwheel.euc.shared.theme.ThemeSpec
import kotlin.math.min

/**
 * Habillage « gaming » de l'écran principal pour les thèmes à fond animé.
 *
 * Ne change aucune position : il dessine des cadres et des effets autour des éléments existants
 * (blocs d'info, arc du compteur, vitesse). Le thème d'origine n'utilise pas cette classe.
 */
class ThemeSkin(val spec: ThemeSpec, private val density: Float) {

    val accent = spec.accent
    val accent2 = spec.accent2

    // region Blocs d'info (dessinés dans un bitmap logiciel : le flou est permis et ne coûte rien par image)
    private val boxFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boxGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        maskFilter = BlurMaskFilter(6f * density, BlurMaskFilter.Blur.NORMAL)
    }
    private val boxBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val boxInner = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val stripe = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val innerPath = Path()

    /** Cadre biseauté (coins coupés), fond sombre, bord lumineux et petites rayures d'accent. */
    fun drawBox(canvas: Canvas, rect: RectF, index: Int) {
        val inset = 3f * density
        val r = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        if (r.width() <= 0 || r.height() <= 0) return
        val cut = min(r.height() * 0.28f, 18f * density)
        bevel(path, r, cut)

        boxFill.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            intArrayOf(0xD9101114.toInt(), 0xE6050506.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawPath(path, boxFill)

        val color = if (spec.dualColor && index % 2 == 1) accent2 else accent
        boxGlow.color = withAlpha(color, 170)
        boxGlow.strokeWidth = 4f * density
        canvas.drawPath(path, boxGlow)
        boxBorder.color = color
        boxBorder.strokeWidth = 1.6f * density
        canvas.drawPath(path, boxBorder)

        // Liseré métallique intérieur
        val d = 3.5f * density
        bevel(innerPath, RectF(r.left + d, r.top + d, r.right - d, r.bottom - d), cut * 0.8f)
        boxInner.strokeWidth = 1f * density
        boxInner.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            intArrayOf(0x66FFFFFF, 0x1AFFFFFF, 0x40FFFFFF), null, Shader.TileMode.CLAMP)
        canvas.drawPath(innerPath, boxInner)

        // Rayures obliques d'accent dans le coin bas (côté extérieur de l'écran)
        stripe.color = withAlpha(color, 220)
        val sw = 4f * density
        val sh = 3f * density
        val y = r.bottom - d - sh * 0.4f
        val leftSide = index % 2 == 0
        for (k in 0 until 3) {
            val x = if (leftSide) r.left + cut + 6f * density + k * (sw + 3f * density)
            else r.right - cut - 6f * density - (k + 1) * (sw + 3f * density)
            path.reset()
            path.moveTo(x + sh, y - sh)
            path.lineTo(x + sh + sw, y - sh)
            path.lineTo(x + sw, y)
            path.lineTo(x, y)
            path.close()
            canvas.drawPath(path, stripe)
        }
    }

    // region Icônes des blocs (tracées en vectoriel, couleur du thème + halo)
    enum class BlockIcon { BOLT, GAUGE, CLOCK, FLAG, PIN, ROAD, BATTERY, THERMO, PULSE, SINE, POWER }

    private val iconStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconPath = Path()

    /** Couleur de l'icône du bloc [index] (alternance cyan / orange pour Carbone). */
    fun boxColor(index: Int) = if (spec.dualColor && index % 2 == 1) accent2 else accent

    /**
     * Icône centrée en ([cx], [cy]), de taille [size]. [max] ajoute un petit triangle « maximum ».
     * Dessinée deux fois : halo flou puis trait net (bitmap logiciel : le flou est permis).
     */
    fun drawIcon(canvas: Canvas, icon: BlockIcon, max: Boolean, cx: Float, cy: Float, size: Float, color: Int) {
        // Le flou suit l'échelle du canvas (unités de l'icône : -1..1) → 0.24 ≈ 12 % de la taille.
        val glow = BlurMaskFilter(0.24f, BlurMaskFilter.Blur.NORMAL)
        for (pass in 0..1) {
            val mf = if (pass == 0) glow else null
            iconStroke.maskFilter = mf
            iconFill.maskFilter = mf
            iconStroke.color = if (pass == 0) withAlpha(color, 200) else color
            iconFill.color = iconStroke.color
            iconStroke.strokeWidth = size * (if (pass == 0) 0.16f else 0.085f)
            canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(size / 2f, size / 2f)
            iconStroke.strokeWidth /= size / 2f
            drawShape(canvas, icon)
            if (max) {
                iconFill.color = if (pass == 0) withAlpha(color, 200) else lighten(color)
                tri(canvas, 0.78f, -0.78f, 0.34f)
            }
            canvas.restore()
        }
        iconStroke.maskFilter = null
        iconFill.maskFilter = null
    }

    private fun tri(canvas: Canvas, x: Float, y: Float, s: Float) {
        iconPath.reset()
        iconPath.moveTo(x, y - s / 2f)
        iconPath.lineTo(x + s / 2f, y + s / 2f)
        iconPath.lineTo(x - s / 2f, y + s / 2f)
        iconPath.close()
        canvas.drawPath(iconPath, iconFill)
    }

    private fun drawShape(c: Canvas, icon: BlockIcon) {
        val p = iconPath
        p.reset()
        when (icon) {
            BlockIcon.BOLT -> {
                p.moveTo(0.18f, -1f); p.lineTo(-0.55f, 0.12f); p.lineTo(-0.05f, 0.12f)
                p.lineTo(-0.2f, 1f); p.lineTo(0.58f, -0.15f); p.lineTo(0.06f, -0.15f); p.close()
                c.drawPath(p, iconFill)
            }
            BlockIcon.GAUGE -> {
                c.drawArc(-0.88f, -0.88f, 0.88f, 0.88f, 150f, 240f, false, iconStroke)
                for (k in 0..4) {
                    val a = Math.toRadians(150.0 + k * 60.0)
                    val cos = kotlin.math.cos(a).toFloat(); val sin = kotlin.math.sin(a).toFloat()
                    c.drawLine(cos * 0.62f, sin * 0.62f, cos * 0.78f, sin * 0.78f, iconStroke)
                }
                c.drawLine(0f, 0.1f, 0.42f, -0.38f, iconStroke)
                c.drawCircle(0f, 0.1f, 0.13f, iconFill)
            }
            BlockIcon.CLOCK -> {
                c.drawCircle(0f, 0f, 0.86f, iconStroke)
                c.drawLine(0f, 0f, 0f, -0.55f, iconStroke)
                c.drawLine(0f, 0f, 0.4f, 0.18f, iconStroke)
            }
            BlockIcon.FLAG -> {
                c.drawLine(-0.7f, 0.98f, -0.7f, -0.95f, iconStroke)
                c.drawRect(-0.7f, -0.9f, 0.85f, 0.05f, iconStroke)
                val cw = 1.55f / 4f; val ch = 0.95f / 2f
                for (row in 0..1) for (col in 0..3) if ((row + col) % 2 == 0)
                    c.drawRect(-0.7f + col * cw, -0.9f + row * ch, -0.7f + (col + 1) * cw, -0.9f + (row + 1) * ch, iconFill)
            }
            BlockIcon.PIN -> {
                val oval = RectF(-0.6f, -0.9f, 0.6f, 0.3f)
                p.moveTo(0f, 0.98f)
                p.arcTo(oval, 125f, 290f)
                p.close()
                c.drawPath(p, iconStroke)
                c.drawCircle(0f, -0.3f, 0.2f, iconFill)
            }
            BlockIcon.ROAD -> {
                c.drawLine(-0.25f, -0.9f, -0.85f, 0.95f, iconStroke)
                c.drawLine(0.25f, -0.9f, 0.85f, 0.95f, iconStroke)
                c.drawLine(0f, -0.75f, 0f, -0.5f, iconStroke)
                c.drawLine(0f, -0.2f, 0f, 0.1f, iconStroke)
                c.drawLine(0f, 0.45f, 0f, 0.85f, iconStroke)
            }
            BlockIcon.BATTERY -> {
                c.drawRoundRect(-0.88f, -0.48f, 0.68f, 0.48f, 0.12f, 0.12f, iconStroke)
                c.drawRect(0.76f, -0.2f, 0.95f, 0.2f, iconFill)
                c.drawRect(-0.68f, -0.28f, 0.2f, 0.28f, iconFill)
            }
            BlockIcon.THERMO -> {
                c.drawRoundRect(-0.22f, -0.95f, 0.22f, 0.32f, 0.22f, 0.22f, iconStroke)
                c.drawCircle(0f, 0.6f, 0.36f, iconStroke)
                c.drawCircle(0f, 0.6f, 0.17f, iconFill)
                c.drawLine(0f, 0.5f, 0f, -0.45f, iconStroke)
            }
            BlockIcon.PULSE -> {
                p.moveTo(-1f, 0.1f); p.lineTo(-0.5f, 0.1f); p.lineTo(-0.28f, -0.65f)
                p.lineTo(0.02f, 0.75f); p.lineTo(0.26f, -0.3f); p.lineTo(0.45f, 0.1f); p.lineTo(1f, 0.1f)
                c.drawPath(p, iconStroke)
            }
            BlockIcon.SINE -> {
                p.moveTo(-1f, 0f)
                p.cubicTo(-0.6f, -1.1f, -0.4f, -1.1f, 0f, 0f)
                p.cubicTo(0.4f, 1.1f, 0.6f, 1.1f, 1f, 0f)
                c.drawPath(p, iconStroke)
            }
            BlockIcon.POWER -> {
                c.drawArc(-0.78f, -0.72f, 0.78f, 0.84f, -55f, 290f, false, iconStroke)
                c.drawLine(0f, -0.95f, 0f, -0.05f, iconStroke)
            }
        }
    }
    // endregion

    /** Couleur des valeurs et des libellés dans les blocs. */
    fun styleBoxText(value: Paint, label: Paint) {
        value.color = Color.WHITE
        value.textSkewX = ITALIC
        value.setShadowLayer(4f * density, 0f, 0f, withAlpha(accent, 140))
        label.color = 0xFFB8BCC4.toInt()
        label.alpha = 230
        label.textSkewX = ITALIC
        label.clearShadowLayer()
    }

    /** Dégradé chromé vertical pour un texte situé entre [top] et [bottom]. */
    fun metal(top: Float, bottom: Float): Shader = LinearGradient(0f, top, 0f, bottom,
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFD9DCE1.toInt(), 0xFF8E939B.toInt(), 0xFFE8EAED.toInt(), 0xFFB5B9C0.toInt()),
        floatArrayOf(0f, 0.35f, 0.55f, 0.75f, 1f), Shader.TileMode.CLAMP)
    // endregion

    // region Compteur (dessiné à chaque image : uniquement des opérations accélérées)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glowArc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var arcShaderRect = RectF()
    private var arcShader: Shader? = null

    /** Dégradé des segments actifs (bicolore pour Carbone), mis en cache par taille. */
    fun arcShader(rect: RectF): Shader {
        if (arcShader == null || rect != arcShaderRect) {
            arcShaderRect = RectF(rect)
            val c2 = if (spec.dualColor) accent2 else lighten(accent)
            arcShader = SweepGradient(rect.centerX(), rect.centerY(),
                intArrayOf(c2, accent, accent, c2, c2),
                floatArrayOf(0f, 0.40f, 0.62f, 0.9f, 1f)).also {
                // 0° du dégradé = début du cadran (144°)
                val m = android.graphics.Matrix()
                m.setRotate(144f, rect.centerX(), rect.centerY())
                it.setLocalMatrix(m)
            }
        }
        return arcShader!!
    }

    val dimArcColor = 0x3DFFFFFF

    /** Halo sous la partie active de l'arc (trait large et transparent, sans flou). */
    fun drawArcGlow(canvas: Canvas, rect: RectF, stroke: Float, sweep: Float, color: Int?) {
        if (sweep <= 0f) return
        glowArc.strokeWidth = stroke * 1.35f
        if (color == null) { glowArc.shader = arcShader(rect); glowArc.color = Color.WHITE }
        else { glowArc.shader = null; glowArc.color = color }
        glowArc.alpha = 45
        canvas.drawArc(rect, 144f, sweep, false, glowArc)
    }

    /** Cerclages métalliques autour de l'arc + repère lumineux à midi. */
    fun drawRingFrame(canvas: Canvas, rect: RectF, stroke: Float) {
        val cx = rect.centerX()
        val cy = rect.centerY()
        val rOut = rect.width() / 2f + stroke / 2f + 3f * density
        val rIn = rect.width() / 2f - stroke / 2f - 3f * density
        ringPaint.shader = null
        ringPaint.strokeWidth = 2f * density
        ringPaint.color = 0x59C8CCD4
        canvas.drawArc(cx - rOut, cy - rOut, cx + rOut, cy + rOut, 140f, 260f, false, ringPaint)
        ringPaint.strokeWidth = 1.2f * density
        ringPaint.color = withAlpha(accent, 150)
        canvas.drawArc(cx - rIn, cy - rIn, cx + rIn, cy + rIn, 144f, 252f, false, ringPaint)
        // Repère à midi
        ringPaint.strokeWidth = 3f * density
        ringPaint.color = lighten(accent)
        canvas.drawLine(cx, cy - rOut - 2f * density, cx, cy - rIn + stroke * 0.15f, ringPaint)
    }

    /** Vitesse effet métal brossé avec halo d'accent (ombre de texte : accélérée partout). */
    fun styleSpeedText(paint: Paint, top: Float, bottom: Float) {
        paint.shader = metal(top, bottom)
        paint.textSkewX = ITALIC
        paint.setShadowLayer(10f * density, 0f, 0f, withAlpha(accent, 200))
    }

    fun resetText(paint: Paint) {
        paint.shader = null
        paint.textSkewX = 0f
        paint.clearShadowLayer()
    }
    // endregion

    companion object {
        /** Inclinaison « sport » des chiffres. */
        const val ITALIC = -0.12f

        fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

        fun lighten(c: Int): Int = Color.rgb(
            Color.red(c) + (255 - Color.red(c)) / 3,
            Color.green(c) + (255 - Color.green(c)) / 3,
            Color.blue(c) + (255 - Color.blue(c)) / 3)

        fun bevel(p: Path, r: RectF, cut: Float) {
            p.reset()
            p.moveTo(r.left + cut, r.top)
            p.lineTo(r.right - cut, r.top)
            p.lineTo(r.right, r.top + cut)
            p.lineTo(r.right, r.bottom - cut)
            p.lineTo(r.right - cut, r.bottom)
            p.lineTo(r.left + cut, r.bottom)
            p.lineTo(r.left, r.bottom - cut)
            p.lineTo(r.left, r.top + cut)
            p.close()
        }
    }
}

/** Fond de la barre du haut (heure + icônes) : même cadre biseauté lumineux que les blocs. */
class ThemeBarDrawable(private val spec: ThemeSpec, private val density: Float) : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()

    override fun draw(canvas: Canvas) {
        val m = 4f * density
        val r = RectF(bounds.left + m, bounds.top + m, bounds.right - m, bounds.bottom - m)
        if (r.width() <= 0 || r.height() <= 0) return
        ThemeSkin.bevel(path, r, min(r.height() * 0.3f, 14f * density))
        fill.shader = LinearGradient(0f, r.top, 0f, r.bottom,
            intArrayOf(0xCC15161A.toInt(), 0xE6060607.toInt()), null, Shader.TileMode.CLAMP)
        canvas.drawPath(path, fill)
        glow.strokeWidth = 5f * density
        glow.color = ThemeSkin.withAlpha(spec.accent, 50)
        canvas.drawPath(path, glow)
        border.strokeWidth = 1.5f * density
        border.shader = if (spec.dualColor) LinearGradient(r.left, 0f, r.right, 0f,
            spec.accent, spec.accent2, Shader.TileMode.CLAMP) else null
        border.color = spec.accent
        canvas.drawPath(path, border)
    }

    override fun setAlpha(alpha: Int) { fill.alpha = alpha; border.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { border.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
