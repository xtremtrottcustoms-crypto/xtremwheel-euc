package com.xtremwheel.euc.voice

import com.google.common.truth.Truth.assertThat
import com.xtremwheel.euc.voice.VoiceQueries.Query
import com.xtremwheel.euc.voice.VoiceQueries.Snapshot
import com.xtremwheel.euc.voice.VoiceQueries.WeatherInfo
import org.junit.Test

class VoiceQueriesTest {

    private fun q(text: String) = VoiceQueries.match(listOf(text))

    @Test
    fun `questions reconnues`() {
        assertThat(q("combien il me reste de batterie ?")).isEqualTo(Query.BATTERY)
        assertThat(q("Batterie")).isEqualTo(Query.BATTERY)
        assertThat(q("quel est mon PWM ?")).isEqualTo(Query.PWM)
        assertThat(q("p w m")).isEqualTo(Query.PWM)
        assertThat(q("pwm max")).isEqualTo(Query.PWM_MAX)
        assertThat(q("quelle vitesse ?")).isEqualTo(Query.SPEED)
        assertThat(q("à quelle vitesse je roule")).isEqualTo(Query.SPEED)
        assertThat(q("vitesse max")).isEqualTo(Query.SPEED_MAX)
        assertThat(q("vitesse de pointe")).isEqualTo(Query.SPEED_MAX)
        assertThat(q("vitesse moyenne")).isEqualTo(Query.SPEED_AVG)
        assertThat(q("quelle tension ?")).isEqualTo(Query.VOLTAGE)
        assertThat(q("voltage")).isEqualTo(Query.VOLTAGE)
        assertThat(q("tension batterie")).isEqualTo(Query.VOLTAGE)
        assertThat(q("quelle distance ?")).isEqualTo(Query.DISTANCE)
        assertThat(q("combien de kilomètres")).isEqualTo(Query.DISTANCE)
        assertThat(q("quelle météo ?")).isEqualTo(Query.WEATHER)
        assertThat(q("quel temps il fait")).isEqualTo(Query.WEATHER)
        assertThat(q("quelle température ?")).isEqualTo(Query.TEMPERATURE)
    }

    @Test
    fun `etat du bridage contre commande de bridage`() {
        assertThat(q("bride active ?")).isEqualTo(Query.LIMITER_STATE)
        assertThat(q("état de la bride")).isEqualTo(Query.LIMITER_STATE)
        assertThat(q("est-ce que la bride est activée")).isEqualTo(Query.LIMITER_STATE)
        assertThat(q("c'est bridé ?")).isEqualTo(Query.LIMITER_STATE)
        // Ordres : laissés aux commandes directes.
        assertThat(q("bride")).isNull()
        assertThat(q("active la bride")).isNull()
    }

    @Test
    fun `rien pour les phrases sans question ni commande vocale de question`() {
        assertThat(q("phare")).isNull()
        assertThat(q("klaxon")).isNull()
        assertThat(q("bonjour")).isNull()
        assertThat(q("")).isNull()
    }

    private val ride = Snapshot(
        connected = true, battery = 72, pwm = 35.4, maxPwm = 61.8, speedKmh = 24.3,
        topSpeedKmh = 41.2, avgSpeedKmh = 18.6, voltage = 84.24, distanceKm = 12.38,
        weatherEnabled = true, weather = WeatherInfo(12.4, 3, 6.0, false), limiterActive = true,
    )

    @Test
    fun `reponses courtes`() {
        assertThat(VoiceQueries.answer(Query.BATTERY, ride)).isEqualTo("Batterie, 72 pour cent.")
        assertThat(VoiceQueries.answer(Query.PWM, ride)).isEqualTo("PWM 35 pour cent, maximum 62.")
        assertThat(VoiceQueries.answer(Query.SPEED, ride)).isEqualTo("24 kilomètres heure. Maximum 41.")
        assertThat(VoiceQueries.answer(Query.SPEED_AVG, ride)).isEqualTo("Vitesse moyenne, 19 kilomètres heure.")
        assertThat(VoiceQueries.answer(Query.VOLTAGE, ride)).isEqualTo("Tension, 84,2 volts.")
        assertThat(VoiceQueries.answer(Query.DISTANCE, ride)).isEqualTo("12,4 kilomètres parcourus.")
        assertThat(VoiceQueries.answer(Query.WEATHER, ride)).isEqualTo("Couvert, 12 degrés.")
        assertThat(VoiceQueries.answer(Query.TEMPERATURE, ride)).isEqualTo("Il fait 12 degrés.")
        assertThat(VoiceQueries.answer(Query.LIMITER_STATE, ride)).isEqualTo("Bridage 25 activé.")
    }

    @Test
    fun `donnees manquantes`() {
        val off = Snapshot(connected = false, weatherEnabled = true, weather = null)
        assertThat(VoiceQueries.answer(Query.BATTERY, off)).isEqualTo("Roue non connectée.")
        assertThat(VoiceQueries.answer(Query.WEATHER, off)).isEqualTo("Météo indisponible.")
        assertThat(VoiceQueries.answer(Query.TEMPERATURE, off.copy(weatherEnabled = false))).isEqualTo("Météo désactivée.")
        assertThat(VoiceQueries.answer(Query.LIMITER_STATE, off)).isEqualTo("Bridage désactivé.")
    }

