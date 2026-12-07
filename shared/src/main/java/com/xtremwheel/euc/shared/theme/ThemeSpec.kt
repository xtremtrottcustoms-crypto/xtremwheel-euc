package com.xtremwheel.euc.shared.theme

/**
 * Description des thèmes à fond animé, commune au téléphone et à la montre.
 *
 * [id] = valeur de ThemeEnum côté téléphone, envoyée à la montre (Constants.wearOsThemeData).
 * Les positions sont relatives à l'image : x et y en fraction de la largeur / hauteur,
 * rayons en fraction de la largeur. Elles placent la lueur et le balayage sur l'anneau et l'X
 * dessinés dans chaque image.
 */
enum class ThemeSpec(
    val id: Int,
    val accent: Int,
    val accent2: Int,
    // Image téléphone (portrait)
    val phoneRingX: Float,
    val phoneRingY: Float,
    val phoneRingR: Float,
    val phoneEmblemY: Float,
    // Image montre (ronde, centrée)
    val watchRingR: Float,
    // Options d'animation (valeurs par défaut = comportement des premiers thèmes)
    /** Reflet tournant sur le téléphone (faux si l'image téléphone n'a pas d'anneau). */
    val phoneSweep: Boolean = true,
    /** Hauteur de la lueur sur la montre (fraction de l'image ; 0.5 = centre). */
    val watchEmblemY: Float = 0.5f,
    /** Taille de la lueur (1 = taille d'origine, plus petit = lueur plus concentrée). */
    val glowScale: Float = 1f,
    /** Petites braises qui montent lentement (léger : quelques cercles par image). */
    val embers: Boolean = false,
    /** Hauteur du centre de l'anneau sur la montre (fraction de l'image ; 0.5 = centre). */
    val watchRingY: Float = 0.5f,
) {
    Carbon(2, 0xFF19E6FF.toInt(), 0xFFFF5A1F.toInt(), 0.5f, 0.345f, 0.44f, 0.523f, 0.46f),
    Fire(3, 0xFFFF8A1A.toInt(), 0xFFFF8A1A.toInt(), 0.5f, 0.288f, 0.42f, 0.474f, 0.40f),
    Ice(4, 0xFF5FD3FF.toInt(), 0xFF5FD3FF.toInt(), 0.5f, 0.309f, 0.42f, 0.480f, 0.42f),
    Inferno(5, 0xFFFF2424.toInt(), 0xFFFF2424.toInt(), 0.5f, 0.367f, 0.46f, 0.538f, 0.44f),
    // Noir carbone et rouge : la lueur bat sur les yeux de l'emblème, le reflet suit les
    // graduations du cadran montre, et des braises rouges montent doucement.
    Batman(6, 0xFFE8101C.toInt(), 0xFFE8101C.toInt(), 0.5f, 0.235f, 0.42f, 0.233f, 0.51f,
        phoneSweep = false, watchEmblemY = 0.315f, glowScale = 0.55f, embers = true),
    // Noir carbone et or : lueur dorée sur l'emblème ailé (téléphone, pas d'anneau sur l'image) et
    // au centre du cadran montre, reflet sur le grand anneau doré de la montre, paillettes d'or.
    Gold(7, 0xFFE8B84A.toInt(), 0xFFE8B84A.toInt(), 0.5f, 0.115f, 0.42f, 0.115f, 0.36f,
        phoneSweep = false, glowScale = 0.4f, embers = true),
    // Série « fumée » : même image (anneau gradué, X métal sous l'anneau, fumée sur les bords)
    // recolorée. Anneau du téléphone comme Inferno ; sur la montre l'anneau est un peu au-dessus
    // du centre et l'X en bas du cadran.
    Toxic(8, 0xFF39FF14.toInt(), 0xFF39FF14.toInt(), 0.5f, 0.36f, 0.43f, 0.535f, 0.41f,
        watchEmblemY = 0.73f, glowScale = 0.8f, embers = true, watchRingY = 0.47f),
    Synthwave(9, 0xFFFF2BE6.toInt(), 0xFF8A3CFF.toInt(), 0.5f, 0.36f, 0.43f, 0.535f, 0.41f,
        watchEmblemY = 0.73f, glowScale = 0.8f, watchRingY = 0.47f),
    Thunder(10, 0xFFFFCC1A.toInt(), 0xFFFFCC1A.toInt(), 0.5f, 0.36f, 0.43f, 0.535f, 0.41f,
        watchEmblemY = 0.73f, glowScale = 0.8f, embers = true, watchRingY = 0.47f),
    Abyss(11, 0xFF00FFD5.toInt(), 0xFF1E6BFF.toInt(), 0.5f, 0.36f, 0.43f, 0.535f, 0.41f,
        watchEmblemY = 0.73f, glowScale = 0.8f, watchRingY = 0.47f),
    Chrome(12, 0xFFE6EEF8.toInt(), 0xFFE6EEF8.toInt(), 0.5f, 0.36f, 0.43f, 0.535f, 0.41f,
        watchEmblemY = 0.73f, glowScale = 0.8f, watchRingY = 0.47f),
    Sunset(13, 0xFFFF7A18.toInt(), 0xFFFF2D6F.toInt(), 0.5f, 0.36f, 0.43f, 0.535f, 0.41f,
        watchEmblemY = 0.73f, glowScale = 0.8f, embers = true, watchRingY = 0.47f),
    // MCWheeler (logo du groupe « MC Wheelers », images de l'utilisateur) : noir carbone et or
    // brossé. Téléphone : cadre sans anneau, lueur dorée sur le logo en haut. Montre : reflet sur
    // l'anneau doré, lueur sur le logo en haut du cadran, paillettes d'or.
    // (id 14 = ancien thème Blood retiré : ne pas le réutiliser.)
    McWheeler(15, 0xFFD9B66A.toInt(), 0xFFD9B66A.toInt(), 0.5f, 0.16f, 0.42f, 0.16f, 0.43f,
        phoneSweep = false, watchEmblemY = 0.25f, glowScale = 0.45f, embers = true);

    val dualColor: Boolean get() = accent != accent2

    companion object {
        /** null = thème d'origine (pas de fond animé). */
        fun fromId(id: Int): ThemeSpec? = entries.firstOrNull { it.id == id }
    }
}
