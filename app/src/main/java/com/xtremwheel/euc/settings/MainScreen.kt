package com.xtremwheel.euc.settings

import androidx.annotation.StringRes
import androidx.compose.material3.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.xtremwheel.euc.ui.theme.LocalXwPalette
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.unit.*
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.xtremwheel.euc.MainActivity
import com.xtremwheel.euc.R

enum class SettingsScreenEnum(@StringRes val title: Int) {
    Start(title = R.string.settings_title),
    Display(title = R.string.display_settings_title),
    Voice(title = R.string.voice_settings_title),
    Application(title = R.string.speed_settings_title),
    Log(title = R.string.logs_settings_title),
    Alarm(title = R.string.alarm_settings_title),
    Watch(title = R.string.watch_settings_title),
    Wheel(title = R.string.wheel_settings_title),
    Trip(title = R.string.trip_settings_title),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun settingsAppBar(
    currentScreen: SettingsScreenEnum,
    canNavigateBack: Boolean,
    navigateUp: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activity = (LocalContext.current as? MainActivity)
    val xw = LocalXwPalette.current
    Column(modifier = modifier) {
        TopAppBar(
            title = {
                Text(
                    text = stringResource(currentScreen.title).uppercase(),
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.6.sp,
                    ),
                    color = xw.text,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp, end = 12.dp),
                )
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent,
                navigationIconContentColor = xw.accent,
                titleContentColor = xw.text,
            ),
            navigationIcon = {
                val icon = if (canNavigateBack) Icons.AutoMirrored.Rounded.ArrowBack else Icons.Rounded.Close
                val onClick: () -> Unit = if (canNavigateBack) navigateUp else ({ activity?.toggleSettings() })
                IconButton(
                    onClick = onClick,
                    modifier = Modifier
                        .padding(start = 6.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(xw.iconChip)
                        .border(1.dp, xw.accent.copy(alpha = 0.35f), CircleShape),
                ) {
                    Icon(imageVector = icon, contentDescription = if (canNavigateBack) "Retour" else "Fermer")
                }
            }
        )
        // Fin liseré lumineux aux couleurs du thème sous la barre.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.5.dp)
                .background(xw.glowLine)
        )
    }
}

@Composable
fun mainScreen(
    navController: NavHostController = rememberNavController()
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentScreen = SettingsScreenEnum.valueOf(
        backStackEntry?.destination?.route ?: SettingsScreenEnum.Start.name
    )
    val xw = LocalXwPalette.current
    Scaffold(
        containerColor = Color.Transparent,
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(xw.pageTop, xw.pageBottom)))
            .background(
                Brush.radialGradient(
                    colors = listOf(xw.accent.copy(alpha = 0.10f), Color.Transparent),
                    center = Offset(0f, 0f),
                    radius = 900f,
                )
            ),
        topBar = {
            settingsAppBar(
                currentScreen = currentScreen,
                canNavigateBack = navController.previousBackStackEntry != null,
                navigateUp = { navController.navigateUp() }
            )
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = SettingsScreenEnum.Start.name,
            modifier = Modifier
                .padding(innerPadding)
                .padding(horizontal = 12.dp)
        ) {
            composable(route = SettingsScreenEnum.Start.name) {
                startScreen(
                    onSelect = { navController.navigate(it) }
                )
            }
            composable(route = SettingsScreenEnum.Display.name) {
                displayScreen()
            }
            composable(route = SettingsScreenEnum.Voice.name) {
                voiceScreen()
            }
            composable(route = SettingsScreenEnum.Application.name) {
                applicationScreen()
            }
            composable(route = SettingsScreenEnum.Log.name) {
                logScreen()
            }
            composable(route = SettingsScreenEnum.Alarm.name) {
                alarmScreen()
            }
            composable(route = SettingsScreenEnum.Watch.name) {
                watchScreen()
            }
            composable(route = SettingsScreenEnum.Wheel.name) {
                wheelScreen()
            }
            composable(route = SettingsScreenEnum.Trip.name) {
                tripScreen()
            }
        }
    }
}