package com.xtremwheel.euc.utils

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class FrameStyleTest {
    @Test
    fun `chaque valeur enregistree retrouve son style`() {
        FrameStyle.entries.forEach { assertThat(FrameStyle.fromInt(it.value)).isEqualTo(it) }
    }

    @Test
    fun `valeur inconnue retombe sur le neon d'origine`() {
        assertThat(FrameStyle.fromInt(-1)).isEqualTo(FrameStyle.Neon)
        assertThat(FrameStyle.fromInt(99)).isEqualTo(FrameStyle.Neon)
    }

    @Test
    fun `sept styles, valeurs uniques, neon par defaut a zero`() {
        assertThat(FrameStyle.entries).hasSize(7)
        assertThat(FrameStyle.entries.map { it.value }).containsNoDuplicates()
        assertThat(FrameStyle.Neon.value).isEqualTo(0)
    }
}
