package com.xtremwheel.euc.shared

import java.util.*

enum class WearPage {
    Main,
    PWM,
    Temperature,
    Current,
    Voltage,
    Power,
    Distance,
    /** Trace GPS au style HUD (position lue par la montre). Toujours en dernier : ordre des pages. */
    Trace;

    infix fun and(other: WearPage): WearPages = WearPages.of(this, other)

    companion object {
        private const val separator = ";"

        fun serialize(set: WearPages): String {
            return set.joinToString(separator)
        }

        fun deserialize(value: String): WearPages {
            val names = value.split(separator)
            val r = WearPages.noneOf(WearPage::class.java)
            // Nom inconnu (page ajoutée par une version plus récente) : ignoré au lieu de planter.
            names.forEach { name -> entries.firstOrNull { it.name == name }?.let { r.add(it) } }
            return r
        }
    }
}

typealias WearPages = EnumSet<WearPage>

infix fun WearPages.and(other: WearPage): WearPages {
    this.add(other)
    return this
}

fun WearPages.serialize(): String {
    return WearPage.serialize(this)
}

fun WearPages.deserialize(value: String): WearPages {
    return WearPage.deserialize(value)
}