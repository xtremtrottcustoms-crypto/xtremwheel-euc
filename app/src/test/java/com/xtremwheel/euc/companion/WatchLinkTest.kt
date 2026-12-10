package com.xtremwheel.euc.companion

import com.google.common.truth.Truth.assertThat
import com.xtremwheel.euc.utils.ScreenKeeper
import org.junit.Test

class WatchLinkTest {

    @Test
    fun `annonce de la montre lue`() {
        assertThat(WatchLink.parseCaps("voice_caps|1|0|1")).containsExactly(true, false, true).inOrder()
        assertThat(WatchLink.parseCaps("voice_caps|0|1")).isNull()
        assertThat(WatchLink.parseCaps("autre|1|1|1")).isNull()
    }

    @Test
    fun `micro selon le reglage, ecouteurs et intercom`() {
        val r = com.xtremwheel.euc.voice.AudioRoute
        assertThat(r.watchMicFor("watch", headset = true)).isTrue()
        assertThat(r.watchMicFor("auto", false)).isTrue()
        assertThat(r.watchMicFor("auto", true)).isFalse()
        assertThat(r.watchMicFor("headset", false)).isFalse()
        assertThat(r.watchMicFor("phone", false)).isFalse()
        assertThat(r.useHeadsetMic("headset", btMic = true)).isTrue()
        assertThat(r.useHeadsetMic("auto", true)).isTrue()
        assertThat(r.useHeadsetMic("watch", true)).isTrue()
        assertThat(r.useHeadsetMic("phone", true)).isFalse()
        assertThat(r.useHeadsetMic("headset", false)).isFalse()
    }

    @Test
    fun `code d'erreur de la montre`() {
        assertThat(WatchLink.errorCode("error:13")).isEqualTo(13)
        assertThat(WatchLink.errorCode("error:0")).isNull()
        assertThat(WatchLink.errorCode("error")).isNull()
        assertThat(WatchLink.errorCode("closed")).isNull()
        assertThat(WatchLink.errorCode(null)).isNull()
    }

    @Test
    fun `ecoute continue par la montre seulement si tout est pret`() {
        assertThat(WatchLink.loopAllowed("watch", "auto", reachable = true, direct = true, blocked = false)).isTrue()
        assertThat(WatchLink.loopAllowed("watch", "direct", true, true, false)).isTrue()
        assertThat(WatchLink.loopAllowed("watch", "google", true, true, false)).isFalse()
        assertThat(WatchLink.loopAllowed("auto", "auto", true, true, false)).isFalse()
        assertThat(WatchLink.loopAllowed("phone", "auto", true, true, false)).isFalse()
        assertThat(WatchLink.loopAllowed("watch", "auto", false, true, false)).isFalse()
        assertThat(WatchLink.loopAllowed("watch", "auto", true, false, false)).isFalse()
        assertThat(WatchLink.loopAllowed("watch", "auto", true, true, true)).isFalse()
    }

    @Test
    fun `voix sur la montre, intercom prioritaire en automatique`() {
        assertThat(WatchLink.speakerAllowed("phone", watchReady = true, bluetoothHeadset = false)).isFalse()
        assertThat(WatchLink.speakerAllowed("watch", true, true)).isTrue()
        assertThat(WatchLink.speakerAllowed("watch", false, false)).isFalse()
        assertThat(WatchLink.speakerAllowed("auto", true, false)).isTrue()
        assertThat(WatchLink.speakerAllowed("auto", true, true)).isFalse()
    }

    @Test
    fun `duree d'un wav`() {
        val header = ByteArray(44)
        val byteRate = 44_100 // 22,05 kHz, 16 bits, mono
        header[28] = (byteRate and 0xFF).toByte()
        header[29] = ((byteRate shr 8) and 0xFF).toByte()
        header[30] = ((byteRate shr 16) and 0xFF).toByte()
        assertThat(WatchLink.wavDurationMs(header, 44L + 88_200)).isEqualTo(2000L)
        assertThat(WatchLink.wavDurationMs(ByteArray(10), 1000)).isEqualTo(0L)
    }

    @Test
    fun `ecran allume selon le reglage`() {
        assertThat(ScreenKeeper.keepOn("system", connected = true, idleMs = 0)).isFalse()
        assertThat(ScreenKeeper.keepOn("session", true, 0)).isTrue()
        assertThat(ScreenKeeper.keepOn("session", false, 0)).isFalse()
        assertThat(ScreenKeeper.keepOn("always", false, 99_999_999)).isTrue()
        assertThat(ScreenKeeper.keepOn("5", false, 4 * 60_000L)).isTrue()
        assertThat(ScreenKeeper.keepOn("5", false, 5 * 60_000L)).isFalse()
        assertThat(ScreenKeeper.minutes("30")).isEqualTo(30)
        assertThat(ScreenKeeper.minutes("always")).isNull()
    }
}
