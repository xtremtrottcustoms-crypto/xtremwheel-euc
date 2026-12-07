package com.xtremwheel.euc.voice

import java.util.Locale
import kotlin.math.roundToInt

/**
 * Questions vocales locales (Xtremwheel EUC) : reconnaissance de la question et phrase de réponse.
 * Code pur, sans Android ni réseau : testé dans VoiceQueriesTest. Les valeurs sont fournies par
 * [VoiceData] sous forme de [Snapshot].
 */
object VoiceQueries {

    enum class Query {
        BATTERY, PWM, PWM_MAX, SPEED, SPEED_MAX, SPEED_AVG, VOLTAGE, DISTANCE,
        TEMPERATURE, WEATHER, LIMITER_STATE,
        /** Autonomie restante estimée. */
        RANGE,
        /** Consommation (% par km, Wh/km si la capacité est connue). */
        CONSUMPTION,
        /** Temps de roulage. */
        RIDE_TIME,
        /** Température de la roue (et maximum). */
        WHEEL_TEMP,
        /** Puissance instantanée. */
        POWER,
        /** Bilan de la sortie. */
        SUMMARY,
    }

    /** Réserve de batterie gardée dans l'estimation d'autonomie. */
    const val RESERVE_PCT = 10
    /** Consommation par défaut (Wh/km) quand seule la capacité de la batterie est connue. */
    private const val DEFAULT_WH_PER_KM = 20.0
    /** Distance minimale de la sortie avant d'utiliser sa propre consommation. */
    private const val SESSION_MIN_KM = 2.0
    private const val SESSION_MIN_PCT = 2
    /** Distance à partir de laquelle seule la sortie en cours compte. */
    private const val SESSION_FULL_KM = 8.0

    /** Consommation vraisemblable (% de batterie par km). */
    fun plausibleRate(rate: Double) = rate in 0.2..15.0

    /** Météo telle que connue de l'application. */
    data class WeatherInfo(val temperatureC: Double, val code: Int, val windKmh: Double, val stale: Boolean)

    /** Valeurs lues au moment de la question. Vitesses en km/h, distance en km. */
    data class Snapshot(
        val connected: Boolean,
        val battery: Int = 0,
        val pwm: Double = 0.0,
        val maxPwm: Double = 0.0,
        val speedKmh: Double = 0.0,
        val topSpeedKmh: Double = 0.0,
        val avgSpeedKmh: Double = 0.0,
        val voltage: Double = 0.0,
        val distanceKm: Double = 0.0,
        val mph: Boolean = false,
        val fahrenheit: Boolean = false,
        val weatherEnabled: Boolean = false,
        val weather: WeatherInfo? = null,
        val limiterActive: Boolean = false,
        /** Distance de la sortie en cours (depuis la connexion), en km. */
        val rideKm: Double = 0.0,
        /** Batterie consommée depuis le début de la sortie, en %. */
        val batteryUsedPct: Double = 0.0,
        /** Consommation mémorisée des sorties précédentes (% par km), 0 si inconnue. */
        val learnedPctPerKm: Double = 0.0,
        /** Capacité de la batterie réglée dans les paramètres (Wh), 0 si non renseignée. */
        val capacityWh: Int = 0,
        val wheelTempC: Int = 0,
        val maxWheelTempC: Int = 0,
        val ridingSeconds: Int = 0,
        val powerW: Double = 0.0,
    )

    /**
     * Consommation retenue pour l'estimation (% par km), ou null si on ne sait pas encore :
     * la sortie en cours dès 2 km (mélangée à la valeur mémorisée jusqu'à 8 km), sinon la valeur
     * mémorisée, sinon la capacité de la batterie avec 20 Wh/km.
     */
    internal fun pctPerKm(s: Snapshot): Double? {
        val session = if (s.rideKm >= SESSION_MIN_KM && s.batteryUsedPct >= SESSION_MIN_PCT)
            (s.batteryUsedPct / s.rideKm).takeIf { plausibleRate(it) } else null
        val learned = s.learnedPctPerKm.takeIf { plausibleRate(it) }
        val fromCapacity = if (s.capacityWh > 0) (DEFAULT_WH_PER_KM * 100.0 / s.capacityWh).takeIf { plausibleRate(it) } else null
        val prior = learned ?: fromCapacity
        return when {
            session != null && prior != null && s.rideKm < SESSION_FULL_KM -> {
                val w = s.rideKm / SESSION_FULL_KM
                session * w + prior * (1 - w)
            }
            session != null -> session
            else -> prior
        }
    }

