package com.xtremwheel.euc.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.appcompat.app.AppCompatDelegate
import com.xtremwheel.euc.theme.ThemeBackgrounds
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import com.xtremwheel.euc.voice.VoiceCommands
import com.xtremwheel.euc.weather.WeatherService
import com.xtremwheel.euc.utils.NotificationUtil
import com.xtremwheel.euc.utils.FrameStyle
import com.xtremwheel.euc.utils.GaugeStyle
import com.xtremwheel.euc.utils.ThemeEnum
import com.xtremwheel.euc.utils.ThemeIconEnum
import org.koin.compose.koinInject

/**
 * Paramètres généraux (allégés) : connexion, actions tactiles, système.
 * Affichage → [displayScreen], voix et sons → [voiceScreen], montre → [watchScreen].
 */
@Composable
fun applicationScreen(appConfig: AppConfig = koinInject()) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
    ) {
        var restartRequiredAlert by remember { mutableStateOf(false) }
        if (restartRequiredAlert) {
            AlertDialog(
                onDismissRequest ={ restartRequiredAlert = false },
                title = { Text(stringResource(R.string.use_eng_alert_title)) },
                text = { Text(stringResource(R.string.use_eng_alert_description)) },
                confirmButton = {
                    Button(onClick = { restartRequiredAlert = false }) {
                        Text(stringResource(android.R.string.ok))
                    }
                },
            )
        }

        group(name = stringResource(R.string.connection_category_title)) {
            switchPref(
                name = stringResource(R.string.show_unknown_devices_title),
                desc = stringResource(R.string.show_unknown_devices_description),
                default = appConfig.showUnknownDevices,
            ) {
                appConfig.showUnknownDevices = it
            }

            switchPref(
                name = stringResource(R.string.use_reconnect_title),
                desc = stringResource(R.string.use_reconnect_description),
                default = appConfig.useReconnect,
                showDiv = false,
            ) {
                appConfig.useReconnect = it
            }
        }

        // Actions tactiles de l'écran principal (téléphone + montre Wear OS).
        // Remplace l'ancien interrupteur « Bip au toucher simple » (repris comme valeur par défaut).
        group(
            name = stringResource(R.string.tap_actions_category),
        ) {
            val tapEntries = mapOf(
                "none" to stringResource(R.string.tap_action_none),
                "limiter" to stringResource(R.string.tap_action_limiter),
                "light" to stringResource(R.string.tap_action_light),
                "horn" to stringResource(R.string.tap_action_horn),
                "voice" to stringResource(R.string.tap_action_voice),
            )
            list(
                name = stringResource(R.string.tap_action_single_title),
                desc = stringResource(R.string.tap_action_single_description),
                entries = tapEntries,
                defaultKey = appConfig.tapSingleAction,
            ) {
                appConfig.tapSingleAction = it.first
            }
            list(
                name = stringResource(R.string.tap_action_double_title),
                desc = stringResource(R.string.tap_action_double_description),
                entries = tapEntries,
                defaultKey = appConfig.tapDoubleAction,
            ) {
                appConfig.tapDoubleAction = it.first
            }
            list(
                name = stringResource(R.string.tap_action_long_title),
                desc = stringResource(R.string.tap_action_long_description),
                entries = tapEntries,
                defaultKey = appConfig.tapLongAction,
                showDiv = false,
            ) {
                appConfig.tapLongAction = it.first
            }
        }

        group(name = stringResource(R.string.system_category_title)) {
            switchPref(
                name = stringResource(R.string.use_detect_battery_optimization_title),
                default = appConfig.detectBatteryOptimization,
            ) {
                appConfig.detectBatteryOptimization = it
            }

        }
    }
}

