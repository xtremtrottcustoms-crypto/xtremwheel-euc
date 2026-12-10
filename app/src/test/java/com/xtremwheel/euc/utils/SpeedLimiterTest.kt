package com.xtremwheel.euc.utils

import android.content.Context
import android.content.SharedPreferences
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

class SpeedLimiterTest : KoinTest {
    // Partagés : SpeedLimiter est un singleton qui garde la première instance injectée.
    companion object {
        private val appConfig = mockkClass(AppConfig::class, relaxed = true)
        private val notifications = mockk<NotificationUtil>(relaxed = true)
        private var wheelMax = 0
    }
    private val adapter = mockk<BaseAdapter>(relaxed = true)
    private val wd = mockk<WheelData>(relaxed = true)
    private val prefs = FakePrefs()
    private val context = mockk<Context>(relaxed = true)

    @Before
    fun setUp() {
        wheelMax = 0
        startKoin {
            modules(module {
                single { appConfig }
                single { notifications }
            })
        }
        every { appConfig.wheelMaxSpeed } answers { wheelMax }
        every { appConfig.wheelMaxSpeed = any() } answers { wheelMax = firstArg() }
        every { context.applicationContext } returns context
        every { context.getSharedPreferences(any(), any()) } returns prefs
        every { wd.isConnected } returns true
        every { wd.adapter } returns adapter
        every { wd.mac } returns "AA:BB:CC:DD:EE:FF"
        every { wd.wheelType } returns Constants.WHEEL_TYPE.KINGSONG
        mockkStatic(WheelData::class)
        every { WheelData.getInstance() } returns wd
    }

    @After
    fun tearDown() {
        unmockkAll()
        stopKoin()
    }

    @Test
    fun `double tap active 25 puis restaure la vitesse d'origine`() {
        wheelMax = 45
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Activated(45))
        verify { adapter.updateMaxSpeed(25) }
        assertThat(SpeedLimiter.isActive(context)).isTrue()

