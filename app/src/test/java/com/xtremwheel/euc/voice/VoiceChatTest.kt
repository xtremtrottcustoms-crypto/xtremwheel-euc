package com.xtremwheel.euc.voice

import com.google.common.truth.Truth.assertThat
import com.xtremwheel.euc.voice.VoiceChat.Intent
import com.xtremwheel.euc.voice.VoiceQueries.Query
import com.xtremwheel.euc.voice.VoiceQueries.Snapshot
import org.junit.Before
import org.junit.Test
import kotlin.random.Random

class VoiceChatTest {

    private val riding = Snapshot(
        connected = true, battery = 76, pwm = 35.0, maxPwm = 62.0, speedKmh = 28.0,
        topSpeedKmh = 41.0, avgSpeedKmh = 24.0, voltage = 98.4, distanceKm = 18.2,
        wheelTempC = 38, maxWheelTempC = 41, ridingSeconds = 2700, rideKm = 18.2,
    )
    private val offline = Snapshot(connected = false)

    @Before
    fun setUp() {
        VoiceChat.random = Random(42)
    }

    private fun intent(text: String, ctx: VoiceChat.Context = VoiceChat.Context(riding)): Intent? =
        VoiceChat.detect(VoiceChat.parse(text, "X"), ctx)

    // ------------------------------------------------------------ nom

    @Test
    fun `le nom X est reconnu sous ses differentes ecritures`() {
        listOf("Salut X", "salut ix", "hey iks", "dis hix", "OK X").forEach {
            assertThat(VoiceChat.parse(it, "X").nameSaid).isTrue()
        }
        assertThat(VoiceChat.parse("quelle est ma batterie", "X").nameSaid).isFalse()
    }

    @Test
    fun `le nom n'est pas colle aux lettres suivantes`() {
        val p = VoiceChat.parse("X a combien est ma batterie", "X")
        assertThat(p.nameSaid).isTrue()
        assertThat(p.words).contains("batterie")
    }

    @Test
    fun `un nom personnalise est reconnu`() {
        assertThat(VoiceChat.parse("salut Jarvis comment vas-tu", "Jarvis").nameSaid).isTrue()
        assertThat(VoiceChat.parse("salut jarvi comment vas-tu", "Jarvis").nameSaid).isTrue()
        assertThat(VoiceChat.parse("salut X", "Jarvis").nameSaid).isFalse()
    }

    // ------------------------------------------------------------ intentions

    @Test
    fun `salutations et nom seul`() {
        assertThat(intent("Salut X")).isEqualTo(Intent.GREETING)
        assertThat(intent("bonsoir X")).isEqualTo(Intent.GREETING)
        assertThat(intent("X")).isEqualTo(Intent.WAKE)
    }

    @Test
    fun `comment vas-tu`() {
        assertThat(intent("salut X comment vas-tu")).isEqualTo(Intent.HOW_ARE_YOU)
        assertThat(intent("X ça va")).isEqualTo(Intent.HOW_ARE_YOU)
        assertThat(intent("X tu vas bien")).isEqualTo(Intent.HOW_ARE_YOU)
    }

    @Test
    fun `avis sur les performances`() {
        assertThat(intent("X que penses-tu de mes performances")).isEqualTo(Intent.OPINION)
        assertThat(intent("tu en penses quoi de ma sortie")).isEqualTo(Intent.OPINION)
        assertThat(intent("X est-ce que je roule bien")).isEqualTo(Intent.OPINION)
        assertThat(VoiceChat.isOpinion(VoiceChat.words("que penses-tu de ma vitesse"))).isTrue()
        // Une question simple reste une question (passe par VoiceQueries comme avant).
        assertThat(VoiceChat.isOpinion(VoiceChat.words("quelle est ma vitesse"))).isFalse()
        assertThat(VoiceChat.isOpinion(VoiceChat.words("batterie"))).isFalse()
    }

    @Test
    fun `autres intentions`() {
        assertThat(intent("X comment va ma roue")).isEqualTo(Intent.WHEEL_HEALTH)
        assertThat(intent("X je peux sortir")).isEqualTo(Intent.CAN_GO_OUT)
        assertThat(intent("X je peux accélérer")).isEqualTo(Intent.CAN_ACCELERATE)
        assertThat(intent("X raconte une blague")).isEqualTo(Intent.JOKE)
        assertThat(intent("X qui es-tu")).isEqualTo(Intent.WHO)
        assertThat(intent("X répète")).isEqualTo(Intent.REPEAT)
        assertThat(intent("merci X")).isEqualTo(Intent.THANKS)
        assertThat(intent("à plus X")).isEqualTo(Intent.BYE)
        assertThat(intent("bonne nuit X")).isEqualTo(Intent.BYE)
    }

