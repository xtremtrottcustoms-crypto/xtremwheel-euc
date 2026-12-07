package com.xtremwheel.euc.compose

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xtremwheel.euc.utils.MathsUtil
import com.xtremwheel.euc.AppConfig
import org.koin.compose.koinInject
import java.util.Locale

@Composable
fun ParamsListScreen() {
    val data = remember { WheelDataComposeBridge.data }
    val appConfig: AppConfig = koinInject()

    val useMph = appConfig.useMph

    val items = remember(data) {
        listOf(
            "Vitesse" to formatSpeed(data.speedDouble, useMph),
            "Vitesse max" to formatSpeed(data.topSpeedDouble, useMph),
            "Vitesse moyenne" to formatSpeed(data.averageSpeedDouble, useMph),
            "Vitesse moyenne en mouvement" to formatSpeed(data.averageRidingSpeedDouble, useMph),
            "Distance" to formatDistance(data.distanceDouble, useMph),
            "Distance roue" to formatDistance(data.wheelDistanceDouble, useMph),
            "Distance utilisateur" to formatDistance(data.userDistanceDouble, useMph),
            "Distance totale" to formatDistance(data.totalDistanceDouble, useMph),
            "Tension" to String.format(Locale.US, "%.2f V", data.voltageDouble),
            "Chute de tension" to String.format(Locale.US, "%.2f V", data.voltageSagDouble),
            "Courant" to String.format(Locale.US, "%.2f A", data.currentDouble),
            "Puissance" to String.format(Locale.US, "%.2f W", data.powerDouble),
            "Puissance moteur" to String.format(Locale.US, "%.2f W", data.motorPower),
            "Batterie" to "${data.batteryLevel}%",
            "Température" to "${data.temperature}°C",
            "Température 2" to "${data.temperature2}°C",
            "Temp. CPU" to "${data.cpuTemp}°C",
            "Temp. IMU" to "${data.imuTemp}°C",
            "Inclinaison" to String.format(Locale.US, "%.2f°", data.angle),
            "Roulis" to String.format(Locale.US, "%.2f°", data.roll),
            "Durée du trajet" to data.rideTimeString,
            "Temps de roulage" to data.ridingTimeString,
            "Mode" to data.modeStr,
            "Modèle" to data.model,
            "Version" to data.version,
            "N° de série" to data.serial
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items.forEach { (label, value) ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(label, fontSize = 16.sp)
                Text(value, fontSize = 18.sp)
            }
        }
    }
}

private fun formatSpeed(kmh: Double, useMph: Boolean): String =
    if (useMph) String.format(Locale.US, "%.1f mph", MathsUtil.kmToMiles(kmh))
    else String.format(Locale.US, "%.1f km/h", kmh)

private fun formatDistance(km: Double, useMph: Boolean): String =
    if (useMph) String.format(Locale.US, "%.2f mi", MathsUtil.kmToMiles(km))
    else String.format(Locale.US, "%.3f km", km)