/** Affichage : thème, unités, vue principale, écran, météo, compteur, pages. */
@Composable
fun displayScreen(
    appConfig: AppConfig = koinInject(),
    notifications: NotificationUtil = koinInject()) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
    ) {
        group(name = stringResource(R.string.general_settings_category_title)) {
            // Thème : appliqué tout de suite (fond animé) et envoyé à la montre, sans redémarrage.
            val themeContext = LocalContext.current
            list(
                name = stringResource(R.string.app_theme_title),
                desc = stringResource(R.string.app_theme_description),
                entries = ThemeEnum.entries.associate { it.value.toString() to stringResource(it.label) },
                defaultKey = appConfig.appThemeInt.toString()
            ) {
                appConfig.appThemeInt = it.first.toInt()
                var ctx: Context? = themeContext
                while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
                (ctx as? Activity)?.let { activity -> ThemeBackgrounds.install(activity) }
            }

            // Style du compteur : redessiné au retour sur l'écran principal, couleurs du thème.
            list(
                name = stringResource(R.string.gauge_style_title),
                desc = stringResource(R.string.gauge_style_description),
                entries = GaugeStyle.entries.associate { it.value.toString() to stringResource(it.label) },
                defaultKey = appConfig.gaugeStyleInt.toString()
            ) {
                appConfig.gaugeStyleInt = it.first.toInt()
            }

            // Style des cadres (blocs de données + barre du haut), couleurs du thème.
            list(
                name = stringResource(R.string.frame_style_title),
                desc = stringResource(R.string.frame_style_description),
                entries = FrameStyle.entries.associate { it.value.toString() to stringResource(it.label) },
                defaultKey = appConfig.frameStyleInt.toString()
            ) {
                appConfig.frameStyleInt = it.first.toInt()
                var ctx: Context? = themeContext
                while (ctx is ContextWrapper && ctx !is Activity) ctx = ctx.baseContext
                (ctx as? Activity)?.let { activity -> ThemeBackgrounds.styleBar(activity) }
            }

            list(
                name = stringResource(R.string.day_night_theme_title),
                entries = mapOf(
                    AppCompatDelegate.MODE_NIGHT_UNSPECIFIED.toString() to stringResource(R.string.day_night_theme_as_system),
                    AppCompatDelegate.MODE_NIGHT_NO.toString() to stringResource(R.string.day_night_theme_day),
                    AppCompatDelegate.MODE_NIGHT_YES.toString() to stringResource(R.string.day_night_theme_night),
                ),
                defaultKey = appConfig.dayNightThemeMode.toString(),
                showDiv = false,
            ) {
                appConfig.dayNightThemeMode = it.first.toInt()
            }
        }

        group(name = stringResource(R.string.measurement_systems_category_title)) {

            switchPref(
                name = stringResource(R.string.use_mph_title),
                desc = stringResource(R.string.use_mph_description),
                default = appConfig.useMph
            ) {
                appConfig.useMph = it
            }

            switchPref(
                name = stringResource(R.string.use_fahrenheit_title),
                desc = stringResource(R.string.use_fahrenheit_description),
                default = appConfig.useFahrenheit,
            ) {
                appConfig.useFahrenheit = it
            }

            switchPref(
                name = stringResource(R.string.use_better_percents_title),
                desc = stringResource(R.string.use_better_percents_description),
                default = appConfig.useBetterPercents
            ) {
                appConfig.useBetterPercents = it
            }

            var customPercents by remember { mutableStateOf(appConfig.customPercents) }
            switchPref(
                name = stringResource(R.string.custom_percents_title),
                desc = stringResource(R.string.custom_percents_description),
                default = appConfig.customPercents,
                showDiv = customPercents,
            ) {
                appConfig.customPercents = it
                customPercents = it
            }
            AnimatedVisibility(visible = customPercents) {
                sliderPref(
                    name = stringResource(R.string.cell_voltage_tiltback_title),
                    desc = stringResource(R.string.cell_voltage_tiltback_description),
                    position = appConfig.cellVoltageTiltback / 100f,
                    min = 2.5f,
                    max = 4f,
                    unit = R.string.volt,
                    format = "%.2f",
                    showDiv = false,
                ) {
                    appConfig.cellVoltageTiltback = (it * 100).toInt()
                    // currentRecomposeScope.invalidate()
                }
            }
        }

        group(name = stringResource(R.string.main_view_category)) {

            multiList(
                name = stringResource(R.string.view_blocks_title),
                desc = stringResource(R.string.view_blocks_description),
                themeIcon = ThemeIconEnum.SettingsBlocks,
                entries = mapOf(
                    // TODO: use enum as key instead of localized string resources
                    stringResource(R.string.pwm) to stringResource(R.string.pwm),
                    stringResource(R.string.max_pwm) to stringResource(R.string.max_pwm),
                    stringResource(R.string.voltage) to stringResource(R.string.voltage),
                    stringResource(R.string.battery) to stringResource(R.string.battery),
                    stringResource(R.string.top_speed) to stringResource(R.string.top_speed),
                    stringResource(R.string.average_riding_speed) to stringResource(R.string.average_riding_speed),
                    stringResource(R.string.average_speed) to stringResource(R.string.average_speed),
                    stringResource(R.string.riding_time) to stringResource(R.string.riding_time),
                    stringResource(R.string.ride_time) to stringResource(R.string.ride_time),
                    stringResource(R.string.current) to stringResource(R.string.current),
                    stringResource(R.string.maxcurrent) to stringResource(R.string.maxcurrent),
                    stringResource(R.string.phase_current) to stringResource(R.string.phase_current),
                    stringResource(R.string.maxphasecurrent) to stringResource(R.string.maxphasecurrent),
                    stringResource(R.string.power) to stringResource(R.string.power),
                    stringResource(R.string.maxpower) to stringResource(R.string.maxpower),
                    stringResource(R.string.temperature) to stringResource(R.string.temperature),
                    stringResource(R.string.temperature2) to stringResource(R.string.temperature2),
                    stringResource(R.string.maxtemperature) to stringResource(R.string.maxtemperature),
                    stringResource(R.string.distance) to stringResource(R.string.distance),
                    stringResource(R.string.total) to stringResource(R.string.total),
                    stringResource(R.string.wheel_distance) to stringResource(R.string.wheel_distance),
                    stringResource(R.string.remaining_distance) to stringResource(R.string.remaining_distance),
                    stringResource(R.string.battery_per_km) to stringResource(R.string.battery_per_km),
                    stringResource(R.string.consumption) to stringResource(R.string.consumption),
                    stringResource(R.string.avg_cell_volt) to stringResource(R.string.avg_cell_volt),
                    stringResource(R.string.user_distance) to stringResource(R.string.user_distance),
                    stringResource(R.string.speed) to stringResource(R.string.speed),
                ),
                defaultKeys = appConfig.viewBlocks.toList(),
                useSort = true,
            ) {
                appConfig.viewBlocks = it.toTypedArray()
            }
            var usePipMode by remember { mutableStateOf(appConfig.usePipMode) }

            switchPref(
                name = stringResource(R.string.use_pip_mode_title),
                desc = stringResource(R.string.use_pip_mode_description),
                default = appConfig.usePipMode,
            ) {
                appConfig.usePipMode = it
                usePipMode = it
            }
            AnimatedVisibility(visible = usePipMode) {
                list(
                    name = stringResource(R.string.pip_block_title),
                    entries = mapOf(
                        "0" to stringResource(R.string.speed),
                        "1" to stringResource(R.string.consumption),
                    ),
                    defaultKey = appConfig.pipBlock,
                ) {
                    appConfig.pipBlock = it.first
                }
            }

            multiList(
                name = stringResource(R.string.notification_buttons_title),
                desc = stringResource(R.string.notification_buttons_description),
                themeIcon = ThemeIconEnum.SettingsNotification,
                entries = mapOf(
                    stringResource(R.string.icon_connection) to stringResource(R.string.icon_connection),
                    stringResource(R.string.icon_logging) to stringResource(R.string.icon_logging),
                    stringResource(R.string.icon_watch) to stringResource(R.string.icon_watch),
                    stringResource(R.string.icon_beep) to stringResource(R.string.icon_beep),
                    stringResource(R.string.icon_light) to stringResource(R.string.icon_light),
                    stringResource(R.string.icon_miband) to stringResource(R.string.icon_miband),
                ),
                defaultKeys = appConfig.notificationButtons.toList()
            ) {
                appConfig.notificationButtons = it.toTypedArray()
                notifications.update()
            }

            multiList(
                name = stringResource(R.string.main_menu_buttons_title),
                entries = mapOf(
                    "watch" to stringResource(R.string.start_pebble_service),
                    "miband" to stringResource(R.string.miband_desc),
                    "reset" to stringResource(R.string.reset_max_values_title),
                ),
                keyIcons = mapOf(
                    "watch" to R.drawable.ic_action_watch_white,
                    "miband" to R.drawable.ic_mi_med,
                    "reset" to R.drawable.ic_action_reset,
                ),
                defaultKeys = appConfig.mainMenuButtons.toList()
            ) {
                appConfig.mainMenuButtons = it.toTypedArray()
            }

            switchPref(
                name = stringResource(R.string.show_clock_title),
                default = appConfig.showClock,
            ) {
                appConfig.showClock = it
            }

            // Écran allumé (téléphone utilisé comme seul écran) — voir utils/ScreenKeeper.kt.
            list(
                name = stringResource(R.string.screen_keep_on_title),
                desc = stringResource(R.string.screen_keep_on_description),
                entries = linkedMapOf(
                    "system" to stringResource(R.string.screen_keep_on_system),
                    "session" to stringResource(R.string.screen_keep_on_session),
                    "always" to stringResource(R.string.screen_keep_on_always),
                    "5" to stringResource(R.string.screen_keep_on_minutes, 5),
                    "10" to stringResource(R.string.screen_keep_on_minutes, 10),
                    "30" to stringResource(R.string.screen_keep_on_minutes, 30),
                ),
                defaultKey = appConfig.screenKeepOn,
            ) { appConfig.screenKeepOn = it.first }
            switchPref(
                name = stringResource(R.string.show_when_locked_title),
                desc = stringResource(R.string.show_when_locked_description),
                default = appConfig.showWhenLocked,
            ) { appConfig.showWhenLocked = it }

            // Météo en direct : affichage + requêtes réseau uniquement si activée.
            val weatherContext = LocalContext.current
            var weatherEnabled by remember { mutableStateOf(appConfig.showWeather) }
            switchPref(
                name = stringResource(R.string.show_weather_title),
                desc = stringResource(R.string.show_weather_description),
                default = weatherEnabled,
                showDiv = weatherEnabled,
            ) {
                appConfig.showWeather = it
                weatherEnabled = it
                if (it) {
                    WeatherService.start(weatherContext)
                    WeatherService.refreshNow(weatherContext)
                } else {
                    WeatherService.stop()
                }
            }
            AnimatedVisibility(weatherEnabled) {
                clickablePref(
                    name = stringResource(R.string.weather_refresh_title),
                    desc = stringResource(R.string.weather_refresh_description),
                    showArrowIcon = false,
                    showDiv = false,
                ) {
                    WeatherService.refreshNow(weatherContext)
                }
            }
        }

        group(name = stringResource(R.string.dashboard_speedial_category_title)) {
            var valueOnDial by remember { mutableStateOf(appConfig.valueOnDial) }
            list(
                name = stringResource(R.string.value_on_dial_title),
                desc = stringResource(R.string.value_on_dial_description),
                entries = mapOf(
                    "0" to stringResource(R.string.speed),
                    "1" to stringResource(R.string.current),
                    "2" to stringResource(R.string.pwm),
                    "3" to stringResource(R.string.phase_current),
                ),
                defaultKey = valueOnDial,
            ) {
                valueOnDial = it.first
                appConfig.valueOnDial = valueOnDial
                if (valueOnDial == "2")
                    appConfig.maxSpeed = 100
            }

            val pwmDial = (valueOnDial == "2")
            AnimatedVisibility(visible = !pwmDial) {
                sliderPref(
                    name = stringResource(R.string.max_speed_dial_title),
                    desc = stringResource(R.string.max_speed_dial_description),
                    min = 10f,
                    max = 400f,
                    position = appConfig.maxSpeed.toFloat(),
                ) {
                    appConfig.maxSpeed = it.toInt()
                }
            }

            var shortPwm by remember { mutableStateOf(appConfig.useShortPwm) }
            switchPref(
                name = stringResource(R.string.use_short_pwm_title),
                desc = stringResource(R.string.use_short_pwm_description),
                default = shortPwm,
                showDiv = (shortPwm || pwmDial),
            ) {
                shortPwm = it
                appConfig.useShortPwm = shortPwm
                if (!shortPwm)
                    appConfig.swapSpeedPwm = false
            }

            AnimatedVisibility(visible = shortPwm) {
                switchPref(
                    name = stringResource(R.string.swap_speedpwm_title),
                    desc = stringResource(R.string.swap_speedpwm_description),
                    default = appConfig.swapSpeedPwm,
                ) {
                    appConfig.swapSpeedPwm = it
                }
            }

            var colorPwmStart by remember { mutableStateOf(appConfig.colorPwmStart.toFloat()) }
            var colorPwmEnd by remember { mutableStateOf(appConfig.colorPwmEnd.toFloat()) }
            AnimatedVisibility(visible = (shortPwm || pwmDial)) {
                sliderPref(
                    name = stringResource(R.string.color_pwm_start_title),
                    desc = stringResource(R.string.color_pwm_start_description),
                    min = 0f,
                    max = 100f,
                    position = colorPwmStart,
                    showDiv = false,
                    unit = R.string.persent,
                ) {
                    colorPwmStart = it

                    if (colorPwmStart > colorPwmEnd) {
                        colorPwmEnd = colorPwmStart
                    }

                    appConfig.colorPwmStart = colorPwmStart.toInt()
                    appConfig.colorPwmEnd = colorPwmEnd.toInt()
                }
            }

            AnimatedVisibility(visible = (shortPwm || pwmDial)) {
                sliderPref(
                    name = stringResource(R.string.color_pwm_end_title),
                    desc = stringResource(R.string.color_pwm_end_description),
                    min = 0f,
                    max = 100f,
                    position = colorPwmEnd,
                    showDiv = false,
                    unit = R.string.persent,
                ) {
                    colorPwmEnd = it

                    if (colorPwmEnd < colorPwmStart) {
                        colorPwmStart = colorPwmEnd
                    }

                    appConfig.colorPwmStart = colorPwmStart.toInt()
                    appConfig.colorPwmEnd = colorPwmEnd.toInt()
                }
            }
        }

        group(name = stringResource(R.string.dashboard_pages_category_title)) {
            switchPref(
                name = stringResource(R.string.show_page_graph_title),
                default = appConfig.pageGraph,
            ) {
                appConfig.pageGraph = it
            }

            switchPref(
                name = stringResource(R.string.show_page_events_title),
                desc = stringResource(R.string.show_page_events_description),
                themeIcon = ThemeIconEnum.SettingsPageEvents,
                default = appConfig.pageEvents,
            ) {
                appConfig.pageEvents = it
            }

            switchPref(
                name = stringResource(R.string.show_page_trips_title),
                themeIcon = ThemeIconEnum.SettingsPageTrips,
                default = appConfig.pageTrips,
                showDiv = false,
            ) {
                appConfig.pageTrips = it
            }
        }

    }
}

