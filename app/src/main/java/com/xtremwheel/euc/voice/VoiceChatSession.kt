package com.xtremwheel.euc.voice

import android.content.Context
import android.os.SystemClock
import com.xtremwheel.euc.AppConfig
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import timber.log.Timber
import java.util.Calendar
import kotlin.math.roundToInt

/**
 * État de la conversation avec l'assistant (Xtremwheel EUC) : fenêtre de conversation, dernière
 * réponse, records personnels, volume à la demande et remarques spontanées. La logique des
 * phrases est dans [VoiceChat] (code pur) ; ici seulement la mémoire et les réglages.
 *
 * Records (vitesse max, plus longue sortie) gardés sur le téléphone uniquement
 * (préférences « xtremwheel_voice_chat »), jamais envoyés ailleurs.
 */
object VoiceChatSession : KoinComponent {

    private val appConfig: AppConfig get() = get()

    private const val PREFS = "xtremwheel_voice_chat"
    private const val KEY_TOP = "best_top_kmh"
    private const val KEY_RIDE = "best_ride_km"

    /** Après une réponse, on peut enchaîner sans redire le nom pendant ce temps. */
    const val WINDOW_MS = 20_000L
    /** Saluer de nouveau avant ce délai → « Re ! ». */
    private const val RE_GREET_MS = 2 * 3600_000L
    private const val VOLUME_STEP = 10f

    private var windowUntil = 0L
    private var lastAnswer: String? = null
    private var lastQuery: VoiceQueries.Query? = null
    private var lastIntent: VoiceChat.Intent? = null
    private var lastGreetAt = 0L

    // État de la sortie en cours (remis à zéro à chaque nouvelle sortie).
    /** Records d'avant la sortie en cours (null = pas encore lus pour cette sortie). */
    private var baseline: VoiceChat.Records? = null
    private var recordAnnounced = false
    private var lastMilestone = 0
    private var welcomed = false
    private var pausesAnnounced = 0
    private var batteryStepsDone = mutableSetOf<Int>()
    /** « Tais-toi » : plus de remarques spontanées jusqu'à la fin de la sortie. */
    private var muted = false
    private var lastRidingSeconds = 0
    private var lastRideKm = 0.0

    fun enabled(): Boolean = safe(false) { appConfig.voiceChatEnabled }

    /** Tour de conversation prêt à être joué. */
    class Turn(val parsed: VoiceChat.Parsed, val greetingPrefix: Boolean)

    /**
     * Phrase adressée à l'assistant ? (nom prononcé, geste d'écoute [once] ou fenêtre ouverte).
     * Renvoie null sinon : les commandes et questions se comportent alors exactement comme avant.
     */
    fun turn(hypotheses: List<String>, once: Boolean): Turn? {
        if (!enabled()) return null
        val name = assistantName()
        val parsed = hypotheses.asSequence().map { VoiceChat.parse(it, name) }.firstOrNull { it.nameSaid }
            ?: VoiceChat.parse(hypotheses.firstOrNull() ?: return null, name)
        val windowOpen = SystemClock.elapsedRealtime() < windowUntil
        if (!windowOpen) { lastQuery = null; lastIntent = null }
        if (!parsed.nameSaid && !once && !windowOpen) return null
        return Turn(parsed, parsed.greeting)
    }

