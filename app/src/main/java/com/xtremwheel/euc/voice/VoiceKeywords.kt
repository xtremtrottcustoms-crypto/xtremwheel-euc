package com.xtremwheel.euc.voice

import java.text.Normalizer

/**
 * Correspondance souple entre le texte reconnu et les mots-clés réglés par l'utilisateur
 * (Xtremwheel EUC). Code pur, sans Android : testé dans VoiceKeywordsTest.
 *
 * - Normalisation : minuscules, accents retirés, ponctuation remplacée par des espaces,
 *   espaces multiples réduits (« Bridé ! » -> « bride »).
 * - Un mot-clé peut contenir plusieurs mots (« coupe phare »).
 * - Souplesse : un mot prononcé correspond s'il est identique, s'il commence par le mot-clé
 *   (« bride » reconnaît « brider », « bridage ») ou, pour les mots de 6 lettres et plus, s'il
 *   ne diffère que d'une lettre (« claxon » pour « klaxon »).
 * - Si plusieurs actions correspondent, la première prononcée l'emporte.
 */
object VoiceKeywords {

    enum class Command { LIMITER, LIGHT, HORN }

    private val combiningMarks = "\\p{Mn}+".toRegex()
    private val nonAlnum = "[^a-z0-9]+".toRegex()

    fun normalize(text: String?): String {
        if (text.isNullOrBlank()) return ""
        val noAccents = combiningMarks.replace(Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD), "")
        return nonAlnum.replace(noAccents, " ").trim()
    }

    /** « bride, Brider ;  bridage » -> [bride, brider, bridage] (sans doublons ni vides). */
    fun parse(raw: String?): List<String> =
        raw.orEmpty().split(',', ';', '\n')
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .distinct()

    /**
     * Cherche la commande prononcée dans les hypothèses du moteur (la plus probable en premier).
     * @return la commande trouvée, ou null.
     */
    fun match(hypotheses: List<String>, keywords: Map<Command, List<String>>): Command? {
        for (hypothesis in hypotheses) {
            val words = normalize(hypothesis).split(' ').filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            var best: Command? = null
            var bestIndex = Int.MAX_VALUE
            for ((command, list) in keywords) {
                for (keyword in list) {
                    val index = indexOf(words, keyword)
                    if (index in 0 until bestIndex) {
                        best = command
                        bestIndex = index
                    }
                }
            }
            if (best != null) return best
        }
        return null
    }

    /** Position (en mots) du mot-clé dans la phrase, ou -1. */
    internal fun indexOf(words: List<String>, keyword: String): Int {
        val kw = keyword.split(' ').filter { it.isNotEmpty() }
        if (kw.isEmpty() || kw.size > words.size) return -1
        for (start in 0..words.size - kw.size) {
            if (kw.indices.all { wordMatches(words[start + it], kw[it]) }) return start
        }
        return -1
    }

    internal fun wordMatches(spoken: String, keyword: String): Boolean {
        if (spoken == keyword) return true
        // Formes dérivées : « bride » -> « brider », « bridage » (mots-clés d'au moins 4 lettres).
        if (keyword.length >= 4 && spoken.startsWith(keyword)) return true
        // Une lettre de différence pour les mots assez longs (erreurs du moteur).
        if (keyword.length >= 6 && kotlin.math.abs(spoken.length - keyword.length) <= 1) {
            return distanceAtMostOne(spoken, keyword)
        }
        return false
    }

    private fun distanceAtMostOne(a: String, b: String): Boolean {
        if (a.length == b.length) return a.indices.count { a[it] != b[it] } <= 1
        val (long, short) = if (a.length > b.length) a to b else b to a
        var i = 0
        var j = 0
        var skipped = false
        while (i < long.length && j < short.length) {
            if (long[i] == short[j]) {
                i++; j++
            } else {
                if (skipped) return false
                skipped = true
                i++
            }
        }
        return true
    }
}
