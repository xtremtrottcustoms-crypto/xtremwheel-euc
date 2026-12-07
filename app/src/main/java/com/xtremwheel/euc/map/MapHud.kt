package com.xtremwheel.euc.map

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.widget.ImageButton
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.xtremwheel.euc.R
import com.xtremwheel.euc.theme.ThemeSkin
import com.xtremwheel.euc.utils.ThemeManager
import kotlin.math.min

/**
 * Habillage « HUD » des écrans carte, assorti à l'écran de conduite : cadres biseautés sombres à
 * bord lumineux (comme les blocs de [ThemeSkin]), textes du compteur, et marqueur de position
 * au logo X.
 */
object MapHud {
    const val DANGER = 0xFFFF3B3B.toInt()

    enum class Kind { NORMAL, ACTIVE, DANGER }

    // --- Panneaux ---------------------------------------------------------------------------

    /** Cadre biseauté lumineux pour les panneaux posés sur la carte. */
    class Panel(private val c: MapTheme.Colors, private val density: Float, private val cutDp: Float = 14f) : Drawable() {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val stripe = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val innerPath = Path()

        override fun draw(canvas: Canvas) {
            val m = 3f * density
            val r = RectF(bounds.left + m, bounds.top + m, bounds.right - m, bounds.bottom - m)
            if (r.width() <= 0 || r.height() <= 0) return
            val cut = min(r.height() * 0.3f, cutDp * density)
            ThemeSkin.bevel(path, r, cut)
            fill.shader = LinearGradient(0f, r.top, 0f, r.bottom,
                intArrayOf(0xE0121418.toInt(), 0xEB050607.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawPath(path, fill)
            glow.strokeWidth = 5f * density
            glow.color = ThemeSkin.withAlpha(c.accent, 55)
            canvas.drawPath(path, glow)
            border.strokeWidth = 1.5f * density
            border.shader = if (c.accent2 != c.accent && c.spec?.dualColor == true)
                LinearGradient(r.left, 0f, r.right, 0f, c.accent, c.accent2, Shader.TileMode.CLAMP) else null
            border.color = c.accent
            canvas.drawPath(path, border)
            val d = 3.5f * density
            ThemeSkin.bevel(innerPath, RectF(r.left + d, r.top + d, r.right - d, r.bottom - d), cut * 0.8f)
            inner.strokeWidth = 1f * density
            inner.shader = LinearGradient(0f, r.top, 0f, r.bottom,
                intArrayOf(0x4DFFFFFF, 0x12FFFFFF, 0x30FFFFFF), null, Shader.TileMode.CLAMP)
            canvas.drawPath(innerPath, inner)
            // Rayures d'accent dans le coin bas droit (signature des blocs du compteur).
            stripe.color = ThemeSkin.withAlpha(c.accent, 220)
            val sw = 4f * density; val sh = 3f * density
            val y = r.bottom - d - sh * 0.4f
            for (k in 0 until 3) {
                val x = r.right - cut - 6f * density - (k + 1) * (sw + 3f * density)
                path.reset()
                path.moveTo(x + sh, y - sh); path.lineTo(x + sh + sw, y - sh)
                path.lineTo(x + sw, y); path.lineTo(x, y); path.close()
                canvas.drawPath(path, stripe)
            }
        }

        override fun getPadding(padding: Rect): Boolean {
            val p = (12 * density).toInt()
            padding.set(p, (10 * density).toInt(), p, (10 * density).toInt())
            return true
        }
        override fun setAlpha(alpha: Int) { fill.alpha = alpha; border.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) { border.colorFilter = colorFilter }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    // --- Boutons ----------------------------------------------------------------------------

    /** Fond d'un bouton : octogone biseauté, sombre, bord et halo de la couleur [color]. */
    private class ButtonShape(private val color: Int, private val density: Float,
                              private val pressed: Boolean, private val filled: Boolean) : Drawable() {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val path = Path()
        private val innerPath = Path()

        override fun draw(canvas: Canvas) {
            val m = 4f * density
            val r = RectF(bounds.left + m, bounds.top + m, bounds.right - m, bounds.bottom - m)
            if (r.width() <= 0 || r.height() <= 0) return
            val cut = min(r.width(), r.height()) * 0.29f
            ThemeSkin.bevel(path, r, cut)
            fill.shader = if (filled) LinearGradient(0f, r.top, 0f, r.bottom,
                ThemeSkin.lighten(color), ColorUtils.blendARGB(color, Color.BLACK, 0.35f), Shader.TileMode.CLAMP)
            else LinearGradient(0f, r.top, 0f, r.bottom,
                intArrayOf(if (pressed) ColorUtils.compositeColors(ThemeSkin.withAlpha(color, 0x55), 0xF0121418.toInt())
                    else 0xE6181A1F.toInt(), 0xF0060708.toInt()), null, Shader.TileMode.CLAMP)
            canvas.drawPath(path, fill)
            glow.strokeWidth = (if (pressed) 8f else 5f) * density
            glow.color = ThemeSkin.withAlpha(color, if (pressed) 110 else 60)
            canvas.drawPath(path, glow)
            border.strokeWidth = 1.6f * density
            border.color = if (filled) ThemeSkin.lighten(color) else color
            canvas.drawPath(path, border)
            val d = 3f * density
            ThemeSkin.bevel(innerPath, RectF(r.left + d, r.top + d, r.right - d, r.bottom - d), cut * 0.75f)
            inner.strokeWidth = 1f * density
            inner.shader = LinearGradient(0f, r.top, 0f, r.bottom,
                intArrayOf(0x59FFFFFF, 0x0DFFFFFF, 0x33FFFFFF), null, Shader.TileMode.CLAMP)
            canvas.drawPath(innerPath, inner)
        }

        override fun setAlpha(alpha: Int) { fill.alpha = alpha; border.alpha = alpha; glow.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Bouton HUD : cadre biseauté lumineux, icône de la couleur du thème (rouge pour [Kind.DANGER]). */
    fun styleButton(button: ImageButton, c: MapTheme.Colors, kind: Kind = Kind.NORMAL) {
        val d = button.resources.displayMetrics.density
        val color = if (kind == Kind.DANGER) DANGER else c.accent
        val filled = kind == Kind.ACTIVE
        button.background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), ButtonShape(color, d, pressed = true, filled = filled))
            addState(intArrayOf(), ButtonShape(color, d, pressed = false, filled = filled))
        }
        val iconColor = if (filled) (if (ColorUtils.calculateLuminance(color) > 0.45) 0xFF0A0C10.toInt() else Color.WHITE)
            else if (kind == Kind.DANGER) 0xFFFF6B6B.toInt() else ThemeSkin.lighten(color)
        button.imageTintList = ColorStateList.valueOf(iconColor)
        button.scaleType = android.widget.ImageView.ScaleType.CENTER
    }

    // --- Textes -----------------------------------------------------------------------------

    /** Libellé : petites capitales espacées, gris clair (comme les libellés des blocs). */
    fun styleLabel(tv: TextView) {
        tv.text = tv.text.toString().uppercase(java.util.Locale.getDefault())
        tv.letterSpacing = 0.12f
        tv.setTextColor(0xFFB8BCC4.toInt())
        tv.textSize = 10f
    }

    /** Valeur : police du compteur, inclinée, halo d'accent ; [accent] = chiffre en couleur du thème. */
    fun styleValue(tv: TextView, c: MapTheme.Colors, accent: Boolean = false) {
        val d = tv.resources.displayMetrics.density
        try { tv.typeface = ThemeManager.getTypeface(tv.context) } catch (_: Exception) { }
        tv.paint.textSkewX = ThemeSkin.ITALIC
        tv.setTextColor(if (accent) ThemeSkin.lighten(c.accent) else Color.WHITE)
        tv.setShadowLayer((if (accent) 9f else 5f) * d, 0f, 0f, ThemeSkin.withAlpha(c.accent, if (accent) 210 else 140))
        // Marge pour que l'inclinaison et le halo ne soient pas rognés.
        tv.setPadding(0, 0, (6 * d).toInt(), 0)
    }

    // --- Fenêtre de choix -------------------------------------------------------------------

    /**
     * Liste de choix dans un cadre HUD sombre (au lieu de la boîte de dialogue blanche du
     * système) : titre à l'accent, ligne choisie marquée d'un losange lumineux.
     */
    fun choose(activity: android.app.Activity, c: MapTheme.Colors, title: String, items: List<String>,
               selected: Int, onPick: (Int) -> Unit) {
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val dialog = android.app.Dialog(activity)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        val box = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = Panel(c, d, cutDp = 18f)
            setPadding(dp(22), dp(18), dp(22), dp(16))
        }
        box.addView(TextView(activity).apply {
            text = title.uppercase(java.util.Locale.getDefault())
            letterSpacing = 0.12f
            textSize = 14f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(ThemeSkin.lighten(c.accent))
            setShadowLayer(6 * d, 0f, 0f, ThemeSkin.withAlpha(c.accent, 150))
            setPadding(0, 0, 0, dp(10))
        })
        items.forEachIndexed { i, label ->
            val on = i == selected
            box.addView(TextView(activity).apply {
                text = label
                textSize = 16f
                setTextColor(if (on) Color.WHITE else 0xFFC8CCD4.toInt())
                if (on) setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = android.view.Gravity.CENTER_VERTICAL
                compoundDrawablePadding = dp(14)
                setCompoundDrawablesRelativeWithIntrinsicBounds(Diamond(c.accent, d, on), null, null, null)
                setPadding(dp(4), dp(12), dp(4), dp(12))
                val ripple = android.util.TypedValue()
                activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
                setBackgroundResource(ripple.resourceId)
                setOnClickListener { dialog.dismiss(); onPick(i) }
            })
        }
        dialog.setContentView(box)
        dialog.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        dialog.window?.setLayout((activity.resources.displayMetrics.widthPixels * 0.86f).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT)
        dialog.show()
    }