    /** Autonomie estimée en km en gardant [RESERVE_PCT] de réserve, ou null si inconnue. */
    internal fun rangeKm(s: Snapshot): Double? {
        val rate = pctPerKm(s) ?: return null
        return (s.battery - RESERVE_PCT).coerceAtLeast(0) / rate
    }

    private val maxWords = setOf("max", "maxi", "maximum", "maximale", "maximal", "pointe", "record")
    private val avgWords = setOf("moyenne", "moyen")
    private val stateWords = setOf("etat", "statut", "status")
    private val activeWords = setOf("active", "activee", "actif", "activer", "enclenchee", "enclenche", "on")

    /** Mots du texte normalisé ; les lettres épelées sont recollées (« p w m » -> « pwm »). */
    internal fun words(text: String): List<String> {
        val raw = VoiceKeywords.normalize(text).split(' ').filter { it.isNotEmpty() }
        val out = mutableListOf<String>()
        val letters = StringBuilder()
        for (w in raw) {
            if (w.length == 1 && w[0].isLetter()) {
                letters.append(w)
            } else {
                if (letters.isNotEmpty()) { out += letters.toString(); letters.clear() }
                out += w
            }
        }
        if (letters.isNotEmpty()) out += letters.toString()
        return out
    }

    /** Cherche une question dans les hypothèses du moteur (la plus probable en premier). */
    fun match(hypotheses: List<String>): Query? {
        for (h in hypotheses) {
            matchWords(words(h))?.let { return it }
        }
        return null
    }

    private fun matchWords(w: List<String>): Query? {
        if (w.isEmpty()) return null
        fun has(vararg s: String) = s.any { it in w }
        fun hasAny(set: Set<String>) = w.any { it in set }
        fun hasPrefix(p: String) = w.any { it.startsWith(p) }

        // État du bridage : « bride active ? », « état de la bride », « est-ce que la bride est
        // active ». « Active la bride » (verbe avant) reste une commande.
        val bride = w.indexOfFirst { it.startsWith("brid") }
        if (bride >= 0) {
            val after = w.drop(bride + 1)
            if (hasAny(stateWords) || "est" in w || after.any { it in activeWords }) return Query.LIMITER_STATE
        }

        val pwm = has("pwm", "pwn", "pvm")
        if (pwm && hasAny(maxWords)) return Query.PWM_MAX
        if (pwm) return Query.PWM

        if (has("resume", "bilan", "recap", "recapitulatif")) return Query.SUMMARY

        // Autonomie : « autonomie », « il me reste combien de km », « je peux encore rouler
        // combien », « conso restante ». « Combien il me reste de batterie » reste la batterie.
        val remain = w.any { it == "reste" || it.startsWith("restant") }
        val conso = has("conso", "consommation", "consomme", "consommee")
        val kmWords = has("km", "kilometre", "kilometres", "kilometrage", "miles", "distance")
        if (has("autonomie")) return Query.RANGE
        if (conso && remain) return Query.RANGE
        if (remain && (kmWords || hasPrefix("roul"))) return Query.RANGE
        if (hasPrefix("roul") && has("encore")) return Query.RANGE
        if (conso) return Query.CONSUMPTION

        if (has("puissance", "watts", "watt")) return Query.POWER

        // Température de la roue (et non celle de l'air).
        val tempWord = has("temperature", "degres", "degre")
        if ((tempWord && has("roue", "moteur", "controleur", "carte", "mosfet", "mos")) || has("chauffe", "surchauffe"))
            return Query.WHEEL_TEMP

        // Temps de roulage : « temps de trajet », « depuis combien de temps je roule », « durée ».
        if (has("duree") || (has("temps") && !has("fait") &&
                (has("trajet", "roulage", "sortie", "route", "depuis") || hasPrefix("roul"))))
            return Query.RIDE_TIME

        val speed = hasPrefix("vitesse")
        if ((speed || has("roule")) && hasAny(maxWords)) return Query.SPEED_MAX
        if (hasAny(avgWords) && (speed || w.size <= 2)) return Query.SPEED_AVG

        if (has("tension", "voltage", "volt", "volts")) return Query.VOLTAGE
        if (hasPrefix("batter") || has("charge")) return Query.BATTERY
        if (has("distance", "kilometre", "kilometres", "kilometrage", "km", "parcouru", "parcourus", "miles"))
            return Query.DISTANCE
        if (has("temperature", "degres", "degre", "chaud", "froid")) return Query.TEMPERATURE
        if (has("meteo", "pluie", "pleut", "vent") || (has("temps") && has("fait"))) return Query.WEATHER
        if (speed || has("roule", "roulons")) return Query.SPEED
        return null
    }