    @Test
    fun `suites de conversation`() {
        val afterBattery = VoiceChat.Context(riding, lastQuery = Query.BATTERY)
        assertThat(intent("c'est bien", afterBattery)).isEqualTo(Intent.FOLLOW_UP)
        val afterHow = VoiceChat.Context(riding, lastIntent = Intent.HOW_ARE_YOU)
        assertThat(intent("très bien et toi", afterHow)).isEqualTo(Intent.MOOD_GOOD)
    }

    @Test
    fun `phrase inconnue apres le nom, rien sans le nom`() {
        assertThat(intent("X la tour eiffel")).isEqualTo(Intent.UNKNOWN)
        assertThat(intent("la tour eiffel")).isNull()
    }

    // ------------------------------------------------------------ réponses

    @Test
    fun `avis d'une sortie rapide avec les chiffres`() {
        val text = VoiceChat.reply(Intent.OPINION, VoiceChat.Context(riding))
        assertThat(text).contains("41")
        assertThat(text).contains("18 kilomètres")
        assertThat(text).doesNotContain("PWM max")
    }

    @Test
    fun `avis prudent si le PWM a ete haut`() {
        val text = VoiceChat.reply(Intent.OPINION, VoiceChat.Context(riding.copy(maxPwm = 84.0)))
        assertThat(text).contains("PWM max à 84")
        assertThat(text).contains("marge")
    }

    @Test
    fun `record de vitesse annonce`() {
        val ctx = VoiceChat.Context(riding, records = VoiceChat.Records(topSpeedKmh = 38.0, longestRideKm = 40.0))
        assertThat(VoiceChat.reply(Intent.OPINION, ctx)).contains("record")
    }

    @Test
    fun `avis sur un sujet precis`() {
        val text = VoiceChat.reply(Intent.OPINION, VoiceChat.Context(riding), Query.BATTERY)
        assertThat(text).contains("76 pour cent")
    }

    @Test
    fun `jamais d'encouragement a accelerer quand le PWM est haut`() {
        val text = VoiceChat.reply(Intent.CAN_ACCELERATE, VoiceChat.Context(riding.copy(pwm = 78.0)))
        assertThat(text).startsWith("Non")
    }

    @Test
    fun `roue chaude signalee`() {
        val text = VoiceChat.reply(Intent.WHEEL_HEALTH, VoiceChat.Context(riding.copy(wheelTempC = 72)))
        assertThat(text).contains("très chaude")
    }

    @Test
    fun `roue non connectee`() {
        assertThat(VoiceChat.reply(Intent.OPINION, VoiceChat.Context(offline))).contains("Connecte")
        assertThat(VoiceChat.reply(Intent.CAN_ACCELERATE, VoiceChat.Context(offline))).contains("Connecte")
    }

    @Test
    fun `prenom utilise dans le salut`() {
        val text = VoiceChat.reply(Intent.GREETING, VoiceChat.Context(riding, hour = 9, riderName = "Alex"))
        assertThat(text).contains("Alex")
    }

    @Test
    fun `repete redit la derniere reponse`() {
        val ctx = VoiceChat.Context(riding, lastAnswer = "Batterie, 76 pour cent.")
        assertThat(VoiceChat.reply(Intent.REPEAT, ctx)).isEqualTo("Batterie, 76 pour cent.")
    }

    @Test
    fun `pas deux fois la meme variante d'affilee`() {
        repeat(30) {
            val a = VoiceChat.reply(Intent.JOKE, VoiceChat.Context(riding))
            val b = VoiceChat.reply(Intent.JOKE, VoiceChat.Context(riding))
            assertThat(a).isNotEqualTo(b)
        }
    }

    @Test
    fun `meteo pluvieuse deconseillee`() {
        val rainy = riding.copy(weatherEnabled = true, weather = VoiceQueries.WeatherInfo(12.0, 63, 10.0, false))
        assertThat(VoiceChat.reply(Intent.CAN_GO_OUT, VoiceChat.Context(rainy))).contains("pleut")
    }

