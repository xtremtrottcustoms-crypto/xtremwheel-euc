package com.xtremwheel.euc.utils

import androidx.annotation.StringRes
import com.xtremwheel.euc.R

/**
 * Thèmes proposés dans *Paramètres › Application › Thème*.
 *
 * - [Original] : thème d'origine Xtremwheel EUC (inchangé).
 * - Les autres thèmes gardent le même style d'écran que le thème d'origine (aucun changement de
 *   mise en page) et ajoutent un fond animé, sur le téléphone et sur la montre
 *   (voir `theme/ThemeBackgroundDrawable`).
 *
 * La valeur 1 (ancien thème AJDM, supprimé) n'est plus utilisée : elle retombe sur [Original].
 * Les valeurs sont aussi envoyées à la montre (Constants.wearOsThemeData) : ne pas les changer.
 */
enum class ThemeEnum(val value: Int, @StringRes val label: Int) {
    Original(0, R.string.theme_original),
    Carbon(2, R.string.theme_carbon),
    Fire(3, R.string.theme_fire),
    Ice(4, R.string.theme_ice),
    Inferno(5, R.string.theme_inferno),
    Batman(6, R.string.theme_batman),
    Gold(7, R.string.theme_gold),
    Toxic(8, R.string.theme_toxic),
    Synthwave(9, R.string.theme_synthwave),
    Thunder(10, R.string.theme_thunder),
    Abyss(11, R.string.theme_abyss),
    Chrome(12, R.string.theme_chrome),
    Sunset(13, R.string.theme_sunset),
    McWheeler(15, R.string.theme_mcwheeler);

    companion object {
        fun fromInt(value: Int) = entries.firstOrNull { it.value == value } ?: Original
    }
}