    // ------------------------------------------------------------------ réponses

    private val wheelQueries = setOf(
        Query.BATTERY, Query.PWM, Query.PWM_MAX, Query.SPEED, Query.SPEED_MAX, Query.SPEED_AVG,
        Query.VOLTAGE, Query.DISTANCE, Query.RANGE, Query.CONSUMPTION, Query.RIDE_TIME,
        Query.WHEEL_TEMP, Query.POWER, Query.SUMMARY
    )

    /** Phrase courte et naturelle, lue par la synthèse vocale. */
    fun answer(q: Query, s: Snapshot): String {
        if (q in wheelQueries && !s.connected) return "Roue non connectée."
        val speedUnit = if (s.mph) "miles heure" else "kilomètres heure"
        fun spd(kmh: Double) = (if (s.mph) kmh * 0.621371 else kmh).roundToInt()
        return when (q) {
            Query.BATTERY -> "Batterie, ${s.battery} pour cent."
            Query.PWM -> {
                val now = "PWM ${s.pwm.roundToInt()} pour cent"
                if (s.maxPwm >= 1) "$now, maximum ${s.maxPwm.roundToInt()}." else "$now."
            }
            Query.PWM_MAX -> "PWM maximum, ${s.maxPwm.roundToInt()} pour cent."
            Query.SPEED -> {
                val now = if (s.speedKmh < 1) "À l'arrêt" else "${spd(s.speedKmh)} $speedUnit"
                if (s.topSpeedKmh >= 1) "$now. Maximum ${spd(s.topSpeedKmh)}." else "$now."
            }
            Query.SPEED_MAX -> "Vitesse max, ${spd(s.topSpeedKmh)} $speedUnit."
            Query.SPEED_AVG -> "Vitesse moyenne, ${spd(s.avgSpeedKmh)} $speedUnit."
            Query.VOLTAGE -> "Tension, ${decimal(s.voltage)} volts."
            Query.DISTANCE -> distance(s)
            Query.TEMPERATURE -> {
                val w = s.weather ?: return weatherMissing(s)
                "Il fait ${temperature(w, s)} degrés." + staleSuffix(w)
            }
            Query.WEATHER -> {
                val w = s.weather ?: return weatherMissing(s)
                val wind = if (s.mph) w.windKmh * 0.621371 else w.windKmh
                val windText = if (wind >= 10) ", vent ${wind.roundToInt()} $speedUnit" else ""
                "${condition(w.code)}, ${temperature(w, s)} degrés$windText." + staleSuffix(w)
            }
            Query.LIMITER_STATE -> if (s.limiterActive) "Bridage 25 activé." else "Bridage désactivé."
            Query.RANGE -> range(s)
            Query.CONSUMPTION -> consumption(s)
            Query.RIDE_TIME -> rideTime(s.ridingSeconds).replaceFirstChar { it.uppercase() } + " de roulage."
            Query.WHEEL_TEMP -> {
                fun t(c: Int) = if (s.fahrenheit) (c * 9.0 / 5 + 32).roundToInt() else c
                val max = if (s.maxWheelTempC > s.wheelTempC) " Maximum ${t(s.maxWheelTempC)}." else ""
                "Roue, ${t(s.wheelTempC)} degrés.$max"
            }
            Query.POWER -> {
                val w = s.powerW.roundToInt()
                if (w < 0) "Récupération, ${-w} watts." else "Puissance, $w watts."
            }
            Query.SUMMARY -> {
                val parts = mutableListOf(distanceShort(s))
                if (s.ridingSeconds >= 60) parts += rideTime(s.ridingSeconds)
                if (s.avgSpeedKmh >= 1) parts += "moyenne ${spd(s.avgSpeedKmh)}"
                parts += "batterie ${s.battery} pour cent"
                rangeKm(s)?.let { if (s.battery > RESERVE_PCT) parts += "autonomie environ ${distanceRounded(it, s)}" }
                parts.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
            }
        }
    }

