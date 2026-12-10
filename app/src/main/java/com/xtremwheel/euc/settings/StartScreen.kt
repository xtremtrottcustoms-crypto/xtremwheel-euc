package com.xtremwheel.euc.settings

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat.startActivity
import androidx.core.net.toUri
import com.xtremwheel.euc.AppConfig
import com.xtremwheel.euc.BuildConfig
import com.xtremwheel.euc.LocaleManager
import com.xtremwheel.euc.R
import com.xtremwheel.euc.WheelData
import com.xtremwheel.euc.XtremwheelApp
import com.xtremwheel.euc.utils.AppLinks
import com.xtremwheel.euc.utils.Constants
import com.xtremwheel.euc.utils.ThemeIconEnum
import com.xtremwheel.euc.utils.ThemeManager
import org.koin.compose.koinInject

@Composable
fun startScreen(
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit = {},
)
{
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        val context: Context = LocalContext.current

        var isSpecificVisible by remember {
            mutableStateOf(
                WheelData.getInstance()?.wheelType != Constants.WHEEL_TYPE.Unknown
            )
        }
        systemBroadcastReceiver(systemAction = Constants.ACTION_WHEEL_MODEL_CHANGED) { intent ->
            if (intent?.action == Constants.ACTION_WHEEL_MODEL_CHANGED) {
                isSpecificVisible =
                    WheelData.getInstance()?.wheelType != Constants.WHEEL_TYPE.Unknown
            }
        }

        androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(12.dp))
        xwCard {
        clickablePref(
            name = stringResource(R.string.display_settings_title),
            themeIcon = ThemeIconEnum.SettingsBlocks,
        ) {
            onSelect(SettingsScreenEnum.Display.name)
        }
        clickablePref(
            name = stringResource(R.string.voice_settings_title),
            themeIcon = ThemeIconEnum.SettingsConnectionSound,
        ) {
            onSelect(SettingsScreenEnum.Voice.name)
        }
        clickablePref(
            name = stringResource(R.string.speed_settings_title),
            themeIcon = ThemeIconEnum.SettingsSpeedometer,
        ) {
            onSelect(SettingsScreenEnum.Application.name)
        }
        clickablePref(
            name = stringResource(R.string.logs_settings_title),
            themeIcon = ThemeIconEnum.SettingsLog,
        ) {
            onSelect(SettingsScreenEnum.Log.name)
        }
        if (isSpecificVisible) {
            clickablePref(
                name = stringResource(R.string.alarm_settings_title),
                themeIcon = ThemeIconEnum.SettingsVibration,
            ) {
                onSelect(SettingsScreenEnum.Alarm.name)
            }
        }
        clickablePref(
            name = stringResource(R.string.watch_settings_title),
            themeIcon = ThemeIconEnum.SettingsWatch,
        ) {
            onSelect(SettingsScreenEnum.Watch.name)
        }
        if (isSpecificVisible) {
            clickablePref(
                name = stringResource(R.string.wheel_settings_title),
                themeIcon = ThemeIconEnum.SettingsWheel,
            ) {
                onSelect(SettingsScreenEnum.Wheel.name)
            }
            clickablePref(
                name = stringResource(R.string.trip_settings_title),
                themeIcon = ThemeIconEnum.SettingsTrips,
            ) {
                onSelect(SettingsScreenEnum.Trip.name)
            }
        }
        }
        androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(16.dp))
        var showAboutDialog by remember { mutableStateOf(false) }
        var showLicenseDialog by remember { mutableStateOf(false) }

        if (showLicenseDialog) {
            // Texte intégral de la GPL v3 embarqué dans l'APK (assets/LICENSE.txt).
            val licenseText = remember {
                try {
                    context.assets.open("LICENSE.txt").bufferedReader().use { it.readText() }
                } catch (_: Exception) {
                    AppLinks.LICENSE_URL
                }
            }
            AlertDialog(
                shape = RoundedCornerShape(26.dp),
                onDismissRequest = { showLicenseDialog = false },
                title = { Text(stringResource(R.string.about_license_title)) },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text(
                            text = licenseText,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { showLicenseDialog = false }) {
                        Text(stringResource(id = android.R.string.ok))
                    }
                },
            )
        }

        if (showAboutDialog) {
            AlertDialog(
                shape = RoundedCornerShape(26.dp),
                onDismissRequest = { showAboutDialog = false },
                title = {
                    Text(
                        text = stringResource(R.string.about_app_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Image(
                            painter = painterResource(id = R.drawable.x_logo),
                            contentDescription = stringResource(R.string.app_name),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .width(150.dp)
                                .height(114.dp)
                                .align(Alignment.CenterHorizontally),
                        )
                        Text(
                            text = "Version ${BuildConfig.VERSION_NAME}\n" +
                                    "Compilé le ${BuildConfig.BUILD_TIME}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        clickablePref(
                            name = stringResource(R.string.about_source_title),
                            desc = stringResource(R.string.about_source_desc),
                        ) {
                            startActivity(
                                context,
                                Intent(
                                    Intent.ACTION_VIEW,
                                    AppLinks.SOURCE_URL.toUri()
                                ),
                                null
                            )
                        }
                        clickablePref(
                            name = stringResource(R.string.about_youtube_title),
                            desc = stringResource(R.string.about_youtube_desc),
                        ) {
                            startActivity(
                                context,
                                Intent(
                                    Intent.ACTION_VIEW,
                                    AppLinks.YOUTUBE_URL.toUri()
                                ),
                                null
                            )
                        }
                        clickablePref(
                            name = stringResource(R.string.about_upstream_title),
                            desc = stringResource(R.string.about_upstream_desc),
                        ) {
                            startActivity(
                                context,
                                Intent(
                                    Intent.ACTION_VIEW,
                                    AppLinks.UPSTREAM_URL.toUri()
                                ),
                                null
                            )
                        }
                        clickablePref(
                            name = stringResource(R.string.about_license_title),
                            desc = stringResource(R.string.about_license_desc),
                        ) {
                            showLicenseDialog = true
                        }
                        clickablePref(
                            name = stringResource(R.string.FAQ),
                        ) {
                            startActivity(
                                context,
                                Intent(
                                    Intent.ACTION_VIEW,
                                    AppLinks.FAQ_URL.toUri()
                                ),
                                null
                            )
                        }
                        clickablePref(
                            name = stringResource(R.string.bug_report),
                        ) {
                            startActivity(
                                context,
                                Intent(
                                    Intent.ACTION_VIEW,
                                    AppLinks.ISSUES_URL.toUri()
                                ),
                                null
                            )
                        }
                        Text(
                            text = stringResource(R.string.about_app_desc),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.about_legal_notice),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                },
                confirmButton = {
                    Button(onClick = { showAboutDialog = false }) {
                        Text(stringResource(id = android.R.string.ok))
                    }
                },
            )
        }
        xwCard {
        clickablePref(
            name = stringResource(R.string.about_app_title),
            themeIcon = ThemeIconEnum.SettingsAbout,
            showArrowIcon = false,
            showDiv = false,
        ) {
            showAboutDialog = true
        }
        }
        androidx.compose.foundation.layout.Spacer(modifier = Modifier.height(24.dp))
    }
}

@Preview
@Composable
fun startScreenPreview(appConfig: AppConfig = koinInject())
{
    startScreen()
}