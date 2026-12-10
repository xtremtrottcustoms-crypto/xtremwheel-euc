package com.xtremwheel.euc.utils

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Relecture de la vitesse max après envoi du bridage (roue qui accepte ou refuse). */
class SpeedLimiterVerifyTest {
    @Test
    fun `vitesse relue egale ou proche de la demande acceptee`() {
        assertThat(SpeedLimiter.accepted(25, 25)).isTrue()
        assertThat(SpeedLimiter.accepted(24, 25)).isTrue()
        assertThat(SpeedLimiter.accepted(28, 25)).isTrue()
    }

    @Test
    fun `roue restee a sa vitesse normale refus`() {
        // Begode T4 Pro du 9 décembre 2026 : 25 envoyé, la roue renvoie toujours 55.
        assertThat(SpeedLimiter.accepted(55, 25)).isFalse()
        assertThat(SpeedLimiter.accepted(25, 55)).isFalse()
    }

    @Test
    fun `tilt-back coupe zero seulement si zero demande`() {
        assertThat(SpeedLimiter.accepted(0, 0)).isTrue()
        assertThat(SpeedLimiter.accepted(25, 0)).isFalse()
        assertThat(SpeedLimiter.accepted(0, 25)).isFalse()
    }
}