    @Test
    fun `nouvelles questions reconnues`() {
        assertThat(q("autonomie")).isEqualTo(Query.RANGE)
        assertThat(q("il me reste combien de kilomètres")).isEqualTo(Query.RANGE)
        assertThat(q("combien de km restants")).isEqualTo(Query.RANGE)
        assertThat(q("je peux encore rouler combien")).isEqualTo(Query.RANGE)
        assertThat(q("conso restante")).isEqualTo(Query.RANGE)
        assertThat(q("quelle consommation ?")).isEqualTo(Query.CONSUMPTION)
        assertThat(q("conso")).isEqualTo(Query.CONSUMPTION)
        assertThat(q("temps de trajet")).isEqualTo(Query.RIDE_TIME)
        assertThat(q("depuis combien de temps je roule")).isEqualTo(Query.RIDE_TIME)
        assertThat(q("température de la roue")).isEqualTo(Query.WHEEL_TEMP)
        assertThat(q("est-ce que ça chauffe")).isEqualTo(Query.WHEEL_TEMP)
        assertThat(q("quelle puissance")).isEqualTo(Query.POWER)
        assertThat(q("bilan")).isEqualTo(Query.SUMMARY)
        assertThat(q("résumé de la sortie")).isEqualTo(Query.SUMMARY)
        // Les anciennes restent :
        assertThat(q("combien il me reste de batterie ?")).isEqualTo(Query.BATTERY)
        assertThat(q("quel temps il fait")).isEqualTo(Query.WEATHER)
        assertThat(q("combien de kilomètres")).isEqualTo(Query.DISTANCE)
    }

    @Test
    fun `autonomie selon les donnees disponibles`() {
        // Sortie en cours fiable (12 km, 24 %) : 2 %/km, (72 - 10) / 2 = 31 km.
        val s = ride.copy(rideKm = 12.0, batteryUsedPct = 24.0)
        assertThat(VoiceQueries.answer(Query.RANGE, s))
            .isEqualTo("Autonomie estimée, environ 31 kilomètres, en gardant 10 pour cent de réserve.")
        // Début de sortie : consommation mémorisée (1,5 %/km) -> 62 / 1,5 = 41 km.
        val start = ride.copy(rideKm = 0.5, batteryUsedPct = 0.0, learnedPctPerKm = 1.5)
        assertThat(VoiceQueries.answer(Query.RANGE, start))
            .isEqualTo("Autonomie estimée, environ 41 kilomètres, en gardant 10 pour cent de réserve.")
        // Seulement la capacité (2000 Wh, 20 Wh/km -> 1 %/km) : approximatif.
        val cap = ride.copy(rideKm = 0.0, capacityWh = 2000)
        assertThat(VoiceQueries.answer(Query.RANGE, cap))
            .isEqualTo("Autonomie estimée, environ 62 kilomètres, en gardant 10 pour cent de réserve. Estimation approximative.")
        // Rien de connu.
        assertThat(VoiceQueries.answer(Query.RANGE, ride.copy(rideKm = 0.3)))
            .startsWith("Pas encore assez de données.")
        // Réserve atteinte.
        assertThat(VoiceQueries.answer(Query.RANGE, s.copy(battery = 8)))
            .isEqualTo("Batterie dans la réserve, 8 pour cent. Roule doucement.")
        // Mélange sortie / mémoire à 4 km : 0,5 x 2 + 0,5 x 1 = 1,5 %/km.
        val mix = ride.copy(rideKm = 4.0, batteryUsedPct = 8.0, learnedPctPerKm = 1.0)
        assertThat(VoiceQueries.pctPerKm(mix)).isWithin(0.001).of(1.5)
    }

    @Test
    fun `consommation, temps, temperature, puissance et bilan`() {
        val s = ride.copy(rideKm = 12.0, batteryUsedPct = 24.0, capacityWh = 1800,
            ridingSeconds = 4320, wheelTempC = 42, maxWheelTempC = 55, powerW = 1249.6)
        assertThat(VoiceQueries.answer(Query.CONSUMPTION, s))
            .isEqualTo("Consommation, 2 pour cent par kilomètre, environ 36 wattheures par kilomètre.")
        assertThat(VoiceQueries.answer(Query.RIDE_TIME, s)).isEqualTo("1 heure 12 de roulage.")
        assertThat(VoiceQueries.answer(Query.RIDE_TIME, s.copy(ridingSeconds = 1500))).isEqualTo("25 minutes de roulage.")
        assertThat(VoiceQueries.answer(Query.RIDE_TIME, s.copy(ridingSeconds = 20))).isEqualTo("Moins d'une minute de roulage.")
        assertThat(VoiceQueries.answer(Query.WHEEL_TEMP, s)).isEqualTo("Roue, 42 degrés. Maximum 55.")
        assertThat(VoiceQueries.answer(Query.POWER, s)).isEqualTo("Puissance, 1250 watts.")
        assertThat(VoiceQueries.answer(Query.POWER, s.copy(powerW = -300.0))).isEqualTo("Récupération, 300 watts.")
        assertThat(VoiceQueries.answer(Query.SUMMARY, s)).isEqualTo(
            "12,4 kilomètres, 1 heure 12, moyenne 19, batterie 72 pour cent, autonomie environ 31 kilomètres.")
        assertThat(VoiceQueries.answer(Query.RANGE, Snapshot(connected = false))).isEqualTo("Roue non connectée.")
    }

    @Test
    fun `unites imperiales, arret, petite distance, meteo ancienne`() {
        val s = ride.copy(mph = true, fahrenheit = true, speedKmh = 0.4, topSpeedKmh = 0.0,
            weather = WeatherInfo(20.0, 61, 25.0, true))
        assertThat(VoiceQueries.answer(Query.SPEED, s)).isEqualTo("À l'arrêt.")
        assertThat(VoiceQueries.answer(Query.WEATHER, s)).isEqualTo("Pluie, 68 degrés, vent 16 miles heure. Donnée ancienne.")
        assertThat(VoiceQueries.answer(Query.DISTANCE, ride.copy(distanceKm = 0.85))).isEqualTo("850 mètres parcourus.")
    }
}
