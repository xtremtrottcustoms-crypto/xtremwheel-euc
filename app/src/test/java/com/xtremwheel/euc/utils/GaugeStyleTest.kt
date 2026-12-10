package com.xtremwheel.euc.utils

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GaugeStyleTest {
    @Test
    fun `chaque valeur enregistree retrouve son style`() {
        GaugeStyle.entries.forEach { assertThat(GaugeStyle.fromInt(it.value)).isEqualTo(it) }
    }

    @Test
    fun `valeur inconnue retombe sur le rond d'origine`() {
        assertThat(GaugeStyle.fromInt(-1)).isEqualTo(GaugeStyle.Round)
        assertThat(GaugeStyle.fromInt(99)).isEqualTo(GaugeStyle.Round)
    }

    @Test
    fun `valeurs uniques et rond par defaut a zero`() {
        assertThat(GaugeStyle.entries.map { it.value }).containsNoDuplicates()
        assertThat(GaugeStyle.Round.value).isEqualTo(0)
    }
}