/** Voix et sons : micro et sortie audio, commandes et réponses vocales, voix, sons, bips. */
@Composable
fun voiceScreen(appConfig: AppConfig = koinInject()) {
    Column(
        modifier = Modifier
            .verticalScroll(rememberScrollState())
    ) {
        // Oreillette / intercom : sortie du son et micro de l'assistant (voir voice/AudioRoute.kt).
        group(
            name = stringResource(R.string.audio_route_category),
        ) {
            val routeContext = LocalContext.current
            val device = remember { com.xtremwheel.euc.voice.AudioRoute.headsetName(routeContext) }
            list(
                name = stringResource(R.string.audio_output_title),
                desc = if (device != null) stringResource(R.string.audio_output_description_connected, device)
                    else stringResource(R.string.audio_output_description),
                entries = mapOf(
                    "auto" to stringResource(R.string.audio_output_auto),
                    "bt_call" to stringResource(R.string.audio_output_bt_call),
                    "speaker" to stringResource(R.string.audio_output_speaker),
                ),
                defaultKey = appConfig.audioOutput,
            ) { appConfig.audioOutput = it.first }
            list(
                name = stringResource(R.string.voice_mic_title),
                desc = stringResource(R.string.voice_mic_description),
                entries = mapOf(
                    "auto" to stringResource(R.string.voice_mic_auto),
                    "watch" to stringResource(R.string.voice_mic_watch),
                    "phone" to stringResource(R.string.voice_mic_phone),
                    "headset" to stringResource(R.string.voice_mic_headset),
                ),
                defaultKey = appConfig.voiceMic,
                showDiv = false,
            ) {
                appConfig.voiceMic = it.first
                VoiceCommands.onWatchStateChanged(routeContext)
            }
        }

        // Commandes vocales : bridage 25 km/h, phare, klaxon (voir voice/VoiceCommands.kt).
        group(
            name = stringResource(R.string.voice_category),
        ) {
            val voiceContext = LocalContext.current
            val continuousState = remember { mutableStateOf(appConfig.voiceContinuous) }
            var pendingTest by remember { mutableStateOf(false) }
            val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    if (pendingTest) VoiceCommands.listenOnce(voiceContext)
                    VoiceCommands.sync(voiceContext, fromForeground = true)
                } else if (continuousState.value) {
                    continuousState.value = false
                    appConfig.voiceContinuous = false
                    android.widget.Toast.makeText(
                        voiceContext, R.string.voice_permission_needed, android.widget.Toast.LENGTH_LONG
                    ).show()
                }
                pendingTest = false
            }
            switchPref(
                name = stringResource(R.string.voice_continuous_title),
                desc = stringResource(R.string.voice_continuous_description),
                defaultState = continuousState,
            ) {
                appConfig.voiceContinuous = it
                if (it && !VoiceCommands.hasPermission(voiceContext)) {
                    micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                } else {
                    if (it && !VoiceCommands.isAvailable(voiceContext)) {
                        android.widget.Toast.makeText(
                            voiceContext, R.string.voice_unavailable, android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                    VoiceCommands.sync(voiceContext, fromForeground = true)
                }
            }
            // L'appui long sur le micro (barre du haut) change ces deux réglages : on suit les préférences.
            val appOpenState = remember { mutableStateOf(appConfig.voiceContinuousAppOpen) }
            DisposableEffect(Unit) {
                val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(voiceContext)
                val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    when (key) {
                        "voice_continuous" -> continuousState.value = appConfig.voiceContinuous
                        "voice_continuous_app_open" -> appOpenState.value = appConfig.voiceContinuousAppOpen
                    }
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
            }
            AnimatedVisibility(continuousState.value) {
                switchPref(
                    name = stringResource(R.string.voice_continuous_app_open_title),
                    desc = stringResource(R.string.voice_continuous_app_open_description),
                    defaultState = appOpenState,
                ) {
                    appConfig.voiceContinuousAppOpen = it
                    VoiceCommands.sync(voiceContext, fromForeground = true)
                }
            }
            switchPref(
                name = stringResource(R.string.voice_mic_button_title),
                desc = stringResource(R.string.voice_mic_button_description),
                default = appConfig.voiceMicButton,
            ) { appConfig.voiceMicButton = it }
            val hint = stringResource(R.string.voice_keywords_hint)
            textPref(
                name = stringResource(R.string.voice_keywords_limiter_title),
                hint = hint,
                default = appConfig.voiceKeywordsLimiter,
            ) { appConfig.voiceKeywordsLimiter = it }
            textPref(
                name = stringResource(R.string.voice_keywords_light_title),
                hint = hint,
                default = appConfig.voiceKeywordsLight,
            ) { appConfig.voiceKeywordsLight = it }
            textPref(
                name = stringResource(R.string.voice_keywords_horn_title),
                hint = hint,
                default = appConfig.voiceKeywordsHorn,
            ) { appConfig.voiceKeywordsHorn = it }
            clickablePref(
                name = stringResource(R.string.voice_test_title),
                desc = stringResource(R.string.voice_test_description),
                showArrowIcon = false,
                showDiv = false,
            ) {
                if (VoiceCommands.hasPermission(voiceContext)) {
                    VoiceCommands.listenOnce(voiceContext)
                } else {
                    pendingTest = true
                    micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                }
            }
        }

        // Questions vocales locales + réponses parlées (voir voice/VoiceQueries.kt, VoiceSpeaker.kt).
        group(
            name = stringResource(R.string.voice_answers_category),
        ) {
            val speakContext = LocalContext.current
            switchPref(
                name = stringResource(R.string.voice_queries_title),
                desc = stringResource(R.string.voice_queries_description),
                default = appConfig.voiceQueriesEnabled,
            ) { appConfig.voiceQueriesEnabled = it }
            // Conversation avec l'assistant (voice/VoiceChat.kt) : nom, prénom, remarques.
            var chatOn by remember { mutableStateOf(appConfig.voiceChatEnabled) }
            switchPref(
                name = stringResource(R.string.voice_chat_title),
                desc = stringResource(R.string.voice_chat_description),
                default = appConfig.voiceChatEnabled,
            ) {
                appConfig.voiceChatEnabled = it
                chatOn = it
            }
            AnimatedVisibility(chatOn) {
                Column {
                    textPref(
                        name = stringResource(R.string.voice_assistant_name_title),
                        hint = stringResource(R.string.voice_assistant_name_hint),
                        default = appConfig.voiceAssistantName,
                    ) { appConfig.voiceAssistantName = it.trim().ifEmpty { "X" } }
                    textPref(
                        name = stringResource(R.string.voice_rider_name_title),
                        hint = stringResource(R.string.voice_rider_name_hint),
                        default = appConfig.voiceRiderName,
                    ) { appConfig.voiceRiderName = it.trim() }
                    list(
                        name = stringResource(R.string.voice_chat_tone_title),
                        desc = stringResource(R.string.voice_chat_tone_description),
                        entries = mapOf(
                            "auto" to stringResource(R.string.voice_chat_tone_auto),
                            "pote" to stringResource(R.string.voice_chat_tone_pote),
                            "sobre" to stringResource(R.string.voice_chat_tone_sobre),
                        ),
                        defaultKey = appConfig.voiceChatTone,
                    ) { appConfig.voiceChatTone = it.first }
                    switchPref(
                        name = stringResource(R.string.voice_chat_proactive_title),
                        desc = stringResource(R.string.voice_chat_proactive_description),
                        default = appConfig.voiceChatProactive,
                    ) { appConfig.voiceChatProactive = it }
                }
            }
            switchPref(
                name = stringResource(R.string.voice_welcome_title),
                desc = stringResource(R.string.voice_welcome_description),
                default = appConfig.voiceWelcome,
            ) { appConfig.voiceWelcome = it }
            var ttsOn by remember { mutableStateOf(appConfig.ttsEnabled) }
            switchPref(
                name = stringResource(R.string.tts_enabled_title),
                desc = stringResource(R.string.tts_enabled_description),
                default = appConfig.ttsEnabled,
            ) {
                appConfig.ttsEnabled = it
                ttsOn = it
                if (!it) com.xtremwheel.euc.voice.VoiceSpeaker.stop()
            }
            AnimatedVisibility(ttsOn) {
                Column {
                    // ---- Choix de la voix (voix installées sur le téléphone, sans réseau)
                    var voices by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
                    var refreshOnReturn by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) {
                        com.xtremwheel.euc.voice.VoiceSpeaker.listVoices(speakContext) { voices = it }
                    }
                    @Suppress("DEPRECATION")
                    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
                    DisposableEffect(lifecycleOwner) {
                        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME && refreshOnReturn) {
                                refreshOnReturn = false
                                com.xtremwheel.euc.voice.VoiceSpeaker.listVoices(speakContext, refresh = true) { voices = it }
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                    }
                    val autoLabel = stringResource(R.string.tts_voice_auto)
                    key(voices) {
                        list(
                            name = stringResource(R.string.tts_voice_title),
                            desc = stringResource(
                                if (voices.isEmpty()) R.string.tts_voice_description_none
                                else R.string.tts_voice_description
                            ),
                            // Clé « auto » à l'écran (une clé vide masquerait la valeur), "" dans la préférence.
                            entries = linkedMapOf("auto" to autoLabel) + voices,
                            defaultKey = appConfig.ttsVoice.takeIf { v -> voices.any { it.first == v } } ?: "auto",
                        ) {
                            appConfig.ttsVoice = if (it.first == "auto") com.xtremwheel.euc.voice.VoiceStyle.AUTO else it.first
                        }
                    }
                    // ---- Style préréglé (raccourci hauteur + débit)
                    var presetVersion by remember { mutableIntStateOf(0) }
                    val currentPreset = com.xtremwheel.euc.voice.VoiceStyle.Preset.matching(
                        appConfig.ttsPitch, appConfig.ttsSpeechRate
                    )
                    key(presetVersion) {
                        list(
                            name = stringResource(R.string.tts_preset_title),
                            desc = stringResource(R.string.tts_preset_description),
                            entries = linkedMapOf(
                                "normal" to stringResource(R.string.tts_preset_normal),
                                "grave" to stringResource(R.string.tts_preset_grave),
                                "robot" to stringResource(R.string.tts_preset_robot),
                                "custom" to stringResource(R.string.tts_preset_custom),
                            ),
                            defaultKey = currentPreset?.key ?: "custom",
                        ) { sel ->
                            com.xtremwheel.euc.voice.VoiceStyle.Preset.fromKey(sel.first)?.let { p ->
                                appConfig.ttsPitch = p.pitch
                                appConfig.ttsSpeechRate = p.rate
                            }
                            presetVersion++
                        }
                        sliderPref(
                            name = stringResource(R.string.tts_pitch_title),
                            desc = stringResource(R.string.tts_pitch_description),
                            position = appConfig.ttsPitch,
                            min = com.xtremwheel.euc.voice.VoiceStyle.MIN_PITCH,
                            max = com.xtremwheel.euc.voice.VoiceStyle.MAX_PITCH,
                            format = "%.2f",
                        ) {
                            appConfig.ttsPitch = it
                            presetVersion++
                        }
                        sliderPref(
                            name = stringResource(R.string.tts_rate_title),
                            desc = stringResource(R.string.tts_rate_description),
                            position = appConfig.ttsSpeechRate,
                            min = com.xtremwheel.euc.voice.VoiceSpeaker.MIN_RATE,
                            max = com.xtremwheel.euc.voice.VoiceSpeaker.MAX_RATE,
                            format = "%.1f",
                        ) {
                            appConfig.ttsSpeechRate = it
                            presetVersion++
                        }
                    }
                    clickablePref(
                        name = stringResource(R.string.tts_listen_title),
                        desc = stringResource(R.string.tts_listen_description),
                        showArrowIcon = false,
                    ) {
                        com.xtremwheel.euc.voice.VoiceSpeaker.retry()
                        com.xtremwheel.euc.voice.VoiceSpeaker.say(
                            speakContext,
                            com.xtremwheel.euc.voice.VoiceChat.forSpeech(
                                com.xtremwheel.euc.voice.VoiceStyle.sample(appConfig.voiceAssistantName)
                            )
                        )
                    }
                    clickablePref(
                        name = stringResource(R.string.tts_install_title),
                        desc = stringResource(R.string.tts_install_description),
                    ) {
                        refreshOnReturn = true
                        openTtsSettings(speakContext)
                    }
                    sliderPref(
                        name = stringResource(R.string.tts_volume_title),
                        desc = stringResource(R.string.tts_volume_description),
                        position = appConfig.ttsVolume,
                        min = 10f,
                        max = 100f,
                        unit = R.string.persent,
                    ) { appConfig.ttsVolume = it }
                    list(
                        name = stringResource(R.string.tts_output_title),
                        desc = stringResource(R.string.tts_output_description),
                        entries = mapOf(
                            "media" to stringResource(R.string.tts_output_media),
                            "guidance" to stringResource(R.string.tts_output_guidance),
                            "alarm" to stringResource(R.string.tts_output_alarm),
                        ),
                        defaultKey = appConfig.ttsOutput,
                    ) { appConfig.ttsOutput = it.first }
                    sliderPref(
                        name = stringResource(R.string.tts_boost_title),
                        desc = stringResource(R.string.tts_boost_description),
                        position = appConfig.ttsBoostDb,
                        min = 0f,
                        max = com.xtremwheel.euc.voice.VoiceSpeaker.MAX_BOOST_DB,
                        unit = R.string.db_unit,
                    ) { appConfig.ttsBoostDb = it }
                    switchPref(
                        name = stringResource(R.string.tts_mute_continuous_title),
                        desc = stringResource(R.string.tts_mute_continuous_description),
                        default = appConfig.ttsMuteContinuous,
                    ) { appConfig.ttsMuteContinuous = it }
                }
            }
            clickablePref(
                name = stringResource(R.string.tts_test_title),
                desc = stringResource(R.string.tts_test_description),
                showArrowIcon = false,
                showDiv = false,
            ) {
                com.xtremwheel.euc.voice.VoiceSpeaker.retry()
                com.xtremwheel.euc.voice.VoiceSpeaker.say(
                    speakContext,
                    com.xtremwheel.euc.voice.VoiceQueries.answer(
                        com.xtremwheel.euc.voice.VoiceQueries.Query.BATTERY,
                        com.xtremwheel.euc.voice.VoiceData.snapshot(speakContext)
                    ) + " " + com.xtremwheel.euc.voice.VoiceQueries.answer(
                        com.xtremwheel.euc.voice.VoiceQueries.Query.WEATHER,
                        com.xtremwheel.euc.voice.VoiceData.snapshot(speakContext)
                    )
                )
            }
        }

        group(name = stringResource(R.string.audio_category_title)) {
            switchPref(
                name = stringResource(R.string.connection_sound_title),
                desc = stringResource(R.string.connection_sound_description),
                themeIcon = ThemeIconEnum.SettingsConnectionSound,
                default = appConfig.connectionSound,
            ) {
                appConfig.connectionSound = it
            }

            sliderPref(
                name = stringResource(R.string.no_connection_sound_title),
                desc = stringResource(R.string.no_connection_sound_description),
                min = 0f,
                max = 60f,
                unit = R.string.sec,
                position = appConfig.noConnectionSound.toFloat(),
                showSwitch = true,
                disableSwitchAtMin = true,
            ) {
                appConfig.noConnectionSound = it.toInt()
            }

            switchPref(
                name = stringResource(R.string.use_stop_music_title),
                desc = stringResource(R.string.use_stop_music_description),
                themeIcon = ThemeIconEnum.SettingsAutoMute,
                default = appConfig.useStopMusic,
                showDiv = false,
            ) {
                appConfig.useStopMusic = it
            }
        }

        group(
            name = stringResource(R.string.beep_category),
        ) {
            switchPref(
                name = stringResource(R.string.beep_on_volume_up_title),
                desc = stringResource(R.string.beep_on_volume_up_description),
                default = appConfig.useBeepOnVolumeUp,
            ) {
                appConfig.useBeepOnVolumeUp = it
            }

            var beepByWheel by remember { mutableStateOf(appConfig.beepByWheel) }
            switchPref(
                name = stringResource(R.string.beep_by_wheel_title),
                desc = stringResource(R.string.beep_by_wheel_description),
                default = appConfig.beepByWheel,
            ) {
                appConfig.beepByWheel = it
                beepByWheel = it
            }

            var useCustomBeep by remember { mutableStateOf(appConfig.useCustomBeep) }
            AnimatedVisibility(!beepByWheel) {
                // var showBeepDialog by remember { mutableStateOf(false) }
                Column {
                    switchPref(
                        name = stringResource(R.string.use_custom_beep_title),
                        default = appConfig.useCustomBeep,
                        showDiv = false,
                    ) {
                        appConfig.useCustomBeep = it
                        useCustomBeep = it
                    }

                    AnimatedVisibility (useCustomBeep) {
                        var ringtone by remember { mutableStateOf(appConfig.beepFile) }
                        Column {
                            alarmsList(
                                name = stringResource(R.string.custom_beep_title),
                                default = ringtone,
                            ) {
                                appConfig.beepFile = it.second
                                ringtone = it.second
                            }
                            sliderPref(
                                name = stringResource(R.string.beep_time_limit_title),
                                min = 0.5f,
                                max = 20f,
                                unit = R.string.sec,
                                position = appConfig.customBeepTimeLimit,
                                format = "%.1f",
                                showDiv = false,
                            ) {
                                appConfig.customBeepTimeLimit = it
                            }
                        }
                    }
                }
            }
        }

    }
}

