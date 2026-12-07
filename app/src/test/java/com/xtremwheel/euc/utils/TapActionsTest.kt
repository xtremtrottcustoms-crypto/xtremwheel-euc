package com.xtremwheel.euc.utils

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.WheelData
import io.mockk.*
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest

class TapActionsTest : KoinTest {
    // Partagés : TapActions / SpeedLimiter sont des singletons qui gardent la première injection.
    companion object {
        private val appConfig = mockkClass(AppConfig::class, relaxed = true)
        private val notifications = mockk<NotificationUtil>(relaxed = true)
    }
    private val adapter = mockk<BaseAdapter>(relaxed = true)
    private val wd = mockk<WheelData>(relaxed = true)
    private val context = mockk<Context>(relaxed = true)

    @Before
    fun setUp() {
        startKoin {
            modules(module {
                single { appConfig }
                single { notifications }
            })
        }
        every { context.applicationContext } returns context
        every { context.getString(any()) } returns "msg"
        every { context.getString(any(), any()) } returns "msg"
        every { wd.isConnected } returns true
        every { wd.adapter } returns adapter
        every { wd.wheelType } returns Constants.WHEEL_TYPE.KINGSONG
        every { appConfig.lightMode } returns "1"
        mockkStatic(WheelData::class)
        every { WheelData.getInstance() } returns wd
        mockkObject(Alarms)
        every { Alarms.vibrate(any(), any()) } just Runs
        // playBeep est @JvmStatic : il faut aussi le mock statique.
        mockkObject(SomeUtil)
        mockkStatic(SomeUtil::class)
        every { SomeUtil.playBeep() } just Runs
    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    @Test
    fun `chaque geste lit son propre reglage`() {
        every { appConfig.tapSingleAction } returns "horn"
        every { appConfig.tapDoubleAction } returns "limiter"
        every { appConfig.tapLongAction } returns "light"
        assertThat(TapActions.actionFor(TapActions.Gesture.SINGLE)).isEqualTo(TapActions.Action.HORN)
        assertThat(TapActions.actionFor(TapActions.Gesture.DOUBLE)).isEqualTo(TapActions.Action.LIMITER)
        assertThat(TapActions.actionFor(TapActions.Gesture.LONG)).isEqualTo(TapActions.Action.LIGHT)
    }

    @Test
    fun `valeur inconnue equivaut a aucune action`() {
        every { appConfig.tapSingleAction } returns "n_importe_quoi"
        assertThat(TapActions.perform(context, TapActions.Gesture.SINGLE)).isNull()
    }

    @Test
    fun `aucune action ne fait rien`() {
        every { appConfig.tapLongAction } returns "none"
        assertThat(TapActions.perform(context, TapActions.Gesture.LONG)).isNull()
        verify(exactly = 0) { adapter.switchFlashlight() }
        verify(exactly = 0) { SomeUtil.playBeep() }
    }

    @Test
    fun `klaxon declenche le bip existant`() {
        every { appConfig.tapSingleAction } returns "horn"
        val outcome = TapActions.perform(context, TapActions.Gesture.SINGLE)
        assertThat(outcome?.success).isTrue()
        verify { SomeUtil.playBeep() }
    }

    @Test
    fun `phare envoie la commande de l'adaptateur`() {
        every { appConfig.tapDoubleAction } returns "light"
        val outcome = TapActions.perform(context, TapActions.Gesture.DOUBLE)
        assertThat(outcome?.success).isTrue()
        verify { adapter.switchFlashlight() }
    }

    @Test
    fun `phare roue deconnectee aucune commande`() {
        every { appConfig.tapDoubleAction } returns "light"
        every { wd.isConnected } returns false
        val outcome = TapActions.perform(context, TapActions.Gesture.DOUBLE)
        assertThat(outcome?.success).isFalse()
        verify(exactly = 0) { adapter.switchFlashlight() }
    }

    @Test
    fun `phare roue non compatible aucune commande`() {
        every { appConfig.tapDoubleAction } returns "light"
        every { wd.wheelType } returns Constants.WHEEL_TYPE.NINEBOT
        val outcome = TapActions.perform(context, TapActions.Gesture.DOUBLE)
        assertThat(outcome?.success).isFalse()
        verify(exactly = 0) { adapter.switchFlashlight() }
    }

    @Test
    fun `bridage passe par SpeedLimiter`() {
        every { appConfig.tapLongAction } returns "limiter"
        every { wd.isConnected } returns false
        val outcome = TapActions.perform(context, TapActions.Gesture.LONG)
        assertThat(outcome?.success).isFalse()
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
    }
}
