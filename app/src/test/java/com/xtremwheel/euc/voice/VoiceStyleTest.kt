package com.xtremwheel.euc.voice

import com.google.common.truth.Truth.assertThat
import com.xtremwheel.euc.voice.VoiceStyle.Preset
import com.xtremwheel.euc.voice.VoiceStyle.VoiceInfo
import org.junit.Test

class VoiceStyleTest {

    @Test
    fun `voix numerotees, France d'abord puis qualite`() {
        val labels = VoiceStyle.labels(
            listOf(
                VoiceInfo("fr-ca-x-caa-local", "CA", 400),
                VoiceInfo("fr-fr-x-frb-local", "FR", 300),
                VoiceInfo("fr-fr-x-fra-local", "FR", 400),
                VoiceInfo("fr-fr-x-fra-local", "FR", 400),
            )
        ) { if (it == "FR") "France" else "Canada" }
        assertThat(labels).containsExactly(
            "fr-fr-x-fra-local" to "Voix 1 (France)",
            "fr-fr-x-frb-local" to "Voix 2 (France)",
            "fr-ca-x-caa-local" to "Voix 3 (Canada)",
        ).inOrder()
    }

    @Test
    fun `pays inconnu sans parentheses`() {
        assertThat(VoiceStyle.labels(listOf(VoiceInfo("fr", "", 300))) { "" })
            .containsExactly("fr" to "Voix 1")
    }

    @Test
    fun `voix desinstallee - retour automatique`() {
        val installed = listOf("a", "b")
        assertThat(VoiceStyle.resolve("b", installed)).isEqualTo("b")
        assertThat(VoiceStyle.resolve("c", installed)).isNull()
        assertThat(VoiceStyle.resolve(VoiceStyle.AUTO, installed)).isNull()
        assertThat(VoiceStyle.resolve(null, installed)).isNull()
    }

    @Test
    fun `styles preregles`() {
        assertThat(Preset.matching(1f, 1f)).isEqualTo(Preset.NORMAL)
        assertThat(Preset.matching(0.75f, 0.95f)).isEqualTo(Preset.GRAVE)
        assertThat(Preset.matching(0.6f, 1.15f)).isEqualTo(Preset.ROBOT)
        assertThat(Preset.matching(0.9f, 1.3f)).isNull()
        assertThat(Preset.fromKey("custom")).isNull()
        Preset.entries.forEach {
            assertThat(it.pitch).isIn(com.google.common.collect.Range.closed(VoiceStyle.MIN_PITCH, VoiceStyle.MAX_PITCH))
            assertThat(it.rate).isIn(com.google.common.collect.Range.closed(VoiceSpeaker.MIN_RATE, VoiceSpeaker.MAX_RATE))
        }
    }

    @Test
    fun `hauteur bornee et phrase d'essai`() {
        assertThat(VoiceStyle.clampPitch(3f)).isEqualTo(VoiceStyle.MAX_PITCH)
        assertThat(VoiceStyle.clampPitch(0.1f)).isEqualTo(VoiceStyle.MIN_PITCH)
        assertThat(VoiceStyle.clampPitch(Float.NaN)).isEqualTo(1f)
        assertThat(VoiceStyle.sample("Jarvis")).isEqualTo("Salut, c'est Jarvis, prêt à rouler ?")
        assertThat(VoiceStyle.sample(" ")).contains("c'est X")
    }
}