/** Préférences montre › Wear OS : réglages de la montre venus des Paramètres généraux. */
@Composable
fun watchWearPrefs(appConfig: AppConfig) {
    val routeContext = LocalContext.current
    switchPref(
        name = stringResource(R.string.auto_watch_title),
        desc = stringResource(R.string.auto_watch_description),
        themeIcon = ThemeIconEnum.SettingsWatch,
        default = appConfig.autoWatch,
    ) {
        appConfig.autoWatch = it
    }
    switchPref(
        name = stringResource(R.string.wear_keep_active_title),
        desc = stringResource(R.string.wear_keep_active_description),
        default = appConfig.wearKeepActive,
    ) {
        appConfig.wearKeepActive = it
    }
    // Micro direct / écoute continue / haut-parleur de la montre (companion/WatchLink.kt).
    val link = com.xtremwheel.euc.companion.WatchLink
    val yes = stringResource(R.string.watch_status_available)
    val no = stringResource(R.string.watch_status_absent)
    val watchState = when {
        link.sender == null -> stringResource(R.string.watch_status_disconnected)
        !link.capsKnown -> stringResource(R.string.watch_status_old)
        !link.watchOpen -> stringResource(R.string.watch_status_closed)
        else -> null
    }
    list(
        name = stringResource(R.string.voice_watch_mode_title),
        desc = stringResource(R.string.voice_watch_mode_description) + "\n" + (watchState
            ?: stringResource(R.string.watch_status_direct,
                if (link.directAvailable) yes else no,
                stringResource(if (link.micGranted) R.string.watch_status_granted else R.string.watch_status_not_granted))),
        entries = linkedMapOf(
            "auto" to stringResource(R.string.voice_watch_mode_auto),
            "direct" to stringResource(R.string.voice_watch_mode_direct),
            "google" to stringResource(R.string.voice_watch_mode_google),
        ),
        defaultKey = appConfig.voiceWatchMode,
    ) {
        appConfig.voiceWatchMode = it.first
        VoiceCommands.onWatchStateChanged(routeContext)
    }
    list(
        name = stringResource(R.string.voice_output_title),
        desc = stringResource(R.string.voice_output_description) + "\n" + (watchState
            ?: stringResource(R.string.watch_status_speaker, if (link.speaker) yes else no)),
        entries = linkedMapOf(
            "phone" to stringResource(R.string.voice_output_phone),
            "watch" to stringResource(R.string.voice_output_watch),
            "auto" to stringResource(R.string.voice_output_auto),
        ),
        defaultKey = appConfig.voiceOutput,
        showDiv = false,
    ) { appConfig.voiceOutput = it.first }
}


/**
 * Ouvre l'écran Android « Synthèse vocale » (choix du moteur, téléchargement de voix gratuites).
 * Repli : installation des données vocales, puis réglages généraux.
 */
private fun openTtsSettings(context: Context) {
    val intents = listOf(
        android.content.Intent("com.android.settings.TTS_SETTINGS"),
        android.content.Intent(android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
        android.content.Intent(android.provider.Settings.ACTION_SETTINGS),
    )
    for (intent in intents) {
        try {
            intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (_: Exception) {
        }
    }
}