    @Test
    fun `remarques spontanees`() {
        assertThat(VoiceChat.recordRemark(riding, VoiceChat.Records(topSpeedKmh = 38.0))).contains("record")
        assertThat(VoiceChat.recordRemark(riding, VoiceChat.Records(topSpeedKmh = 45.0))).isNull()
        assertThat(VoiceChat.recordRemark(riding, VoiceChat.Records())).isNull()
        val first = VoiceChat.milestoneRemark(10.4, 0, riding)
        assertThat(first?.first).isEqualTo(10)
        assertThat(VoiceChat.milestoneRemark(12.0, 10, riding)).isNull()
        assertThat(VoiceChat.milestoneRemark(20.1, 10, riding)?.first).isEqualTo(20)
    }

    // ------------------------------------------------------------ langage familier

    @Test
    fun `salutations familieres comprises`() {
        assertThat(intent("yo X")).isEqualTo(Intent.GREETING)
        assertThat(intent("wesh X")).isEqualTo(Intent.GREETING)
        assertThat(intent("yo X bien ou quoi")).isEqualTo(Intent.HOW_ARE_YOU)
        assertThat(intent("X ça dit quoi")).isEqualTo(Intent.HOW_ARE_YOU)
        assertThat(intent("X quoi de neuf")).isEqualTo(Intent.HOW_ARE_YOU)
        assertThat(intent("X la forme")).isEqualTo(Intent.HOW_ARE_YOU)
        assertThat(intent("X tranquille")).isEqualTo(Intent.HOW_ARE_YOU)
        assertThat(intent("re X")).isEqualTo(Intent.GREETING)
    }

    @Test
    fun `familier repere et mots de remplissage ignores`() {
        assertThat(VoiceChat.parse("yo X bien ou quoi", "X").familiar).isTrue()
        assertThat(VoiceChat.parse("salut X frérot", "X").familiar).isTrue()
        assertThat(VoiceChat.parse("bonjour X comment allez-vous", "X").familiar).isFalse()
        val p = VoiceChat.parse("euh X du coup genre comment va ma roue", "X")
        assertThat(p.words).containsExactly("comment", "va", "ma", "roue").inOrder()
        assertThat(VoiceChat.detect(p, VoiceChat.Context(riding))).isEqualTo(Intent.WHEEL_HEALTH)
    }

    @Test
    fun `remerciements et departs familiers`() {
        assertThat(intent("merci frérot X")).isEqualTo(Intent.THANKS)
        assertThat(intent("X t'es un bon")).isEqualTo(Intent.THANKS)
        assertThat(intent("X trop fort")).isEqualTo(Intent.THANKS)
        assertThat(intent("X on se capte")).isEqualTo(Intent.BYE)
        assertThat(intent("X je file")).isEqualTo(Intent.BYE)
    }

    @Test
    fun `ton automatique en miroir, pote et sobre`() {
        val auto = VoiceChat.Context(riding, hour = 15)
        assertThat(VoiceChat.style(auto, familiar = true)).isEqualTo(VoiceChat.Style.POTE)
        assertThat(VoiceChat.style(auto, familiar = false)).isEqualTo(VoiceChat.Style.STANDARD)
        assertThat(VoiceChat.style(auto.copy(tone = VoiceChat.Tone.SOBRE), familiar = true)).isEqualTo(VoiceChat.Style.SOBRE)
        assertThat(VoiceChat.style(auto.copy(tone = VoiceChat.Tone.POTE), familiar = false)).isEqualTo(VoiceChat.Style.POTE)
        val pote = (1..10).map { VoiceChat.reply(Intent.GREETING, VoiceChat.Context(offline, hour = 15), familiar = true) }
        assertThat(pote.any { it.startsWith("Yo") || it.startsWith("Wesh") || it.contains("frérot") }).isTrue()
        val sobre = VoiceChat.reply(Intent.HOW_ARE_YOU, VoiceChat.Context(riding, tone = VoiceChat.Tone.SOBRE))
        assertThat(sobre).isEqualTo("Ça va. Batterie 76 pour cent.")
        assertThat(VoiceChat.Tone.fromKey("inconnu")).isEqualTo(VoiceChat.Tone.AUTO)
    }

    @Test
    fun `re apres un premier salut`() {
        val text = VoiceChat.reply(Intent.GREETING, VoiceChat.Context(offline, greetedRecently = true))
        assertThat(text).startsWith("Re")
    }

