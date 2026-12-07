package com.xtremwheel.euc.theme

import android.app.Activity
import androidx.core.content.ContextCompat
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import com.xtremwheel.euc.shared.theme.AnimatedThemeBackground
import com.xtremwheel.euc.shared.theme.ThemeSpec
import org.koin.core.component.KoinComponent
import org.koin.core.component.get

/**
 * Fond d'écran des thèmes sur le téléphone.
 *
 * Le thème d'origine garde son fond (@drawable/background). Les autres thèmes remplacent le fond
 * de la fenêtre par un [AnimatedThemeBackground] : les écrans restent transparents par-dessus,
 * aucune vue ni mise en page n'est modifiée.
 */
object ThemeBackgrounds : KoinComponent {

    private val appConfig: AppConfig get() = get()

    /** Thème animé actif (null = thème d'origine), lu par WheelView pour son habillage. */
    @Volatile
    var currentSpec: ThemeSpec? = null
        private set

    /** Prévenu quand le thème change (WheelView se redessine). */
    val listeners = mutableSetOf<() -> Unit>()

    /** Lit le thème choisi sans toucher à la fenêtre (vues créées avant install()). */
    fun refreshSpec(): ThemeSpec? = ThemeSpec.fromId(appConfig.appThemeInt).also {
        currentSpec = it
        specState.value = it
    }

    /** Même valeur, observable par Compose (les réglages changent de couleur en direct). */
    val specState = androidx.compose.runtime.mutableStateOf<ThemeSpec?>(null)

    /** Cadre lumineux de la barre du haut pour les thèmes animés (aucune taille modifiée). */
    fun styleBar(activity: Activity) {
        val spec = currentSpec
        // Indicateur de page (bas de l'écran) : couleur du thème au lieu du cyan d'origine.
        activity.findViewById<me.relex.circleindicator.CircleIndicator3>(R.id.indicator)
            ?.tintIndicator(spec?.accent ?: ContextCompat.getColor(activity, R.color.accent))
        val bar = activity.findViewById<android.view.View>(R.id.toolbar) ?: return
        bar.background = if (spec == null) null
            else ThemeBarDrawable(spec, activity.resources.displayMetrics.density)
    }

    fun phoneImage(spec: ThemeSpec): Int = when (spec) {
        ThemeSpec.Carbon -> R.drawable.theme_bg_carbon
        ThemeSpec.Fire -> R.drawable.theme_bg_fire
        ThemeSpec.Ice -> R.drawable.theme_bg_ice
        ThemeSpec.Inferno -> R.drawable.theme_bg_inferno
        ThemeSpec.Batman -> R.drawable.theme_bg_batman
        ThemeSpec.Gold -> R.drawable.theme_bg_gold
        ThemeSpec.Toxic -> R.drawable.theme_bg_toxic
        ThemeSpec.Synthwave -> R.drawable.theme_bg_synthwave
        ThemeSpec.Thunder -> R.drawable.theme_bg_thunder
        ThemeSpec.Abyss -> R.drawable.theme_bg_abyss
        ThemeSpec.Chrome -> R.drawable.theme_bg_chrome
        ThemeSpec.Sunset -> R.drawable.theme_bg_sunset
        ThemeSpec.McWheeler -> R.drawable.theme_bg_mcwheeler
    }

    /** Pose le fond du thème choisi (appelé à la création et quand le thème change). */
    fun install(activity: Activity) {
        val window = activity.window ?: return
        val previous = currentSpec
        val spec = refreshSpec()
        if (previous != spec) {
            styleBar(activity)
            listeners.toList().forEach { it() }
        }
        val current = window.decorView.background as? AnimatedThemeBackground
        if (spec == null) {
            if (current != null) {
                current.stop()
                window.setBackgroundDrawable(ContextCompat.getDrawable(activity, R.drawable.background))
            }
            return
        }
        if (current?.spec == spec) return
        current?.stop()
        val bg = AnimatedThemeBackground(activity.resources, phoneImage(spec), spec, forWatch = false)
        bg.setAnimationEnabled(AnimatedThemeBackground.shouldAnimate(activity))
        window.setBackgroundDrawable(bg)
        bg.start()
    }

    /** Premier plan : relance l'animation (sauf économiseur de batterie / animations coupées). */
    fun resume(activity: Activity) {
        val bg = activity.window?.decorView?.background as? AnimatedThemeBackground ?: return
        bg.setAnimationEnabled(AnimatedThemeBackground.shouldAnimate(activity))
        bg.start()
    }

    /** Arrière-plan ou écran éteint : plus aucune image redessinée. */
    fun pause(activity: Activity) {
        (activity.window?.decorView?.background as? AnimatedThemeBackground)?.stop()
    }
}