    /** Losange de sélection : plein et lumineux si choisi, contour sinon. */
    private class Diamond(private val color: Int, density: Float, private val on: Boolean) : Drawable() {
        private val size = (18 * density).toInt()
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val path = Path()
        private val stroke = 1.6f * density
        override fun getIntrinsicWidth() = size
        override fun getIntrinsicHeight() = size
        override fun draw(canvas: Canvas) {
            val b = RectF(bounds); val cx = b.centerX(); val cy = b.centerY(); val r = b.width() / 2 - stroke
            path.reset()
            path.moveTo(cx, cy - r); path.lineTo(cx + r, cy); path.lineTo(cx, cy + r); path.lineTo(cx - r, cy); path.close()
            if (on) {
                p.style = Paint.Style.FILL; p.color = ThemeSkin.withAlpha(color, 70)
                canvas.drawCircle(cx, cy, r + stroke, p)
                p.color = ThemeSkin.lighten(color); canvas.drawPath(path, p)
            } else {
                p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.color = ThemeSkin.withAlpha(color, 170)
                canvas.drawPath(path, p)
            }
        }
        override fun setAlpha(alpha: Int) { p.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    // --- Marqueur de position ---------------------------------------------------------------

    fun positionDrawable(context: Context, c: MapTheme.Colors): Drawable = XMarker(context, c)

    /**
     * Logo X dans un anneau lumineux du thème, avec un chevron qui indique la direction (le
     * marqueur tourne avec le cap). Halo doux pour rester visible sur tous les fonds.
     */
    private class XMarker(context: Context, private val c: MapTheme.Colors) : Drawable() {
        private val density = context.resources.displayMetrics.density
        private val size = (64 * density).toInt()
        private val logo: Bitmap? = try {
            BitmapFactory.decodeResource(context.resources, R.drawable.x_logo)
        } catch (_: Throwable) { null }
        private val halo = Paint(Paint.ANTI_ALIAS_FLAG)
        private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE60B0D11.toInt() }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val ringGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val chevron = Paint(Paint.ANTI_ALIAS_FLAG)
        private val chevronEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; color = Color.WHITE; strokeJoin = Paint.Join.ROUND
        }
        private val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val path = Path()

