package com.xtremwheel.euc.map

import android.content.Context
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import androidx.core.content.edit
import com.xtremwheel.euc.R
import org.osmdroid.views.MapView
import kotlin.math.cos
import kotlin.math.sin

/**
 * Style du fond de carte. Les tuiles restent celles d'OpenStreetMap (même source, même cache,
 * cartes hors ligne inchangées) : seul un filtre de couleurs est appliqué au dessin.
 *
 * - [THEME] : carte de nuit (clair/sombre inversés en gardant les teintes : eau bleu nuit,
 *   parcs vert sombre), désaturée et teintée par l'accent du thème actif.
 * - [NIGHT] : même carte de nuit, neutre (gris anthracite).
 * - [STANDARD] : carte OpenStreetMap d'origine.
 */
enum class MapStyle(val label: Int) {
    THEME(R.string.map_style_theme),
    NIGHT(R.string.map_style_night),
    STANDARD(R.string.map_style_standard);

    companion object {
        private const val PREFS = "xtremwheel_map"
        private const val KEY = "map_style"

        fun load(context: Context): MapStyle =
            entries.getOrNull(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY, 0)) ?: THEME

        fun save(context: Context, style: MapStyle) =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putInt(KEY, style.ordinal) }

        /** Applique le style enregistré à [map] (filtre des tuiles, fond pendant le chargement). */
        fun apply(map: MapView, style: MapStyle = load(map.context), colors: MapTheme.Colors = MapTheme.colors()) {
            val tiles = map.overlayManager.tilesOverlay
            // Libellés lisibles sur les écrans haute densité (sinon textes minuscules).
            map.isTilesScaledToDpi = true
            when (style) {
                STANDARD -> {
                    tiles.setColorFilter(null)
                    tiles.loadingBackgroundColor = 0xFFE5E3DF.toInt()
                    tiles.loadingLineColor = 0xFFD0CEC9.toInt()
                }
                else -> {
                    val m = nightMatrix(if (style == THEME) colors.accent else null)
                    tiles.setColorFilter(ColorMatrixColorFilter(m))
                    tiles.loadingBackgroundColor = 0xFF0B0D11.toInt()
                    tiles.loadingLineColor = 0xFF14171D.toInt()
                }
            }
            map.setBackgroundColor(if (style == STANDARD) 0xFFE5E3DF.toInt() else 0xFF0B0D11.toInt())
            map.invalidate()
        }

        /**
         * Inversion de la luminosité en conservant les teintes (inversion + rotation de teinte de
         * 180°), désaturation, puis légère teinte vers [accent] (null = neutre).
         */
        fun nightMatrix(accent: Int?): ColorMatrix {
            val m = ColorMatrix(floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f))
            m.postConcat(hueRotate(180f))
            m.postConcat(ColorMatrix().apply { setSaturation(if (accent == null) 0.2f else 0.35f) })
            // Contraste un peu réduit, fond légèrement relevé (pas de noir pur sous les routes).
            val c = 0.82f
            val lift = 8f
            m.postConcat(ColorMatrix(floatArrayOf(
                c, 0f, 0f, 0f, lift,
                0f, c, 0f, 0f, lift,
                0f, 0f, c, 0f, lift + 4f,
                0f, 0f, 0f, 1f, 0f)))
            if (accent != null) {
                // Mélange 82 % carte + 18 % d'une teinte multiplicative de l'accent, + reflet d'accent.
                val k = 0.14f
                val r = Color.red(accent) / 255f
                val g = Color.green(accent) / 255f
                val b = Color.blue(accent) / 255f
                m.postConcat(ColorMatrix(floatArrayOf(
                    (1 - k) + k * r * 1.4f, 0f, 0f, 0f, Color.red(accent) * 0.035f,
                    0f, (1 - k) + k * g * 1.4f, 0f, 0f, Color.green(accent) * 0.035f,
                    0f, 0f, (1 - k) + k * b * 1.4f, 0f, Color.blue(accent) * 0.035f,
                    0f, 0f, 0f, 1f, 0f)))
            }
            return m
        }

        /** Rotation de teinte (formule feColorMatrix hueRotate). */
        private fun hueRotate(degrees: Float): ColorMatrix {
            val a = Math.toRadians(degrees.toDouble())
            val cs = cos(a).toFloat()
            val sn = sin(a).toFloat()
            return ColorMatrix(floatArrayOf(
                0.213f + cs * 0.787f - sn * 0.213f, 0.715f - cs * 0.715f - sn * 0.715f, 0.072f - cs * 0.072f + sn * 0.928f, 0f, 0f,
                0.213f - cs * 0.213f + sn * 0.143f, 0.715f + cs * 0.285f + sn * 0.140f, 0.072f - cs * 0.072f - sn * 0.283f, 0f, 0f,
                0.213f - cs * 0.213f - sn * 0.787f, 0.715f - cs * 0.715f + sn * 0.715f, 0.072f + cs * 0.928f + sn * 0.072f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f))
        }
    }
}