    private fun range(s: Snapshot): String {
        if (s.battery <= RESERVE_PCT) return "Batterie dans la réserve, ${s.battery} pour cent. Roule doucement."
        val km = rangeKm(s)
            ?: return "Pas encore assez de données. Roule un ou deux kilomètres, ou renseigne la capacité de la batterie."
        val sessionKnown = s.rideKm >= SESSION_MIN_KM && s.batteryUsedPct >= SESSION_MIN_PCT
        val learning = if (!sessionKnown && !plausibleRate(s.learnedPctPerKm)) " Estimation approximative." else ""
        return "Autonomie estimée, environ ${distanceRounded(km, s)}, en gardant $RESERVE_PCT pour cent de réserve.$learning"
    }

    private fun consumption(s: Snapshot): String {
        val rate = pctPerKm(s) ?: return "Pas encore assez de données de consommation."
        val sessionKnown = s.rideKm >= SESSION_MIN_KM && s.batteryUsedPct >= SESSION_MIN_PCT
        val label = if (sessionKnown) "Consommation" else "Consommation habituelle"
        val perUnit = if (s.mph) rate / 0.621371 else rate
        val unit = if (s.mph) "mile" else "kilomètre"
        val wh = if (s.capacityWh > 0) ", environ ${(perUnit * s.capacityWh / 100).roundToInt()} wattheures par $unit" else ""
        return "$label, ${decimal(perUnit)} pour cent par $unit$wh."
    }

    /** « 1 heure 12 minutes », « 25 minutes », « moins d'une minute ». */
    internal fun rideTime(seconds: Int): String {
        val minutes = seconds / 60
        val h = minutes / 60
        val m = minutes % 60
        return when {
            minutes < 1 -> "moins d'une minute"
            h == 0 -> "$m minute${if (m > 1) "s" else ""}"
            m == 0 -> "$h heure${if (h > 1) "s" else ""}"
            else -> "$h heure${if (h > 1) "s" else ""} $m"
        }
    }

    /** Distance arrondie pour l'autonomie : « 18 kilomètres », « moins d'un kilomètre ». */
    private fun distanceRounded(km: Double, s: Snapshot): String {
        val v = if (s.mph) km * 0.621371 else km
        val unit = if (s.mph) "mile" else "kilomètre"
        val n = v.roundToInt()
        return if (v < 1) "moins d'un $unit" else "$n ${unit}${if (n > 1) "s" else ""}"
    }

    /** Distance de la sortie pour le bilan. */
    private fun distanceShort(s: Snapshot): String {
        val km = s.distanceKm
        return if (s.mph) {
            "${decimal(km * 0.621371)} miles"
        } else if (km < 1) "${(km * 1000).roundToInt()} mètres" else "${decimal(km)} kilomètres"
    }

    private fun distance(s: Snapshot): String {
        val km = s.distanceKm
        return if (s.mph) {
            val miles = km * 0.621371
            if (miles < 1) "${(miles * 1760).roundToInt()} yards parcourus." else "${decimal(miles)} miles parcourus."
        } else {
            if (km < 1) "${(km * 1000).roundToInt()} mètres parcourus." else "${decimal(km)} kilomètres parcourus."
        }
    }

    private fun temperature(w: WeatherInfo, s: Snapshot): Int =
        (if (s.fahrenheit) w.temperatureC * 9 / 5 + 32 else w.temperatureC).roundToInt()

    private fun weatherMissing(s: Snapshot) =
        if (!s.weatherEnabled) "Météo désactivée." else "Météo indisponible."

    private fun staleSuffix(w: WeatherInfo) = if (w.stale) " Donnée ancienne." else ""

    /** Une décimale, virgule française (lue « virgule » par la synthèse vocale). */
    private fun decimal(v: Double) = String.format(Locale.FRANCE, "%.1f", v).removeSuffix(",0")

    /** Codes météo WMO (Open-Meteo). */
    internal fun condition(code: Int): String = when (code) {
        0 -> "Ciel dégagé"
        1 -> "Peu nuageux"
        2 -> "Partiellement nuageux"
        3 -> "Couvert"
        45, 48 -> "Brouillard"
        in 51..57 -> "Bruine"
        in 61..67 -> "Pluie"
        in 71..77 -> "Neige"
        in 80..82 -> "Averses"
        85, 86 -> "Averses de neige"
        in 95..99 -> "Orage"
        else -> "Météo"
    }
}
