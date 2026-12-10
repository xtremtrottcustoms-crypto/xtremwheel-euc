package com.xtremwheel.euc.voice

import android.content.Context
import com.xtremwheel.euc.WheelData
import org.koin.core.component.KoinComponent
import timber.log.Timber

/**
 * Mémorise la consommation réelle de chaque roue (en % de batterie par km) pour estimer
 * l'autonomie dès le début de la sortie suivante (Xtremwheel EUC).
 *
 * Appelé une fois par minute de roulage par le minuteur de [WheelData] : simple lecture des
 * valeurs déjà calculées, rien n'est envoyé à la roue. La valeur n'est enregistrée que lorsque la
 * sortie en cours est assez longue pour être fiable.
 */
object RangeLearner : KoinComponent {
    private const val PREFS = "xtremwheel_range"
    private const val KEY_RATE = "_pct_per_km"

    /** Distance et batterie consommée minimales pour enregistrer la consommation de la sortie. */
    private const val LEARN_MIN_KM = 5.0
    private const val LEARN_MIN_PCT = 4

    /** Consommation mémorisée (% par km) de la roue connectée, 0 si inconnue. */
    fun learnedRate(context: Context, mac: String?): Double {
        if (mac.isNullOrEmpty()) return 0.0
        return prefs(context).getFloat(mac + KEY_RATE, 0f).toDouble()
    }

    /** Une minute de roulage de plus : mémorise la consommation si la sortie est assez longue. */
    fun onRidingMinute() {
        // Conversation : records personnels et remarques spontanées (option), indépendant de la
        // mémorisation de la consommation ci-dessous.
        try {
            getKoin().getOrNull<Context>()?.let { VoiceChatSession.onRidingMinute(it) }
        } catch (e: Exception) {
            Timber.w(e, "[chat] minute de roulage")
        }
        try {
            val wd = WheelData.getInstance() ?: return
            val mac = wd.mac.orEmpty()
            if (mac.isEmpty()) return
            val km = wd.distanceFromStart / 1000.0
            val used = wd.averageBatteryConsumption
            if (km < LEARN_MIN_KM || used < LEARN_MIN_PCT) return
            val rate = used / km
            if (!VoiceQueries.plausibleRate(rate)) return
            val context = getKoin().getOrNull<Context>() ?: return
            prefs(context).edit().putFloat(mac + KEY_RATE, rate.toFloat()).apply()
            Timber.i("[range] consommation mémorisée %.2f %%/km (%.1f km, %.0f %%)", rate, km, used)
        } catch (e: Exception) {
            Timber.w(e, "[range] mémorisation impossible")
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
