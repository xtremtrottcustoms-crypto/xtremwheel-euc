package com.xtremwheel.euc.utils

import androidx.annotation.StringRes
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R

/**
 * Style des cadres autour des blocs de données et de la barre du haut
 * (*Paramètres › Application › Style des cadres*).
 *
 * Tous les styles prennent les couleurs du thème animé choisi (dessin dans `theme/ThemeSkin`) ;
 * les icônes des blocs (drapeau à damier, éclair…) sont conservées dans tous les styles.
 * Le thème d'origine n'a pas de cadres : le réglage ne le change pas.
 *
 * Les valeurs sont enregistrées dans les préférences : ne pas les changer.
 */
enum class FrameStyle(val value: Int, @StringRes val label: Int) {
    /** Cadre d'origine des thèmes animés : coins coupés, bord lumineux, rayures. */
    Neon(0, R.string.frame_style_neon),
    /** Aucun cadre : texte avec ombre douce, le fond du thème reste visible. */
    None(1, R.string.frame_style_none),
    /** Coins arrondis, voile clair, liseré d'accent en haut. */
    Glass(2, R.string.frame_style_glass),
    /** Seulement les 4 coins, style viseur. */
    Corners(3, R.string.frame_style_corners),
    /** Trait d'accent côté bord de l'écran, fond en fondu. */
    SideBar(4, R.string.frame_style_side_bar),
    /** Forme pilule, bord en dégradé du thème. */
    Capsule(5, R.string.frame_style_capsule),
    /** Cadre acier brossé avec vis, écran sombre. */
    Metal(6, R.string.frame_style_metal);

    companion object {
        fun fromInt(value: Int) = entries.firstOrNull { it.value == value } ?: Neon

        /** Style enregistré (Néon si la configuration n'est pas disponible). */
        fun current(): FrameStyle = try {
            fromInt(org.koin.java.KoinJavaComponent.get<AppConfig>(AppConfig::class.java).frameStyleInt)
        } catch (e: Exception) {
            Neon
        }
    }
}