    /** Réponse de conversation à [turn] (texte à dire), ou null si la phrase n'en est pas. */
    fun answer(context: Context, turn: Turn): String? {
        val ctx = buildContext(context)
        val intent = VoiceChat.detect(turn.parsed, ctx) ?: return null
        val familiar = turn.parsed.familiar
        val style = VoiceChat.style(ctx, familiar)
        var text: String
        val derived = VoiceChat.derivedQuery(intent, ctx.lastQuery)
        when {
            derived != null -> {
                // « Et là ? », « et le max ? » : réponse de la question existante, mise à jour.
                text = VoiceQueries.answer(derived, ctx.snapshot)
                Timber.i("[chat] %s -> question %s", intent, derived)
                lastIntent = intent
                onQueryAnswered(derived, text)
                return VoiceChat.forSpeech(text)
            }
            intent == VoiceChat.Intent.VOLUME_UP || intent == VoiceChat.Intent.VOLUME_DOWN -> {
                val up = intent == VoiceChat.Intent.VOLUME_UP
                val old = safe(100f) { appConfig.ttsVolume }
                val new = (old + if (up) VOLUME_STEP else -VOLUME_STEP).coerceIn(MIN_VOLUME, MAX_VOLUME)
                if (new != old) safe(Unit) { appConfig.ttsVolume = new }
                text = VoiceChat.volumeReply(new.roundToInt(), limit = new == old, up = up)
            }
            else -> {
                val topic = if (intent == VoiceChat.Intent.OPINION)
                    VoiceQueries.match(listOf(turn.parsed.words.joinToString(" "))) else null
                text = VoiceChat.reply(intent, ctx, topic, familiar)
            }
        }
        if (intent == VoiceChat.Intent.SHUT_UP) muted = true
        if (intent == VoiceChat.Intent.GREETING || turn.greetingPrefix) lastGreetAt = System.currentTimeMillis()
        // « Salut X, ça va ? » : on rend le salut avant de répondre (« Yo ! » si on parle familier).
        if (turn.greetingPrefix && intent != VoiceChat.Intent.GREETING && intent != VoiceChat.Intent.WAKE &&
            style != VoiceChat.Style.SOBRE) {
            val who = ctx.riderName.trim().let { if (it.isEmpty()) "" else " $it" }
            val hello = when {
                ctx.greetedRecently -> "Re$who !"
                style == VoiceChat.Style.POTE -> "Yo$who !"
                else -> "Salut$who !"
            }
            text = "$hello $text"
        }
        Timber.i("[chat] %s -> %s", intent, text)
        lastIntent = intent
        if (intent != VoiceChat.Intent.REPEAT) remember(text)
        return VoiceChat.forSpeech(text)
    }

    /**
     * Message vocal d'ouverture de l'appli (voir [VoiceWelcome]). Compte comme un salut : un
     * « Salut X » juste après reçoit « Re ! ». N'ouvre pas la fenêtre de conversation.
     */
    fun openingGreeting(context: Context, hint: Boolean): String {
        val text = VoiceChat.openingGreeting(buildContext(context), hint)
        lastGreetAt = System.currentTimeMillis()
        lastAnswer = text
        Timber.i("[chat] ouverture -> %s", text)
        return VoiceChat.forSpeech(text)
    }

    /** Une question existante vient d'être répondue : mémorisée pour « répète », « c'est bien ? », « et là ? ». */
    fun onQueryAnswered(query: VoiceQueries.Query, text: String) {
        lastQuery = query
        if (lastIntent?.let { it != VoiceChat.Intent.AGAIN && it != VoiceChat.Intent.MORE_MAX && it != VoiceChat.Intent.MORE_AVG } != false)
            lastIntent = null
        remember(text)
    }

    private fun remember(text: String) {
        lastAnswer = text
        windowUntil = SystemClock.elapsedRealtime() + WINDOW_MS
    }

    private fun buildContext(context: Context): VoiceChat.Context {
        val snap = VoiceData.snapshot(context)
        val cal = Calendar.getInstance()
        return VoiceChat.Context(
            snapshot = snap,
            hour = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
            weekday = cal.get(Calendar.DAY_OF_WEEK),
            dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
            month = cal.get(Calendar.MONTH),
            riderName = safe("") { appConfig.voiceRiderName },
            assistantName = assistantName(),
            tone = VoiceChat.Tone.fromKey(safe("auto") { appConfig.voiceChatTone }),
            records = records(context, snap),
            lastAnswer = lastAnswer,
            lastQuery = lastQuery,
            lastIntent = lastIntent,
            greetedRecently = lastGreetAt > 0 && System.currentTimeMillis() - lastGreetAt < RE_GREET_MS,
        )
    }