        // La roue renvoie maintenant 25 : la valeur normale ne doit pas être écrasée.
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Restored(45))
        verify { adapter.updateMaxSpeed(45) }
        assertThat(SpeedLimiter.isActive(context)).isFalse()
        assertThat(wheelMax).isEqualTo(45)
    }

    @Test
    fun `roue restee a 25 apres perte de l'etat actif restaure quand meme`() {
        wheelMax = 50
        SpeedLimiter.toggle(context)
        prefs.edit().putBoolean("AA:BB:CC:DD:EE:FF_active", false).apply()
        wheelMax = 25
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Restored(50))
    }

    @Test
    fun `vitesse deja basse ne sauvegarde rien`() {
        wheelMax = 20
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.AlreadyLow(20))
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
        assertThat(SpeedLimiter.isActive(context)).isFalse()
    }

    @Test
    fun `roue deconnectee aucune commande`() {
        every { wd.isConnected } returns false
        wheelMax = 45
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.NotConnected)
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
    }

    @Test
    fun `roue non compatible`() {
        every { wd.wheelType } returns Constants.WHEEL_TYPE.VETERAN
        wheelMax = 45
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Unsupported)
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
    }

    @Test
    fun `vitesse modifiee a la main pendant le bridage repart d'un nouvel etat`() {
        wheelMax = 45
        SpeedLimiter.toggle(context)
        wheelMax = 40 // réglée manuellement dans les réglages roue
        SpeedLimiter.onManualChange(context)
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Activated(40))
    }

    @Test
    fun `roue renvoyant une valeur proche de 25 apres bridage restaure quand meme`() {
        wheelMax = 45
        SpeedLimiter.toggle(context)
        wheelMax = 26 // arrondi / mph / trame de réglages de la roue
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Restored(45))
        verify { adapter.updateMaxSpeed(45) }
    }

    @Test
    fun `roue renvoyant l'ancienne valeur apres bridage debride sans ecraser la sauvegarde`() {
        wheelMax = 45
        SpeedLimiter.toggle(context)
        wheelMax = 45 // la roue a renvoyé l'ancienne valeur avant d'appliquer 25
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Restored(45))
        assertThat(SpeedLimiter.isActive(context)).isFalse()
    }

    @Test
    fun `etat actif perdu et roue a 27 restaure la valeur sauvegardee`() {
        wheelMax = 50
        SpeedLimiter.toggle(context)
        prefs.edit().putBoolean("AA:BB:CC:DD:EE:FF_active", false).apply()
        wheelMax = 27
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Restored(50))
    }

    @Test
    fun `bridage au-dessus de 20 kmh mis en attente puis annule par un second geste`() {
        wheelMax = 45
        every { wd.speedDouble } returns 38.0
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Pending)
        assertThat(SpeedLimiter.isPending()).isTrue()
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
        assertThat(SpeedLimiter.isActive(context)).isFalse()
        assertThat(wheelMax).isEqualTo(45)

        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.PendingCancelled)
        assertThat(SpeedLimiter.isPending()).isFalse()
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
    }

    @Test
    fun `bridage en attente applique quand la roue ralentit`() {
        wheelMax = 45
        every { wd.speedDouble } returns 35.0
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Pending)
        assertThat(SpeedLimiter.checkPending()).isTrue() // toujours trop vite
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }

        every { wd.speedDouble } returns 16.0
        assertThat(SpeedLimiter.checkPending()).isFalse()
        verify { adapter.updateMaxSpeed(25) }
        assertThat(SpeedLimiter.isActive(context)).isTrue()
        assertThat(SpeedLimiter.isPending()).isFalse()
        // Débridage ensuite : la vitesse d'origine revient.
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Restored(45))
    }

    @Test
    fun `bridage en attente annule si la roue se deconnecte`() {
        wheelMax = 45
        every { wd.speedDouble } returns 35.0
        SpeedLimiter.toggle(context)
        every { wd.isConnected } returns false
        assertThat(SpeedLimiter.checkPending()).isFalse()
        assertThat(SpeedLimiter.isPending()).isFalse()
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
    }

    @Test
    fun `bridage immediat sous 20 kmh et debridage jamais differe`() {
        wheelMax = 45
        every { wd.speedDouble } returns 18.0
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Activated(45))
        // Débridage à pleine vitesse : immédiat (relever la limite est sans danger).
        every { wd.speedDouble } returns 40.0
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Restored(45))
        assertThat(SpeedLimiter.isPending()).isFalse()
    }

    @Test
    fun `vitesse negative en marche arriere prise en valeur absolue`() {
        wheelMax = 45
        every { wd.speedDouble } returns -30.0
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Pending)
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.PendingCancelled)
    }

    @Test
    fun `begode tilt-back desactive est sauvegarde et restaure`() {
        every { wd.wheelType } returns Constants.WHEEL_TYPE.GOTWAY
        wheelMax = 0
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Activated(0))
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Restored(0))
        verify { adapter.updateMaxSpeed(0) }
    }

    @Test
    fun `vitesse inconnue hors begode`() {
        wheelMax = 0
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.UnknownSpeed)
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
    }

    @Test
    fun `begode bridage attend l'arret complet de la roue`() {
        // T4 Pro : vitesse max ignorée tant que la roue tourne, prise à 0 km/h.
        every { wd.wheelType } returns Constants.WHEEL_TYPE.GOTWAY
        wheelMax = 55
        every { wd.speedDouble } returns 3.1
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Pending)
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
        every { wd.speedDouble } returns 2.0 // sous 20 km/h mais pas arrêtée : on attend encore
        assertThat(SpeedLimiter.checkPending()).isTrue()
        verify(exactly = 0) { adapter.updateMaxSpeed(any()) }
        every { wd.speedDouble } returns 0.0
        assertThat(SpeedLimiter.checkPending()).isFalse()
        verify { adapter.updateMaxSpeed(25) }
        assertThat(SpeedLimiter.isActive(context)).isTrue()
    }

    @Test
    fun `begode debridage attend aussi l'arret`() {
        every { wd.wheelType } returns Constants.WHEEL_TYPE.GOTWAY
        wheelMax = 55
        SpeedLimiter.toggle(context) // à l'arrêt : bridé
        every { wd.speedDouble } returns 15.0
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Pending)
        verify(exactly = 0) { adapter.updateMaxSpeed(55) }
        assertThat(SpeedLimiter.isActive(context)).isTrue()
        every { wd.speedDouble } returns 0.0
        assertThat(SpeedLimiter.checkPending()).isFalse()
        verify { adapter.updateMaxSpeed(55) }
        assertThat(SpeedLimiter.isActive(context)).isFalse()
    }

    @Test
    fun `kingsong garde le seuil de 20 kmh`() {
        wheelMax = 45
        every { wd.speedDouble } returns 3.1
        assertThat(SpeedLimiter.toggle(context)).isEqualTo(SpeedLimiter.Result.Activated(45))
    }

    /** SharedPreferences en mémoire pour les tests. */
    private class FakePrefs : SharedPreferences {
        val map = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String, defValue: String?) = map[key] as String? ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String, defValue: Int) = map[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long) = map[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float) = map[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = map[key] as Boolean? ?: defValue
        override fun contains(key: String) = map.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { map[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { map[key] = values }
            override fun putInt(key: String, value: Int) = apply { map[key] = value }
            override fun putLong(key: String, value: Long) = apply { map[key] = value }
            override fun putFloat(key: String, value: Float) = apply { map[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
            override fun remove(key: String) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun commit() = true
            override fun apply() {}
        }
    }
}