    // ------------------------------------------------------------ créateur

    @Test
    fun `createur et creation`() {
        assertThat(intent("X qui est ton créateur")).isEqualTo(Intent.CREATOR)
        assertThat(intent("X qui t'a créé")).isEqualTo(Intent.CREATOR)
        assertThat(intent("X qui t'a fait")).isEqualTo(Intent.CREATOR)
        assertThat(intent("X tu connais Psyko")).isEqualTo(Intent.CREATOR)
        assertThat(intent("X comment tu as été créé")).isEqualTo(Intent.HOW_MADE)
        val creator = VoiceChat.reply(Intent.CREATOR, VoiceChat.Context(riding))
        assertThat(creator).contains("XtremTrott")
        assertThat(creator).contains("Psyko")
        val how = VoiceChat.reply(Intent.HOW_MADE, VoiceChat.Context(riding))
        assertThat(how).contains("WheelLog")
        assertThat(how).contains("XtremTrott")
    }

    @Test
    fun `le createur est reconnu par son prenom`() {
        assertThat(VoiceChat.isCreator("Psyko")).isTrue()
        assertThat(VoiceChat.isCreator("XtremTrott")).isTrue()
        assertThat(VoiceChat.isCreator("Alex")).isFalse()
        assertThat(VoiceChat.reply(Intent.CREATOR, VoiceChat.Context(riding, riderName = "Psyko"))).contains("Psyko")
    }

    @Test
    fun `prononciation des noms`() {
        assertThat(VoiceChat.forSpeech("Créé par XtremTrott pour Xtremwheel")).isEqualTo("Créé par Extrême Trott pour Extrême Wheel")
    }

    // ------------------------------------------------------------ ressentis et suites

    @Test
    fun `ressentis du rider`() {
        assertThat(intent("X je suis crevé")).isEqualTo(Intent.FEEL_TIRED)
        assertThat(intent("X j'ai froid")).isEqualTo(Intent.FEEL_COLD)
        assertThat(intent("X ça caille")).isEqualTo(Intent.FEEL_COLD)
        assertThat(intent("X j'ai eu peur")).isEqualTo(Intent.FEEL_SCARED)
        assertThat(VoiceChat.hasPriority(VoiceChat.words("j'ai froid"))).isTrue()
        assertThat(VoiceChat.hasPriority(VoiceChat.words("quelle température"))).isFalse()
        assertThat(VoiceChat.reply(Intent.FEEL_TIRED, VoiceChat.Context(riding))).contains("45 minutes")
    }

    @Test
    fun `motivation et retour`() {
        assertThat(intent("X motive-moi")).isEqualTo(Intent.MOTIVATE)
        assertThat(intent("X allez on y va")).isEqualTo(Intent.MOTIVATE)
        assertThat(intent("X je rentre")).isEqualTo(Intent.GOING_HOME)
        assertThat(VoiceChat.reply(Intent.GOING_HOME, VoiceChat.Context(riding))).contains("Bilan")
    }

    @Test
    fun `et la, et le max, et en moyenne`() {
        val afterPwm = VoiceChat.Context(riding, lastQuery = Query.PWM)
        assertThat(intent("et là", afterPwm)).isEqualTo(Intent.AGAIN)
        assertThat(intent("et le max", afterPwm)).isEqualTo(Intent.MORE_MAX)
        assertThat(intent("et en moyenne", afterPwm)).isEqualTo(Intent.MORE_AVG)
        assertThat(VoiceChat.derivedQuery(Intent.MORE_MAX, Query.PWM)).isEqualTo(Query.PWM_MAX)
        assertThat(VoiceChat.derivedQuery(Intent.MORE_MAX, Query.SPEED)).isEqualTo(Query.SPEED_MAX)
        assertThat(VoiceChat.derivedQuery(Intent.AGAIN, Query.BATTERY)).isEqualTo(Query.BATTERY)
        assertThat(VoiceChat.derivedQuery(Intent.MORE_AVG, null)).isNull()
        // Sans question avant : pas de suite.
        assertThat(intent("et le max", VoiceChat.Context(riding))).isNotEqualTo(Intent.MORE_MAX)
    }

    // ------------------------------------------------------------ petits plus

