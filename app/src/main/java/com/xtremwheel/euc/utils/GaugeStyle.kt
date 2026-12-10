package com.xtremwheel.euc.utils

import androidx.annotation.StringRes
import com.xtremwheel.euc.R

/**
 * Styles du compteur de l'écran principal (*Paramètres › Application › Style du compteur*).
 *
 * Tous les styles prennent automatiquement les couleurs du thème choisi (thème d'origine ou
 * thème animé, voir `theme/ThemeSkin`). Seul le dessin du cadran change : blocs d'infos, fonds,
 * alertes et données restent identiques.
 *
 * - [Round] : arc 270° d'origine (vitesse + anneau intérieur batterie / température).
 * - [Digital] : pas d'arc, chiffre géant + barre de PWM.
 * - [DualRing] : arc de vitesse + anneau intérieur de PWM.
 * - [Led] : gros segments couleur du thème, puis orange et rouge près du maximum.
 *
 * La valeur est aussi envoyée à la montre (Constants.wearOsGaugeStyleData, même dessin dans
 * wearos/views/MainView.kt) : ne pas changer les valeurs.
 */
enum class GaugeStyle(val value: Int, @StringRes val label: Int) {
    Round(0, R.string.gauge_style_round),
    Digital(1, R.string.gauge_style_digital),
    DualRing(2, R.string.gauge_style_dual_ring),
    Led(3, R.string.gauge_style_led);

    companion object {
        fun fromInt(value: Int) = entries.firstOrNull { it.value == value } ?: Round
    }
}