        override fun getIntrinsicWidth() = size
        override fun getIntrinsicHeight() = size

        override fun draw(canvas: Canvas) {
            val b = bounds
            val s = b.width() / 64f
            val cx = b.exactCenterX(); val cy = b.exactCenterY()
            // Halo
            halo.shader = RadialGradient(cx, cy, 31 * s,
                intArrayOf(ThemeSkin.withAlpha(c.accent, 0x70), ThemeSkin.withAlpha(c.accent, 0x22), 0),
                floatArrayOf(0.45f, 0.75f, 1f), Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, 31 * s, halo)
            // Chevron de direction (au-dessus de l'anneau)
            path.reset()
            path.moveTo(cx, cy - 31 * s)
            path.lineTo(cx + 8 * s, cy - 19 * s)
            path.lineTo(cx, cy - 22 * s)
            path.lineTo(cx - 8 * s, cy - 19 * s)
            path.close()
            chevron.color = ThemeSkin.lighten(c.accent)
            canvas.drawPath(path, chevron)
            chevronEdge.strokeWidth = 1.2f * s
            canvas.drawPath(path, chevronEdge)
            // Disque sombre + anneau lumineux
            canvas.drawCircle(cx, cy, 19 * s, disc)
            ringGlow.strokeWidth = 5f * s
            ringGlow.color = ThemeSkin.withAlpha(c.accent, 90)
            canvas.drawCircle(cx, cy, 19 * s, ringGlow)
            ring.strokeWidth = 2f * s
            ring.color = c.accent
            canvas.drawCircle(cx, cy, 19 * s, ring)
            // Logo X
            val bmp = logo ?: return
            val box = 28 * s
            val k = min(box / bmp.width, box / bmp.height)
            val w = bmp.width * k; val h = bmp.height * k
            canvas.drawBitmap(bmp, null, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), bmpPaint)
        }

        override fun setAlpha(alpha: Int) { bmpPaint.alpha = alpha; ring.alpha = alpha; disc.alpha = alpha }
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
