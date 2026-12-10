package com.xtremwheel.euc

import android.app.Application
import android.content.res.Configuration
import com.xtremwheel.euc.di.*
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import timber.log.Timber

class XtremwheelApp : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@XtremwheelApp)
            modules(listOf(settingModule, notificationsModule, volumeKeyModule, dbModule))
        }
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree(), FileLoggingTree(applicationContext))
        }
        WheelData.initiate()
        syncWatchTheme()

        // YandexMetrica.
//        if (BuildConfig.metrica_api.isNotEmpty()) {
//            val config = YandexMetricaConfig
//                .newConfigBuilder(BuildConfig.metrica_api)
//                .withLocationTracking(false)
//                .withStatisticsSending(AppConfig.yandexMetricaAccepted)
//                .build()
//            YandexMetrica.activate(applicationContext, config)
//        }
    }

    /**
     * Thème et pages de la montre envoyés au démarrage et à chaque changement, que le bouton
     * montre soit activé ou non (la montre les relit à son ouverture).
     */
    private val watchPrefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == getString(R.string.app_theme) || key == getString(R.string.gauge_style) ||
            key == com.xtremwheel.euc.shared.Constants.wearPages) pushWatchPages()
    }

    private fun syncWatchTheme() {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
            .registerOnSharedPreferenceChangeListener(watchPrefsListener)
        pushWatchPages()
    }

    private fun pushWatchPages() {
        try {
            com.xtremwheel.euc.companion.WearOs.pushPages(this, org.koin.java.KoinJavaComponent.get(AppConfig::class.java))
        } catch (e: Exception) {
            Timber.w(e, "[wear] synchro du thème")
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        LocaleManager.setLocale(this)
    }
}