    private fun assistantName(): String =
        safe(VoiceChat.DEFAULT_NAME) { appConfig.voiceAssistantName }.trim().ifEmpty { VoiceChat.DEFAULT_NAME }

    /** Nouvelle sortie : tout ce qui est « une fois par sortie » repart à zéro. */
    private fun resetRide() {
        baseline = null
        recordAnnounced = false
        lastMilestone = 0
        welcomed = false
        pausesAnnounced = 0
        batteryStepsDone = mutableSetOf()
        muted = false
        lastRidingSeconds = 0
        lastRideKm = 0.0
    }

    /**
     * Records d'avant la sortie (lus une fois par sortie), puis mise à jour des records
     * enregistrés avec la sortie en cours.
     */
    private fun records(context: Context, s: VoiceQueries.Snapshot): VoiceChat.Records {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = VoiceChat.Records(prefs.getFloat(KEY_TOP, 0f).toDouble(), prefs.getFloat(KEY_RIDE, 0f).toDouble())
        if (!s.connected) {
            // Roue déconnectée : la prochaine sortie repartira des records enregistrés.
            resetRide()
            return stored
        }
        // Compteurs de la sortie revenus en arrière : nouvelle sortie sans question entre les deux.
        if (s.ridingSeconds + 30 < lastRidingSeconds || s.rideKm + 0.05 < lastRideKm) resetRide()
        lastRidingSeconds = s.ridingSeconds
        lastRideKm = s.rideKm
        val before = baseline ?: stored.also { baseline = it }
        val top = maxOf(stored.topSpeedKmh, s.topSpeedKmh)
        val ride = maxOf(stored.longestRideKm, s.distanceKm)
        if (top != stored.topSpeedKmh || ride != stored.longestRideKm)
            prefs.edit().putFloat(KEY_TOP, top.toFloat()).putFloat(KEY_RIDE, ride.toFloat()).apply()
        return before
    }

    /**
     * Une minute de roulage (appelée avec la mémorisation de la consommation) : met les records à
     * jour et, si l'option « remarques spontanées » est activée (et pas de « tais-toi »), annonce
     * le départ, un record, un palier de 10 km, une heure de roulage ou un seuil de batterie.
     * Une seule remarque par minute.
     */
    fun onRidingMinute(context: Context) {
        if (!enabled()) return
        val snap = VoiceData.snapshot(context)
        val before = records(context, snap)
        if (!snap.connected) return
        if (batteryStepsDone.isEmpty() && !welcomed) {
            // Seuils déjà dépassés au départ : pas annoncés.
            VoiceChat.BATTERY_STEPS.filter { snap.battery <= it }.forEach { batteryStepsDone += it }
        }
        if (muted || !safe(false) { appConfig.voiceChatProactive }) { welcomed = true; return }
        val text = when {
            !welcomed -> { welcomed = true; VoiceChat.welcomeRemark(snap) }
            !recordAnnounced && VoiceChat.recordRemark(snap, before) != null -> {
                recordAnnounced = true
                VoiceChat.recordRemark(snap, before)
            }
            else -> {
                val hours = snap.ridingSeconds / 3600
                val step = VoiceChat.BATTERY_STEPS.firstOrNull { snap.battery <= it && it !in batteryStepsDone }
                val mile = VoiceChat.milestoneRemark(snap.rideKm, lastMilestone, snap)
                when {
                    step != null -> { batteryStepsDone += step; VoiceChat.batteryRemark(step, snap) }
                    hours > pausesAnnounced -> { pausesAnnounced = hours; VoiceChat.pauseRemark(hours) }
                    mile != null -> { lastMilestone = mile.first; mile.second }
                    else -> null
                }
            }
        } ?: return
        Timber.i("[chat] remarque : %s", text)
        VoiceSpeaker.say(context, VoiceChat.forSpeech(text))
    }

    private const val MIN_VOLUME = 10f
    private const val MAX_VOLUME = 100f

    private inline fun <T> safe(fallback: T, block: () -> T): T = try {
        block()
    } catch (e: Exception) {
        fallback
    }
}
