package com.xtremwheel.euc.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp
import com.xtremwheel.euc.shared.theme.ThemeSpec
import com.xtremwheel.euc.theme.ThemeBackgrounds

/**
 * Couleurs des réglages, déduites du thème choisi (accent du fond animé, ou cyan Xtremwheel pour le
 * thème d'origine). Utilisé par tous les composants de `settings/`.
 */
data class XwPalette(
    val accent: Color,
    val accent2: Color,
    /** Fond de la page (semi-transparent : le fond animé du thème reste deviné). */
    val pageTop: Color,
    val pageBottom: Color,
    /** Cartes des groupes. */
    val card: Color,
    val cardHeader: Color,
    val text: Color = Color(0xFFF2F4F7),
    val textDim: Color = Color(0xFFA3AAB7),
    val divider: Color = Color(0x14FFFFFF),
) {
    /** Liseré dégradé des cartes et de la barre du haut. */
    val edge: Brush get() = Brush.horizontalGradient(listOf(accent.copy(alpha = 0.55f), accent2.copy(alpha = 0.30f)))
    val glowLine: Brush get() = Brush.horizontalGradient(
        listOf(Color.Transparent, accent, accent2, Color.Transparent))
    /** Interrupteurs : neutres quand désactivés, accent quand activés. */
    @Composable
    fun switchColors() = androidx.compose.material3.SwitchDefaults.colors(
        checkedThumbColor = Color(0xFF0A0C10),
        checkedTrackColor = accent,
        checkedBorderColor = accent,
        checkedIconColor = accent,
        uncheckedThumbColor = textDim,
        uncheckedTrackColor = Color(0x14FFFFFF),
        uncheckedBorderColor = Color(0x33FFFFFF),
    )
    /** Pastille derrière les icônes. */
    val iconChip: Color get() = accent.copy(alpha = 0.16f)

    companion object {
        val Original = XwPalette(
            accent = Color(0xFF00D4F5),
            accent2 = Color(0xFF4F8DFF),
            pageTop = Color(0xF20D1628),
            pageBottom = Color(0xF2070C16),
            card = Color(0xE6142036),
            cardHeader = Color(0xFF7FE9FA),
        )

        fun of(spec: ThemeSpec?): XwPalette {
            spec ?: return Original
            val a = Color(spec.accent)
            val b = Color(spec.accent2).let { if (spec.dualColor) it else lighten(a) }
            return XwPalette(
                accent = a,
                accent2 = b,
                pageTop = Color(0xC7050608),
                pageBottom = Color(0xEB020203),
                card = a.copy(alpha = 0.06f).compositeOver(Color(0xE014161B)),
                cardHeader = lighten(a),
            )
        }

        private fun lighten(c: Color) = Color(
            red = c.red + (1f - c.red) * 0.35f,
            green = c.green + (1f - c.green) * 0.35f,
            blue = c.blue + (1f - c.blue) * 0.35f,
        )
    }
}

val LocalXwPalette = staticCompositionLocalOf { XwPalette.Original }

/** Thème Material des réglages, aligné sur le thème de l'application (change en direct). */
@Composable
fun SettingsTheme(content: @Composable () -> Unit) {
    val spec by ThemeBackgrounds.specState
    val p = XwPalette.of(spec)
    val surface = Color(0xFF15181E)
    val colors = darkColorScheme(
        primary = p.accent,
        onPrimary = Color(0xFF06080C),
        primaryContainer = p.accent.copy(alpha = 0.22f).compositeOver(surface),
        onPrimaryContainer = p.text,
        secondary = p.accent2,
        onSecondary = Color(0xFF06080C),
        secondaryContainer = p.accent2.copy(alpha = 0.18f).compositeOver(surface),
        onSecondaryContainer = p.text,
        tertiary = p.accent2,
        background = Color(0xFF0B0D11),
        onBackground = p.text,
        surface = surface,
        onSurface = p.text,
        surfaceVariant = Color(0xFF242832),
        onSurfaceVariant = p.textDim,
        surfaceContainerLowest = Color(0xFF0E1015),
        surfaceContainerLow = Color(0xFF13161B),
        surfaceContainer = Color(0xFF181B21),
        surfaceContainerHigh = p.accent.copy(alpha = 0.05f).compositeOver(Color(0xFF1B1E25)),
        surfaceContainerHighest = Color(0xFF23262E),
        surfaceTint = p.accent,
        outline = p.accent.copy(alpha = 0.55f),
        outlineVariant = p.divider,
        inverseSurface = Color(0xFFE6E8EC),
        inverseOnSurface = Color(0xFF15181E),
        inversePrimary = p.accent,
    )
    MaterialTheme(
        colorScheme = colors,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(8.dp),
            small = RoundedCornerShape(12.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(22.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
    ) {
        CompositionLocalProvider(LocalXwPalette provides p, content = content)
    }
}
