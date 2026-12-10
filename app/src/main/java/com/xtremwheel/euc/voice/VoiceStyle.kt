package com.xtremwheel.euc.voice

import kotlin.math.abs

/**
 * Choix de la voix de l'assistant (Xtremwheel EUC) — code pur, testé dans VoiceStyleTest.
 *
 * - Voix : « Automatique » (meilleure voix française installée, comportement d'origine) ou une
 *   voix précise du téléphone, numérotée « Voix 1, Voix 2… » (Android ne dit pas si elle est
 *   masculine ou féminine). Toujours des voix installées, sans réseau.
 * - Hauteur : de grave (0,5) à aiguë (1,6) ; 1 = normale.
 * - Styles préréglés : raccourcis qui règlent hauteur + débit d'un coup.
 */
object VoiceStyle {

    const val AUTO = ""
    const val MIN_PITCH = 0.5f
    const val MAX_PITCH = 1.6f

    /** Style préréglé : hauteur et débit. */
    enum class Preset(val key: String, val pitch: Float, val rate: Float) {
        NORMAL("normal", 1.0f, 1.0f),
        GRAVE("grave", 0.75f, 0.95f),
        ROBOT("robot", 0.6f, 1.15f);

        companion object {
            fun fromKey(key: String?): Preset? = entries.firstOrNull { it.key == key }

            /** Style correspondant aux réglages actuels, ou null (« Personnalisé »). */
            fun matching(pitch: Float, rate: Float): Preset? =
                entries.firstOrNull { abs(it.pitch - pitch) < 0.02f && abs(it.rate - rate) < 0.02f }
        }
    }

    /** Une voix installée sur le téléphone. */
    data class VoiceInfo(val name: String, val country: String, val quality: Int)

    /**
     * Ordre stable (France d'abord, puis qualité, puis nom) et libellés « Voix 1 (France) »…
     * @return paires (nom technique, libellé).
     */
    fun labels(voices: List<VoiceInfo>, countryName: (String) -> String = { it }): List<Pair<String, String>> =
        voices
            .distinctBy { it.name }
            .sortedWith(
                compareByDescending<VoiceInfo> { it.country.equals("FR", ignoreCase = true) }
                    .thenByDescending { it.quality }
                    .thenBy { it.name }
            )
            .mapIndexed { i, v ->
                val country = countryName(v.country).takeIf { it.isNotBlank() }
                v.name to (if (country != null) "Voix ${i + 1} ($country)" else "Voix ${i + 1}")
            }

    /** Voix à utiliser : celle choisie si elle est toujours installée, sinon automatique (null). */
    fun resolve(chosen: String?, installed: Collection<String>): String? =
        chosen?.takeIf { it.isNotBlank() && it in installed }

    fun clampPitch(p: Float): Float = if (p.isNaN()) 1f else p.coerceIn(MIN_PITCH, MAX_PITCH)

    /** Phrase du bouton « Écouter cette voix ». */
    fun sample(assistantName: String): String {
        val name = assistantName.trim().ifEmpty { "X" }
        return "Salut, c'est $name, prêt à rouler ?"
    }
}
