package com.xtremwheel.euc.voice

import com.google.common.truth.Truth.assertThat
import com.xtremwheel.euc.voice.VoiceKeywords.Command
import org.junit.Test

class VoiceKeywordsTest {

    private val defaults = mapOf(
        Command.LIMITER to VoiceKeywords.parse("bride, brider, bridage, débride, débrider"),
        Command.LIGHT to VoiceKeywords.parse("phare, lumière, lampe"),
        Command.HORN to VoiceKeywords.parse("klaxon, klaxonne, bip"),
    )

    private fun match(vararg spoken: String) = VoiceKeywords.match(spoken.toList(), defaults)

    @Test
    fun `normalisation retire accents, majuscules et ponctuation`() {
        assertThat(VoiceKeywords.normalize("  Bridé !  LUMIÈRE,  ok ")).isEqualTo("bride lumiere ok")
        assertThat(VoiceKeywords.normalize(null)).isEmpty()
    }

    @Test
    fun `parse accepte virgules, points-virgules et ignore les doublons`() {
        assertThat(VoiceKeywords.parse("Phare ; phare,, Lumière ")).containsExactly("phare", "lumiere").inOrder()
        assertThat(VoiceKeywords.parse("")).isEmpty()
    }

    @Test
    fun `mots-cles simples`() {
        assertThat(match("phare")).isEqualTo(Command.LIGHT)
        assertThat(match("Klaxon")).isEqualTo(Command.HORN)
        assertThat(match("bride")).isEqualTo(Command.LIMITER)
    }

    @Test
    fun `mot-cle dans une phrase et formes derivees`() {
        assertThat(match("allume la lumière s'il te plaît")).isEqualTo(Command.LIGHT)
        assertThat(match("on va brider la roue")).isEqualTo(Command.LIMITER)
        assertThat(match("bridé")).isEqualTo(Command.LIMITER)
        assertThat(match("débride")).isEqualTo(Command.LIMITER)
    }

    @Test
    fun `une lettre d'ecart toleree sur les mots longs`() {
        assertThat(match("claxon")).isEqualTo(Command.HORN)
        assertThat(match("lumiere")).isEqualTo(Command.LIGHT)
    }

    @Test
    fun `pas de faux positif sur des mots courts ou proches`() {
        assertThat(match("bonjour tout le monde")).isNull()
        assertThat(match("bipède")).isNull()   // « bip » trop court pour les formes dérivées
        assertThat(match("lame")).isNull()
        assertThat(match("")).isNull()
    }

    @Test
    fun `la premiere commande prononcee l'emporte`() {
        assertThat(match("phare puis klaxon")).isEqualTo(Command.LIGHT)
        assertThat(match("klaxon puis phare")).isEqualTo(Command.HORN)
    }

    @Test
    fun `hypotheses suivantes utilisees si la premiere ne contient rien`() {
        assertThat(match("fare", "phare")).isEqualTo(Command.LIGHT)
    }

    @Test
    fun `mots-cles personnalises a plusieurs mots`() {
        val custom = mapOf(Command.LIGHT to VoiceKeywords.parse("allume phare"), Command.HORN to listOf<String>())
        assertThat(VoiceKeywords.match(listOf("Allume le phare"), custom)).isNull()
        assertThat(VoiceKeywords.match(listOf("allume phare maintenant"), custom)).isEqualTo(Command.LIGHT)
    }
}
