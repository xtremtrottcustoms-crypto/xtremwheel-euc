package com.xtremwheel.euc.map

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.DrawableCompat
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.xtremwheel.euc.shared.theme.ThemeSpec
import org.koin.core.component.get
import com.xtremwheel.euc.theme.ThemeBarDrawable

/**
 * Couleurs du thème actif pour les écrans carte (carte en direct, relecture de trajet) et
 * l'entrée de menu qui ouvre la carte. Même source que l'écran de conduite et les réglages
 * ([ThemeBackgrounds] / [ThemeSpec]) : thème d'origine = cyan Xtremwheel.
 * Seules les couleurs changent : aucune taille ni position de vue n'est modifiée.
 */
object MapTheme : org.koin.core.component.KoinComponent {
    /** Accent du thème d'origine (identique aux réglages). */
    const val ORIGINAL_ACCENT = 0xFF00D4F5.toInt()

    data class Colors(
        val spec: ThemeSpec?,
        val accent: Int,
        val accent2: Int,
        val panel: Int,
        val panelStroke: Int,
        val textDim: Int,
    )

    fun colors(): Colors {
        // Lecture seule : ne touche pas à ThemeBackgrounds.currentSpec (détection du changement).
        val spec = ThemeSpec.fromId(get<com.xtremwheel.euc.AppConfig>().appThemeInt)
        val accent = spec?.accent ?: ORIGINAL_ACCENT
        val accent2 = when {
            spec == null -> 0xFF4F8DFF.toInt()
            spec.dualColor -> spec.accent2
            else -> ColorUtils.blendARGB(accent, Color.WHITE, 0.35f)
        }
        val panel = if (spec == null) 0xE6142036.toInt()
            else ColorUtils.compositeColors(ColorUtils.setAlphaComponent(accent, 0x10), 0xE614161B.toInt())
        return Colors(
            spec = spec,
            accent = accent,
            accent2 = accent2,
            panel = panel,
            panelStroke = ColorUtils.setAlphaComponent(accent, 0x80),
            textDim = 0xB0FFFFFF.toInt(),
        )
    }

    /** Fond arrondi des panneaux d'information posés sur la carte. */
    fun panelBackground(context: Context, c: Colors): Drawable {
        val d = context.resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 14 * d
            setColor(c.panel)
            setStroke((1 * d).toInt().coerceAtLeast(1), c.panelStroke)
        }
    }

    /** Barre d'action : même cadre lumineux que la barre de l'écran principal. */
    fun styleActionBar(activity: AppCompatActivity, c: Colors) {
        val spec = c.spec ?: return
        activity.supportActionBar?.setBackgroundDrawable(
            ThemeBarDrawable(spec, activity.resources.displayMetrics.density)
        )
    }

    /**
     * Barre d'outils des écrans parcours (le thème de l'application n'a pas de barre d'action) :
     * flèche retour, icônes blanches, puis cadre lumineux du thème actif.
     */
    fun setupToolbar(activity: AppCompatActivity, toolbar: androidx.appcompat.widget.Toolbar, c: Colors) {
        activity.setSupportActionBar(toolbar)
        activity.supportActionBar?.setDisplayHomeAsUpEnabled(true)
        toolbar.navigationIcon = tint(toolbar.navigationIcon, Color.WHITE)
        toolbar.overflowIcon = tint(toolbar.overflowIcon, Color.WHITE)
        toolbar.setNavigationOnClickListener { activity.finish() }
        styleActionBar(activity, c)
    }

    fun tintFab(fab: FloatingActionButton, c: Colors) {
        fab.backgroundTintList = ColorStateList.valueOf(c.accent)
        // Icône sombre sur les accents clairs (cyan, orange), blanche sinon.
        val dark = ColorUtils.calculateLuminance(c.accent) > 0.45
        fab.imageTintList = ColorStateList.valueOf(if (dark) 0xFF0A0C10.toInt() else Color.WHITE)
    }

    fun tint(drawable: Drawable?, color: Int): Drawable? = drawable?.let {
        DrawableCompat.wrap(it.mutate()).apply { DrawableCompat.setTint(this, color) }
    }

    /** Marqueur de position : logo X dans un anneau du thème, chevron de direction. */
    fun positionArrow(context: Context, c: Colors): Drawable = MapHud.positionDrawable(context, c)

    /** Ancienne flèche de position (conservée, plus utilisée). */
    @Suppress("unused")
    private class ArrowDrawable(private val accent: Int, density: Float) : Drawable() {
        private val size = (40 * density).toInt()
        private val halo = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = ColorUtils.setAlphaComponent(accent, 0x55)
        }
        private val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
        }
        private val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = android.graphics.Paint.Style.STROKE
            strokeJoin = android.graphics.Paint.Join.ROUND
            strokeWidth = 2 * density
        }
        private val arrow = android.graphics.Path()

        override fun getIntrinsicWidth() = size
        override fun getIntrinsicHeight() = size

        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            val s = b.width() / 40f
            canvas.save()
            canvas.translate(b.left.toFloat(), b.top.toFloat())
            canvas.drawCircle(20 * s, 20 * s, 18 * s, halo)
            arrow.reset()
            arrow.moveTo(20 * s, 6 * s)
            arrow.lineTo(30 * s, 32 * s)
            arrow.lineTo(20 * s, 26 * s)
            arrow.lineTo(10 * s, 32 * s)
            arrow.close()
            canvas.drawPath(arrow, fill)
            canvas.drawPath(arrow, stroke)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            halo.alpha = alpha * 0x55 / 255; fill.alpha = alpha; stroke.alpha = alpha
        }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
            fill.colorFilter = colorFilter
        }
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** Repère de parcours : drapeau à l'accent du thème, libellé au toucher. */
    fun waypointMarker(map: org.osmdroid.views.MapView, c: Colors, lat: Double, lon: Double, label: String) =
        org.osmdroid.views.overlay.Marker(map).apply {
            position = org.osmdroid.util.GeoPoint(lat, lon)
            icon = tint(androidx.core.content.ContextCompat.getDrawable(map.context,
                com.xtremwheel.euc.R.drawable.ic_flag_24), c.accent)
            // Pied du drapeau (bas, côté gauche du dessin) sur la position.
            setAnchor(0.25f, 0.95f)
            title = label
        }

    /** Point de départ / d'arrivée d'un parcours (pastille cerclée de blanc). */
    fun endpointMarker(map: org.osmdroid.views.MapView, color: Int, lat: Double, lon: Double, label: String) =
        org.osmdroid.views.overlay.Marker(map).apply {
            val d = map.resources.displayMetrics.density
            position = org.osmdroid.util.GeoPoint(lat, lon)
            icon = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                setStroke((2.5f * d).toInt(), Color.WHITE)
                setSize((16 * d).toInt(), (16 * d).toInt())
            }
            setAnchor(org.osmdroid.views.overlay.Marker.ANCHOR_CENTER, org.osmdroid.views.overlay.Marker.ANCHOR_CENTER)
            title = label
        }

    fun styleTexts(c: Colors,accentViews: List<TextView>, dimViews: List<TextView>) {
        accentViews.forEach { it.setTextColor(c.accent) }
        dimViews.forEach { it.setTextColor(c.textDim) }
    }

    fun styleSeekBar(view: View, c: Colors) {
        val seek = view as? android.widget.SeekBar ?: return
        seek.progressTintList = ColorStateList.valueOf(c.accent)
        seek.thumbTintList = ColorStateList.valueOf(c.accent)
    }
}
