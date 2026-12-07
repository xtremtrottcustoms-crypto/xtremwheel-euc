package com.xtremwheel.euc.utils

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.core.content.res.ResourcesCompat
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

object ThemeManager: KoinComponent {

    private val appConfig: AppConfig by inject()
    private val original = HashMap<ThemeIconEnum, Int>()

    var theme = appConfig.appTheme

    fun getTypeface(context: Context): Typeface {
        val fontResId = R.font.prime
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            context.resources.getFont(fontResId)
        else
            ResourcesCompat.getFont(context, fontResId)!!
    }

    init {
        // notification
        // Logo X (Xtremwheel) à la place de l'ancienne roue : barre d'état (silhouette blanche) et
        // bouton de connexion (couleur = connecté ; blanc atténué dans NotificationUtil sinon).
        original[ThemeIconEnum.NotificationIcon] = R.drawable.ic_menu_x_white
        original[ThemeIconEnum.NotificationConnecting] = R.drawable.ic_menu_x_color
        original[ThemeIconEnum.NotificationConnected] = R.drawable.ic_menu_x_color
        original[ThemeIconEnum.NotificationDisconnected] = R.drawable.ic_menu_x_white
        original[ThemeIconEnum.NotificationLogOn] = R.drawable.ic_action_logging_orange
        original[ThemeIconEnum.NotificationLogOff] = R.drawable.ic_action_logging_grey
        original[ThemeIconEnum.NotificationWatchOn] = R.drawable.ic_action_watch_orange
        original[ThemeIconEnum.NotificationWatchOff] = R.drawable.ic_action_watch_grey
        original[ThemeIconEnum.NotificationHorn] = R.drawable.ic_horn_32_gray
        original[ThemeIconEnum.NotificationLight] = R.drawable.ic_sun_32_gray
        // menu
        original[ThemeIconEnum.MenuWatchOn] = R.drawable.ic_action_watch_orange
        original[ThemeIconEnum.MenuWatchOff] = R.drawable.ic_action_watch_white
        original[ThemeIconEnum.MenuMiBandAlarm] = R.drawable.ic_mi_alarm
        original[ThemeIconEnum.MenuMiBandMin] = R.drawable.ic_mi_min
        original[ThemeIconEnum.MenuMiBandMed] = R.drawable.ic_mi_med
        original[ThemeIconEnum.MenuMiBandMax] = R.drawable.ic_mi_max
        original[ThemeIconEnum.MenuLogOn] = R.drawable.ic_action_logging_orange
        original[ThemeIconEnum.MenuLogOff] = R.drawable.ic_action_logging_white
        // Bouton roue de la barre du haut : logo X Xtremwheel (couleur = roue connectée,
        // blanc = déconnectée, clignotant = recherche).
        original[ThemeIconEnum.MenuWheelOn] = R.drawable.ic_menu_x_color
        original[ThemeIconEnum.MenuWheelSearch] = R.drawable.anim_x_icon
        original[ThemeIconEnum.MenuWheelOff] = R.drawable.ic_menu_x_white
        original[ThemeIconEnum.MenuSettings] = R.drawable.ic_baseline_settings_24
        original[ThemeIconEnum.MenuBluetooth] = R.drawable.ic_action_bluetooth_searching_white
        // settings page
        original[ThemeIconEnum.SettingsSpeedometer] = R.drawable.ic_speedometer_white_24dp
        original[ThemeIconEnum.SettingsLog] = R.drawable.ic_show_chart_white_24dp
        original[ThemeIconEnum.SettingsWatch] = R.drawable.ic_baseline_watch_24
        original[ThemeIconEnum.SettingsBug] = R.drawable.ic_baseline_bug_report_24
        original[ThemeIconEnum.SettingsAbout] = R.drawable.ic_baseline_info_24
        original[ThemeIconEnum.SettingsVibration] = R.drawable.ic_baseline_vibration_24
        original[ThemeIconEnum.SettingsWheel] = R.drawable.ic_wheel_white_24
        original[ThemeIconEnum.SettingsTrips] = R.drawable.ic_baseline_explore_24
        original[ThemeIconEnum.SettingsDonate] = R.drawable.ic_donate_24
        original[ThemeIconEnum.SettingsPowerOff] = R.drawable.ic_baseline_power_off_24
        original[ThemeIconEnum.SettingsCalibration] = R.drawable.ic_baseline_calibration_24
        original[ThemeIconEnum.SettingsLanguage] = R.drawable.ic_baseline_translate_24
        original[ThemeIconEnum.SettingsAutoLog] = R.drawable.ic_baseline_magic_log_24
        original[ThemeIconEnum.SettingsLocation] = R.drawable.ic_baseline_location_on_24
        original[ThemeIconEnum.SettingsBlocks] = R.drawable.ic_baseline_dashboard_customize_24
        original[ThemeIconEnum.SettingsNotification] = R.drawable.ic_notification
        original[ThemeIconEnum.SettingsPageEvents] = R.drawable.ic_baseline_event_note_24
        original[ThemeIconEnum.SettingsPageTrips] = R.drawable.ic_baseline_road_with_two_placeholders_24
        original[ThemeIconEnum.SettingsConnectionSound] = R.drawable.ic_baseline_music_note_24
        original[ThemeIconEnum.SettingsAutoMute] = R.drawable.ic_baseline_volume_off_24
        // trip page
        original[ThemeIconEnum.TripsPopupButton] = R.drawable.ic_baseline_settings_24
        original[ThemeIconEnum.TripsMap] = R.drawable.ic_baseline_map_24
        original[ThemeIconEnum.TripsUpload] = R.drawable.ic_baseline_cloud_upload_24
        original[ThemeIconEnum.TripsShare] = R.drawable.ic_baseline_share_24
        original[ThemeIconEnum.TripsDelete] = R.drawable.ic_baseline_delete_24
        original[ThemeIconEnum.TripsOpenEc] = R.drawable.ic_baseline_open_in_new_24
    }

    @DrawableRes
    fun getId(icon: ThemeIconEnum): Int = original[icon] ?: R.drawable.transparent

    /**
     * Garantit que l'icône de lancement d'origine est active. L'alias « AJDM » a été supprimé du
     * manifeste ; une installation qui l'avait activé retrouve ainsi l'icône Xtremwheel.
     */
    /**
     * Garantit que l’unique entrée du lanceur (OriginalIconAlias) utilise l'état déclaré dans le
     * manifeste. N'écrit QUE si un état forcé subsiste (ancienne version, autre alias) : réécrire
     * l'état à chaque fermeture fait recharger ou réinitialiser l'icône par certains lanceurs
     * (ZTE/Nubia MiFavor, MIUI, One UI), qui affichent alors une icône générique ou en cache.
     */
    fun changeAppIcon(pkg: Context) {
        try {
            val pm = pkg.packageManager
            val alias = ComponentName(pkg, "com.xtremwheel.euc.OriginalIconAlias")
            val state = pm.getComponentEnabledSetting(alias)
            if (state != PackageManager.COMPONENT_ENABLED_STATE_DEFAULT &&
                state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
                pm.setComponentEnabledSetting(alias,
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP)
                timber.log.Timber.i("Icône : alias du lanceur réactivé (état %d)", state)
            }
        } catch (e: Exception) {
            timber.log.Timber.w(e, "Icône : vérification de l'alias impossible")
        }
    }
}
