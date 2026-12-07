package com.xtremwheel.euc.utils

import com.google.common.truth.Truth.assertThat
import com.xtremwheel.euc.shared.theme.ThemeSpec
import org.junit.Test

class ThemeEnumTest {

    @Test
    fun `ancien theme AJDM et valeurs inconnues retombent sur le theme d'origine`() {
        assertThat(ThemeEnum.fromInt(1)).isEqualTo(ThemeEnum.Original)
        assertThat(ThemeEnum.fromInt(42)).isEqualTo(ThemeEnum.Original)
        assertThat(ThemeEnum.fromInt(0)).isEqualTo(ThemeEnum.Original)
    }

    @Test
    fun `chaque nouveau theme a un fond anime pour le telephone et la montre`() {
        assertThat(ThemeSpec.fromId(ThemeEnum.Original.value)).isNull()
        ThemeEnum.entries.filter { it != ThemeEnum.Original }.forEach {
            assertThat(ThemeSpec.fromId(it.value)).isNotNull()
        }
        assertThat(ThemeSpec.entries.map { it.id }.toSet())
            .isEqualTo(ThemeEnum.entries.filter { it != ThemeEnum.Original }.map { it.value }.toSet())
    }

    @Test
    fun `theme Batman garde sa valeur et ne change pas les premiers themes`() {
        assertThat(ThemeEnum.fromInt(6)).isEqualTo(ThemeEnum.Batman)
        assertThat(ThemeSpec.fromId(6)).isEqualTo(ThemeSpec.Batman)
        assertThat(ThemeSpec.Batman.embers).isTrue()
        assertThat(ThemeSpec.Batman.phoneSweep).isFalse()
        assertThat(ThemeEnum.fromInt(7)).isEqualTo(ThemeEnum.Gold)
        assertThat(ThemeSpec.fromId(7)).isEqualTo(ThemeSpec.Gold)
        listOf(ThemeSpec.Carbon, ThemeSpec.Fire, ThemeSpec.Ice, ThemeSpec.Inferno).forEach {
            assertThat(it.embers).isFalse()
            assertThat(it.phoneSweep).isTrue()
            assertThat(it.glowScale).isEqualTo(1f)
            assertThat(it.watchEmblemY).isEqualTo(0.5f)
            assertThat(it.watchRingY).isEqualTo(0.5f)
        }
    }

    @Test
    fun `serie fumee - valeurs 8 a 13 stables`() {
        val expected = listOf(
            8 to ThemeSpec.Toxic, 9 to ThemeSpec.Synthwave, 10 to ThemeSpec.Thunder, 11 to ThemeSpec.Abyss,
            12 to ThemeSpec.Chrome, 13 to ThemeSpec.Sunset,
        )
        // 14 (ancien thème Sang, retiré) retombe sur le thème d'origine.
        assertThat(ThemeEnum.fromInt(14)).isEqualTo(ThemeEnum.Original)
        assertThat(ThemeSpec.fromId(14)).isNull()
        expected.forEach { (id, spec) ->
            assertThat(ThemeSpec.fromId(id)).isEqualTo(spec)
            assertThat(ThemeEnum.fromInt(id).name).isEqualTo(spec.name)
            assertThat(spec.phoneSweep).isTrue()
            assertThat(spec.watchRingY).isLessThan(0.5f)
        }
        assertThat(ThemeSpec.Synthwave.dualColor).isTrue()
        assertThat(ThemeSpec.Abyss.dualColor).isTrue()
        assertThat(ThemeSpec.Sunset.dualColor).isTrue()
    }

    @Test
    fun `theme MCWheeler - valeur 15 stable, 14 reste libre`() {
        assertThat(ThemeEnum.fromInt(15)).isEqualTo(ThemeEnum.McWheeler)
        assertThat(ThemeSpec.fromId(15)).isEqualTo(ThemeSpec.McWheeler)
        assertThat(ThemeEnum.fromInt(14)).isEqualTo(ThemeEnum.Original)
        assertThat(ThemeSpec.McWheeler.phoneSweep).isFalse()
        assertThat(ThemeSpec.McWheeler.embers).isTrue()
        assertThat(ThemeSpec.McWheeler.dualColor).isFalse()
    }
}
