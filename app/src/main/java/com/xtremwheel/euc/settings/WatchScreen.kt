package com.xtremwheel.euc.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.R
import com.xtremwheel.euc.shared.WearPage
import org.koin.compose.koinInject
import java.util.EnumSet

@Composable
fun watchScreen(appConfig: AppConfig = koinInject()) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState())
    ) {
        group(name = stringResource(R.string.watch_wearos_group_title)) {
            clickablePref(
                name = stringResource(R.string.wear_app_title),
                desc = stringResource(R.string.wear_app_pref_desc),
            ) {
                context.startActivity(android.content.Intent(context, com.xtremwheel.euc.companion.WearAppActivity::class.java))
            }
            // Lancement automatique, appli active poignet baissé, écoute et voix de la montre.
            watchWearPrefs(appConfig)
            multiList(
                name = stringResource(R.string.wearos_pages_title),
                desc = stringResource(R.string.wearos_pages_description),
                entries = WearPage.values().associate { it.name to wearPageLabel(context, it) },
                defaultKeys = appConfig.wearOsPages.map { it.name },
            ) { list ->
                // Aucune page cochée : on garde au moins le compteur.
                val set = EnumSet.noneOf(WearPage::class.java)
                list.forEach { set.add(WearPage.valueOf(it)) }
                if (set.isEmpty()) set.add(WearPage.Main)
                appConfig.wearOsPages = set
            }
        }

        group(name = stringResource(R.string.watch_pebble_group_title)) {
            list(
                name = stringResource(R.string.horn_mode_title),
                desc = stringResource(R.string.horn_mode_description),
                entries = mapOf(
                    "0" to stringResource(R.string.disabled),
                    "1" to stringResource(R.string.on_board_horn_ks),
                    "2" to stringResource(R.string.bluetooth_audio_horn)
                ),
                defaultKey = appConfig.hornMode.toString(),
                showDiv = false,
            ) {
                appConfig.hornMode = it.first.toInt()
            }
        }

        group(name = stringResource(R.string.watch_garmin_group_title)) {
            switchPref(
                name = stringResource(R.string.garmin_connectiq_enable_title),
                desc = stringResource(R.string.garmin_connectiq_enable_description),
                default = appConfig.garminConnectIqEnable,
            ) {
                appConfig.garminConnectIqEnable = it
            }

            switchPref(
                name = stringResource(R.string.garmin_connectiq_use_beta_title),
                desc = stringResource(R.string.garmin_connectiq_use_beta_description),
                default = appConfig.useGarminBetaCompanion,
                showDiv = false,
            ) {
                appConfig.useGarminBetaCompanion = it
            }
        }

        group(name = stringResource(R.string.watch_miband_group_title)) {
            switchPref(
                name = stringResource(R.string.miband_fixrs_title),
                desc = stringResource(R.string.miband_fixrs_description),
                default = appConfig.mibandFixRs,
                showDiv = false,
            ) {
                appConfig.mibandFixRs = it
            }
        }
    }
}
/** Nom affiché d'une page de la montre. */
private fun wearPageLabel(context: android.content.Context, page: WearPage): String = context.getString(
    when (page) {
        WearPage.Main -> R.string.wear_page_main
        WearPage.PWM -> R.string.wear_page_pwm
        WearPage.Temperature -> R.string.wear_page_temperature
        WearPage.Current -> R.string.wear_page_current
        WearPage.Voltage -> R.string.wear_page_voltage
        WearPage.Power -> R.string.wear_page_power
        WearPage.Distance -> R.string.wear_page_distance
        WearPage.Trace -> R.string.wear_page_trace
    }
)