    @Test
    fun `silence, volume, heure, date`() {
        assertThat(intent("X tais-toi")).isEqualTo(Intent.SHUT_UP)
        assertThat(intent("X chut")).isEqualTo(Intent.SHUT_UP)
        assertThat(intent("X parle plus fort")).isEqualTo(Intent.VOLUME_UP)
        assertThat(intent("X moins fort")).isEqualTo(Intent.VOLUME_DOWN)
        assertThat(intent("X il est quelle heure")).isEqualTo(Intent.TIME)
        assertThat(intent("X on est quel jour")).isEqualTo(Intent.DATE)
        assertThat(VoiceChat.reply(Intent.TIME, VoiceChat.Context(riding, hour = 14, minute = 32))).isEqualTo("Il est 14 heures 32.")
        assertThat(VoiceChat.reply(Intent.DATE, VoiceChat.Context(riding, weekday = 3, dayOfMonth = 8, month = 11)))
            .isEqualTo("On est mardi 8 décembre.")
        assertThat(VoiceChat.volumeReply(100, limit = true, up = true)).contains("maximum")
    }

    @Test
    fun `personnalite`() {
        assertThat(intent("X t'as quel âge")).isEqualTo(Intent.AGE)
        assertThat(intent("X t'es une IA")).isEqualTo(Intent.AI)
        assertThat(intent("X tu m'aimes")).isEqualTo(Intent.LOVE)
        assertThat(intent("X t'es nul")).isEqualTo(Intent.INSULT)
    }

    // ------------------------------------------------------------ message d'ouverture

    @Test
    fun `message d'ouverture - prenom, meteo, astuce`() {
        val sunny = offline.copy(weather = VoiceQueries.WeatherInfo(14.2, 0, 8.0, false), weatherEnabled = true)
        val text = VoiceChat.openingGreeting(VoiceChat.Context(sunny, hour = 10, riderName = "Alex"), hint = true)
        assertThat(text).contains("Alex")
        assertThat(text).contains("14 degrés")
        assertThat(text).endsWith("Appuie sur le micro pour me parler.")
        val noHint = VoiceChat.openingGreeting(VoiceChat.Context(sunny, hour = 10), hint = false)
        assertThat(noHint).doesNotContain("micro")
    }

    @Test
    fun `message d'ouverture - pluie, meteo ancienne, sobre, roue connectee`() {
        val rain = offline.copy(weather = VoiceQueries.WeatherInfo(9.0, 63, 10.0, false))
        assertThat(VoiceChat.openingGreeting(VoiceChat.Context(rain, hour = 15), false)).contains("Il pleut")
        val stale = offline.copy(weather = VoiceQueries.WeatherInfo(9.0, 0, 10.0, true))
        assertThat(VoiceChat.openingGreeting(VoiceChat.Context(stale, hour = 15), false)).doesNotContain("degrés")
        assertThat(VoiceChat.openingGreeting(VoiceChat.Context(offline, tone = VoiceChat.Tone.SOBRE), false)).isEqualTo("Salut.")
        assertThat(VoiceChat.openingGreeting(VoiceChat.Context(riding, hour = 15), false)).contains("76 pour cent")
        val pote = (1..6).map { VoiceChat.openingGreeting(VoiceChat.Context(offline, tone = VoiceChat.Tone.POTE), false) }
        assertThat(pote.all { it.startsWith("Yo") || it.startsWith("Wesh") || it.startsWith("Salut frérot") }).isTrue()
    }

    @Test
    fun `message d'ouverture seulement apres 30 minutes d'absence`() {
        val now = 10_000_000_000L
        assertThat(VoiceWelcome.shouldGreet(now, 0L)).isTrue()
        assertThat(VoiceWelcome.shouldGreet(now, now - 5 * 60_000L)).isFalse()
        assertThat(VoiceWelcome.shouldGreet(now, now - VoiceWelcome.ABSENCE_MS)).isTrue()
        // Horloge du téléphone reculée : on salue plutôt que de rester muet à jamais.
        assertThat(VoiceWelcome.shouldGreet(now, now + 60_000L)).isTrue()
    }

    @Test
    fun `remarques spontanees supplementaires`() {
        assertThat(VoiceChat.welcomeRemark(riding)).contains("76")
        assertThat(VoiceChat.pauseRemark(1)).contains("heure")
        assertThat(VoiceChat.pauseRemark(2)).contains("2 heures")
        assertThat(VoiceChat.batteryRemark(30, riding)).contains("30")
    }
}
