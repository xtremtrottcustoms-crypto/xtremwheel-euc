package com.xtremwheel.euc.voice

import com.xtremwheel.euc.voice.VoiceQueries.Query
import com.xtremwheel.euc.voice.VoiceQueries.Snapshot
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Conversation naturelle avec l'assistant « X » (Xtremwheel EUC) : salutations (y compris en
 * langage familier : « yo », « bien ou quoi »), avis sur la sortie, ressentis du rider, état de la
 * roue en phrases, heure, créateur, blagues…
 *
 * Code pur, sans Android ni réseau (testé dans VoiceChatTest). Couche AJOUTÉE par-dessus les
 * commandes et questions existantes : appelée par VoiceCommands seulement quand on s'adresse à
 * l'assistant (son nom, geste d'écoute ou fenêtre de conversation ouverte), elle ne fait que
 * parler et n'envoie jamais rien à la roue.
 *
 * Créateur de l'assistant et de l'application : XtremTrott, alias Psyko (Xtremwheel), à partir du
 * projet libre WheelLog (GPL v3).
 */
object VoiceChat {

    enum class Intent {
        /** Seulement le nom (« X ? »). */
        WAKE,
        GREETING, HOW_ARE_YOU,
        /** Réponse à « et toi ? » / « ça va bien » juste après « comment vas-tu ». */
        MOOD_GOOD,
        /** « Que penses-tu de mes perfs / de ma batterie ? », « je roule bien ? ». */
        OPINION,
        WHEEL_HEALTH, CAN_GO_OUT, CAN_ACCELERATE,
        /** « C'est bien ? » après une réponse : avis sur la dernière valeur donnée. */
        FOLLOW_UP,
        /** « Et là ? » : la dernière question, valeur mise à jour. */
        AGAIN,
        /** « Et le max ? » / « et en moyenne ? » après une question. */
        MORE_MAX, MORE_AVG,
        /** Ressentis du rider. */
        FEEL_TIRED, FEEL_COLD, FEEL_SCARED,
        MOTIVATE, GOING_HOME,
        /** « Tais-toi » : plus de remarques spontanées jusqu'à la fin de la sortie. */
        SHUT_UP,
        VOLUME_UP, VOLUME_DOWN,
        TIME, DATE,
        REPEAT, WHO, CREATOR, HOW_MADE, AGE, AI, LOVE, JOKE, INSULT, THANKS, BYE,
        /** Nom prononcé mais phrase non comprise. */
        UNKNOWN,
    }

    /** Ton choisi dans les réglages ; AUTO = familier si on lui parle familier. */
    enum class Tone(val key: String) {
        AUTO("auto"), POTE("pote"), SOBRE("sobre");

        companion object {
            fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: AUTO
        }
    }

    /** Registre de la réponse. */
    enum class Style { STANDARD, POTE, SOBRE }

    /** Records personnels mémorisés AVANT la sortie en cours (0 = inconnu). */
    data class Records(val topSpeedKmh: Double = 0.0, val longestRideKm: Double = 0.0)

    /** Ce que l'assistant sait au moment de répondre. */
    data class Context(
        val snapshot: Snapshot,
        /** Heure locale (0..23) et minutes. */
        val hour: Int = 12,
        val minute: Int = 0,
        /** Jour de la semaine (1 = dimanche … 7 = samedi, comme Calendar), jour du mois, mois (0..11). */
        val weekday: Int = 0,
        val dayOfMonth: Int = 0,
        val month: Int = 0,
        val riderName: String = "",
        val assistantName: String = DEFAULT_NAME,
        val tone: Tone = Tone.AUTO,
        val records: Records = Records(),
        /** Dernière réponse dite (pour « répète »). */
        val lastAnswer: String? = null,
        /** Dernière question à laquelle on a répondu (pour « c'est bien ? », « et là ? »). */
        val lastQuery: Query? = null,
        /** Dernière intention de conversation (pour « et toi ? »). */
        val lastIntent: Intent? = null,
        /** Déjà salué il y a peu (moins de 2 h) : « Re ! ». */
        val greetedRecently: Boolean = false,
    )

    /** Phrase analysée : nom prononcé ? mots restants une fois le nom, l'appel et les « euh » retirés. */
    data class Parsed(
        val nameSaid: Boolean,
        val words: List<String>,
        val greeting: Boolean,
        /** Langage familier repéré (« yo », « frérot », « bien ou quoi »…). */
        val familiar: Boolean = false,
    )

    const val DEFAULT_NAME = "X"

    /** Créateur (écrit) ; [forSpeech] donne la prononciation pour la synthèse vocale. */
    const val CREATOR = "XtremTrott"
    const val CREATOR_ALIAS = "Psyko"
    const val BRAND = "Xtremwheel"

    /** Façons dont la reconnaissance vocale écrit « X ». */
    private val xSpellings = setOf("x", "ix", "iks", "ics", "ixe", "hix", "hixe", "ex", "xe", "icks", "hicks")
    private val callWords = setOf("salut", "hey", "he", "eh", "ok", "okay", "dis", "bonjour", "bonsoir",
        "coucou", "hello", "yo", "wesh", "wsh", "allo", "oh", "ho", "hep", "re")
    private val greetWords = setOf("salut", "bonjour", "bonsoir", "coucou", "hello", "yo", "wesh", "wsh", "hey", "allo", "re")
    /** Mots qui n'apportent rien au sens (retirés avant l'analyse). */
    private val fillers = setOf("euh", "heu", "hum", "hmm", "genre", "steuplait", "stp", "svp", "putain", "merde",
        "punaise", "bordel", "mdr", "lol", "bah", "ben", "voila", "wallah", "frere", "frero", "frerot", "gros",
        "bro", "brother", "reuf", "poto", "pote", "mec", "gars", "frangin", "boss", "chef")
    /** Marques de langage familier. */
    private val familiarWords = setOf("yo", "wesh", "wsh", "bro", "frero", "frerot", "frere", "gros", "reuf", "poto",
        "pote", "mec", "gars", "frangin", "cimer", "ouais", "ouai", "kiffe", "kif", "ouf", "chill", "steuplait",
        "putain", "mdr", "capte", "bisous", "tranquille", "tranquillou", "tranquilou", "wallah", "grave", "trop")
    private val creatorNames = setOf("psyko", "psycho", "psyco", "xtremtrott", "extremtrott", "xtremwheel", "extremwheel")
    private val creationWords = setOf("createur", "creatrice", "cree", "creer", "crees", "creation", "fabrique",
        "fabriquer", "concu", "concepteur", "developpe", "developpeur", "invente", "inventeur", "programme",
        "programmeur", "pere", "papa", "auteur", "maker", "construit")

    /** Générateur des variantes (remplaçable dans les tests). */
    var random: Random = Random.Default
    private val lastVariant = mutableMapOf<String, Int>()

    // ------------------------------------------------------------------ analyse

    /** Mots normalisés d'une hypothèse (même découpage que les questions). */
    internal fun words(text: String) = VoiceQueries.words(text)

    /** Le nom de l'assistant est-il dans ces mots ? Renvoie sa position, ou -1. */
    internal fun nameIndex(words: List<String>, assistantName: String): Int {
        val name = VoiceKeywords.normalize(assistantName).split(' ').filter { it.isNotEmpty() }
        if (name.isEmpty() || name == listOf("x")) return words.indexOfFirst { it in xSpellings }
        if (name.size == 1) return words.indexOfFirst { VoiceKeywords.wordMatches(it, name[0]) }
        return VoiceKeywords.indexOf(words, name.joinToString(" "))
    }

    /** Analyse une hypothèse : retire le nom, les mots d'appel (« salut », « dis »…) et les « euh ». */
    fun parse(text: String, assistantName: String): Parsed {
        // Nom cherché AVANT le recollage des lettres épelées (« x a » ne doit pas devenir « xa »).
        val raw = VoiceKeywords.normalize(text).split(' ').filter { it.isNotEmpty() }
        val idx = nameIndex(raw, assistantName)
        val nameLen = if (idx < 0) 0 else
            VoiceKeywords.normalize(assistantName).split(' ').count { it.isNotEmpty() }.coerceAtLeast(1)
        val kept = if (idx < 0) raw else raw.filterIndexed { i, _ -> i < idx || i >= idx + nameLen }
        val all = words(kept.joinToString(" "))
        val familiar = all.any { it in familiarWords } || seq(all, "bien", "ou", "quoi") ||
            seq(all, "ca", "dit", "quoi") || seq(all, "quoi", "de", "neuf")
        val rest = removePairs(all.filter { it !in fillers })
        val greeting = rest.any { it in greetWords }
        // Mots d'appel en tête seulement (« dis X, … ») : « ok » ou « salut » en fin de phrase restent.
        val trimmed = rest.dropWhile { it in callWords }
        return Parsed(idx >= 0, trimmed, greeting, familiar)
    }

    /** Retire « du coup », « en fait », « s'il te plaît », « mon » devant un surnom déjà retiré. */
    private fun removePairs(w: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < w.size) {
            val a = w[i]
            val b = w.getOrNull(i + 1)
            when {
                a == "du" && b == "coup" -> i += 2
                a == "en" && b == "fait" -> i += 2
                a == "s" && b == "il" -> i += if (w.getOrNull(i + 3) == "plait") 4 else 1
                a == "sil" && w.getOrNull(i + 2) == "plait" -> i += 3
                else -> { out += a; i++ }
            }
        }
        return out
    }

    private fun seq(w: List<String>, vararg s: String): Boolean {
        if (w.size < s.size) return false
        for (i in 0..w.size - s.size) if (s.indices.all { w[i + it] == s[it] }) return true
        return false
    }

    /** Tournure d'opinion : passe AVANT les questions (sinon « vitesse » répondrait la valeur seule). */
    fun isOpinion(words: List<String>): Boolean {
        fun has(vararg s: String) = s.any { it in words }
        if (has("pense", "penses", "pensez", "avis")) return true
        if (words.any { it.startsWith("perf") }) return true
        val roul = words.any { it.startsWith("roul") }
        if (roul && has("bien", "mal", "comment")) return true
        if (has("bon", "nul", "fort") && has("suis", "etais")) return true
        return false
    }

    /** Ressenti (« j'ai froid », « je suis crevé ») : passe aussi avant les questions (« froid »). */
    fun isFeeling(words: List<String>): Boolean = feeling(words) != null

    private fun feeling(w: List<String>): Intent? {
        fun has(vararg s: String) = s.any { it in w }
        if (has("fatigue", "fatiguee", "creve", "crevee", "epuise", "epuisee", "naze", "claque", "lessive", "ko"))
            return Intent.FEEL_TIRED
        if (has("mort", "morte") && has("suis")) return Intent.FEEL_TIRED
        if (has("caille", "glagla", "gele", "gelee", "congele") ||
            (has("froid") && has("j", "ai", "suis", "on", "trop", "jai")))
            return Intent.FEEL_COLD
        if (has("peur", "flippe", "flipper", "flipe", "frayeur", "trouille") ||
            (has("failli") && w.any { it.startsWith("tomb") || it.startsWith("chut") }))
            return Intent.FEEL_SCARED
        return null
    }

    /** Phrases à traiter avant les questions existantes (opinion, ressenti). */
    fun hasPriority(words: List<String>) = isOpinion(words) || isFeeling(words)

    /**
     * Intention de la phrase (mots déjà débarrassés du nom), ou null si ce n'est pas de la
     * conversation. [ctx] sert aux suites (« c'est bien ? », « et toi ? », « et là ? »).
     */
    fun detect(p: Parsed, ctx: Context): Intent? {
        val w = p.words
        fun has(vararg s: String) = s.any { it in w }
        fun hasPrefix(vararg s: String) = w.any { word -> s.any { word.startsWith(it) } }
        if (w.isEmpty()) return if (p.greeting) Intent.GREETING else if (p.nameSaid) Intent.WAKE else null

        // Créateur : « qui est ton créateur », « qui t'a créé », « comment tu as été créé », « tu connais Psyko ? »
        val creation = w.any { it in creationWords } || (has("qui") && has("ta", "t") && has("fait", "code"))
        val creatorName = w.any { it in creatorNames } || seq(w, "xtrem", "trott") || seq(w, "extreme", "trott")
        if (creation || creatorName) {
            return if (has("comment", "quand", "pourquoi") || (has("ne") && has("es"))) Intent.HOW_MADE else Intent.CREATOR
        }
        if (isOpinion(w)) return Intent.OPINION
        feeling(w)?.let { return it }
        if (has("chut", "silence", "tais", "taire", "gueule") || (has("ferme") && has("la")) ||
            (has("arrete", "arretes") && hasPrefix("parl")))
            return Intent.SHUT_UP
        val loud = has("fort", "son", "volume")
        if (loud && has("moins", "baisse", "baisser", "baisses")) return Intent.VOLUME_DOWN
        if (loud && has("plus", "monte", "monter", "montes", "augmente")) return Intent.VOLUME_UP
        if (has("heure") && !hasPrefix("kilometre", "mile")) return Intent.TIME
        if ((has("jour", "date") && has("quel", "quelle", "sommes", "on", "est")) || has("aujourdhui") && has("quel"))
            return Intent.DATE
        if (has("repete", "repeter", "redis", "pardon") || (w.size <= 2 && has("quoi", "hein", "comment")))
            return Intent.REPEAT
        if (ctx.lastQuery != null && w.size <= 4) {
            if ((has("et") && has("la", "maintenant")) || (w.size <= 2 && has("encore", "maintenant")))
                return Intent.AGAIN
            if (has("max", "maxi", "maximum", "pointe", "record")) return Intent.MORE_MAX
            if (has("moyenne", "moyen")) return Intent.MORE_AVG
        }
        if (has("blague", "blagues", "drole", "rigoler", "rire", "marrer")) return Intent.JOKE
        if (has("age") || (has("ans") && has("quel", "combien", "as"))) return Intent.AGE
        if (has("ia", "robot", "intelligence", "artificielle", "humain", "vivant")) return Intent.AI
        if (w.any { it.startsWith("aime") } && has("tu", "m", "me", "moi")) return Intent.LOVE
        if ((has("qui") && has("es", "etes", "est")) || has("appelles", "appelle", "presente", "presenter", "nom"))
            return Intent.WHO
        if (has("roue", "machine", "monocycle", "gyroroue", "becane") && has("va", "etat", "sante", "comment", "forme"))
            return Intent.WHEEL_HEALTH
        if (hasPrefix("acceler") || (has("vite") && has("plus")) || has("pousser", "envoyer", "gaz"))
            return Intent.CAN_ACCELERATE
        if (has("motive", "motiver", "motivation", "go") || seq(w, "on", "y", "va") || seq(w, "c", "est", "parti") ||
            (has("allez") && w.size <= 3))
            return Intent.MOTIVATE
        if ((has("rentre", "rentrer", "rentrons", "maison") && has("je", "on", "vais", "nous", "j")) ||
            (has("fini", "termine") && has("j", "ai", "c", "est", "jai")))
            return Intent.GOING_HOME
        if (has("sortir", "beau") || ((has("peux", "puis", "on") && hasPrefix("roul", "part")) && !has("combien", "encore")))
            return Intent.CAN_GO_OUT
        // Suite d'une réponse : « c'est bien ? », « c'est grave ? », « ça suffit ? »
        if (ctx.lastQuery != null && w.size <= 5 &&
            (has("bien", "bon", "grave", "normal", "suffisant", "assez", "beaucoup", "trop", "correct", "ok") ||
                (has("ca") && has("suffit"))))
            return Intent.FOLLOW_UP
        if (ctx.lastIntent == Intent.HOW_ARE_YOU && w.size <= 5 &&
            has("bien", "super", "nickel", "top", "impeccable", "tranquille", "pas", "moi", "toi", "forme", "tranquillou", "oui", "ouais"))
            return Intent.MOOD_GOOD
        if ((has("ca") && has("va", "dit", "roule", "gaze", "baigne")) || has("vas", "forme", "patate", "neuf") ||
            seq(w, "bien", "ou", "quoi") || (w.size <= 2 && has("tranquille", "tranquillou", "tranquilou")) ||
            (has("comment") && has("tu", "allez", "vous")))
            return Intent.HOW_ARE_YOU
        if (has("nul", "idiot", "con", "debile", "stupide", "bouffon", "bete") && has("t", "es", "tu", "vraiment"))
            return Intent.INSULT
        if (w.size <= 5 && (has("merci", "cimer", "genial", "parfait", "cool", "top", "super", "nickel", "meilleur") ||
                (has("bon") && has("es", "un")) || (has("fort") && has("trop"))))
            return Intent.THANKS
        if (has("revoir", "bye", "ciao", "tchao", "bientot", "nuit", "adieu", "capte", "bisous", "bises") ||
            (has("a") && has("plus", "tout", "toute")) || (has("file") && has("je")) || (has("casse") && has("me")))
            return Intent.BYE
        if (p.greeting && w.size <= 3) return Intent.GREETING
        return if (p.nameSaid) Intent.UNKNOWN else null
    }

    /** Question existante à répondre pour « et là ? », « et le max ? », « et en moyenne ? ». */
    fun derivedQuery(intent: Intent, last: Query?): Query? = when (intent) {
        Intent.AGAIN -> last
        Intent.MORE_MAX -> when (last) {
            Query.PWM, Query.PWM_MAX -> Query.PWM_MAX
            Query.WHEEL_TEMP -> Query.WHEEL_TEMP
            null -> null
            else -> Query.SPEED_MAX
        }
        Intent.MORE_AVG -> if (last == null) null else Query.SPEED_AVG
        else -> null
    }

    /** Registre de la réponse : réglage, sinon celui de l'utilisateur. */
    fun style(ctx: Context, familiar: Boolean): Style = when (ctx.tone) {
        Tone.POTE -> Style.POTE
        Tone.SOBRE -> Style.SOBRE
        Tone.AUTO -> if (familiar) Style.POTE else Style.STANDARD
    }

    // ------------------------------------------------------------------ réponses

    /**
     * Réponse parlée à [intent]. [topic] : sujet de l'avis (« que penses-tu de ma batterie »).
     * [familiar] : l'utilisateur parle familier (ton AUTO → réponse familière).
     */
    fun reply(intent: Intent, ctx: Context, topic: Query? = null, familiar: Boolean = false): String {
        val s = ctx.snapshot
        val st = style(ctx, familiar)
        val name = ctx.riderName.trim()
        val toName = if (name.isEmpty()) "" else " $name"
        val boss = isCreator(name)
        return when (intent) {
            Intent.WAKE -> say("wake", st, listOf("Oui$toName ?", "Je t'écoute$toName.", "Présent !", "Dis-moi tout."),
                pote = listOf("Ouais$toName ?", "Vas-y, je t'écoute.", "Présent, chef !", "Dis-moi tout, frérot."),
                sobre = listOf("Oui ?", "J'écoute."))
            Intent.GREETING -> greeting(ctx, toName, s, st, boss)
            Intent.HOW_ARE_YOU -> howAreYou(s, st)
            Intent.MOOD_GOOD -> say("mood", st, listOf("Tant mieux ! On roule ?", "Parfait, alors profite de la route.",
                "Super, ça fait plaisir."),
                pote = listOf("Trop bien ! On envoie ?", "Ça fait plaisir, frérot.", "Nickel ! Allez, on roule."),
                sobre = listOf("Tant mieux."))
            Intent.OPINION -> opinion(ctx, topic, st)
            Intent.WHEEL_HEALTH -> health(s, st)
            Intent.CAN_GO_OUT -> canGoOut(s, st)
            Intent.CAN_ACCELERATE -> canAccelerate(s)
            Intent.FOLLOW_UP -> ctx.lastQuery?.let { comment(it, s) } ?: "Ça me paraît correct."
            Intent.AGAIN, Intent.MORE_MAX, Intent.MORE_AVG ->
                derivedQuery(intent, ctx.lastQuery)?.let { VoiceQueries.answer(it, s) }
                    ?: "Demande-moi d'abord une valeur, la batterie par exemple."
            Intent.FEEL_TIRED -> tired(s, st)
            Intent.FEEL_COLD -> cold(s, st)
            Intent.FEEL_SCARED -> say("scared", st,
                listOf("Ça va ? Respire un coup et ralentis un peu.", "Ouf. Prends le temps de souffler, rien ne presse.",
                    "Ça arrive. Ralentis, garde de la marge, et ça va aller."),
                pote = listOf("Ah ouais ? Respire, frérot, et lève un peu le pied.", "Chaud ! Souffle un coup, on ralentit.",
                    "Tranquille, ça arrive à tout le monde. Ralentis un peu."),
                sobre = listOf("Ralentis et garde de la marge."))
            Intent.MOTIVATE -> motivate(s, st)
            Intent.GOING_HOME -> goingHome(s, st)
            Intent.SHUT_UP -> say("shut", st, listOf("D'accord, je ne parle plus de moi-même jusqu'à la fin de la sortie.",
                "Compris, plus de remarques jusqu'à la fin de la sortie. Je reste là si tu m'appelles."),
                pote = listOf("Ok, je me fais discret. Appelle-moi si besoin.", "Reçu, motus jusqu'à la fin de la sortie."),
                sobre = listOf("D'accord."))
            Intent.VOLUME_UP, Intent.VOLUME_DOWN -> "C'est mieux comme ça ?"
            Intent.TIME -> time(ctx, st)
            Intent.DATE -> date(ctx)
            Intent.REPEAT -> ctx.lastAnswer ?: "Je n'ai encore rien dit. Demande-moi la batterie, par exemple."
            Intent.WHO -> say("who", st,
                listOf("Je suis ${ctx.assistantName}, ton copilote $BRAND, créé par $CREATOR, alias $CREATOR_ALIAS. Je surveille ta roue et je réponds à tes questions.",
                    "${ctx.assistantName}, pour te servir. Batterie, autonomie, météo, ou mon avis sur ta sortie : demande.",
                    "Moi c'est ${ctx.assistantName}, l'assistant de $BRAND. Je roule avec toi, sans les mains."),
                pote = listOf("Moi c'est ${ctx.assistantName}, ton copilote ! Made in $BRAND, by $CREATOR alias $CREATOR_ALIAS.",
                    "${ctx.assistantName}, frérot ! Ton pote de route, je surveille ta roue."),
                sobre = listOf("${ctx.assistantName}, l'assistant de $BRAND."))
            Intent.CREATOR -> if (boss) say("creator_boss", st, listOf("C'est toi, $name ! Merci de m'avoir créé.",
                "Mon créateur ? Tu l'as devant toi. Enfin, sur la roue !"))
            else say("creator", st,
                listOf("Mon créateur, c'est $CREATOR, alias $CREATOR_ALIAS. Il a créé $BRAND pour les riders de gyroroue.",
                    "J'ai été créé par $CREATOR, alias $CREATOR_ALIAS, le fondateur de $BRAND.",
                    "$CREATOR, alias $CREATOR_ALIAS. C'est lui qui m'a donné la parole."),
                pote = listOf("C'est $CREATOR, alias $CREATOR_ALIAS, le boss de $BRAND !",
                    "Mon créateur ? $CREATOR, alias $CREATOR_ALIAS. Respect à lui !"),
                sobre = listOf("$CREATOR, alias $CREATOR_ALIAS, de $BRAND."))
            Intent.HOW_MADE -> say("how_made", st,
                listOf("$CREATOR, alias $CREATOR_ALIAS, m'a créé pour $BRAND, à partir du projet libre WheelLog. Je tourne entièrement sur ton téléphone, sans internet.",
                    "Je suis né dans l'application $BRAND, imaginée par $CREATOR, alias $CREATOR_ALIAS, sur la base du projet libre WheelLog. Tout se passe sur ton téléphone."),
                pote = listOf("C'est $CREATOR, alias $CREATOR_ALIAS, qui m'a codé pour $BRAND, sur la base du projet libre WheelLog. Et je tourne direct sur ton tel, sans internet !"),
                sobre = listOf("Créé par $CREATOR pour $BRAND, à partir du projet libre WheelLog."))
            Intent.AGE -> say("age", st, listOf("Je suis tout jeune, né avec $BRAND en 2026. Mais j'apprends vite.",
                "Mon âge ? Disons que j'ai moins de kilomètres que toi."),
                pote = listOf("Jeune et frais, né en 2026 avec $BRAND !", "Moins de bornes que toi, frérot."),
                sobre = listOf("Né en 2026."))
            Intent.AI -> say("ai", st, listOf("Je suis un assistant vocal, pas un humain. Je tourne sur ton téléphone, sans internet.",
                "Pas vraiment une intelligence artificielle : je connais plein de phrases, et je surveille ta roue."),
                pote = listOf("Un robot ? Disons un copilote numérique, sans internet et sans cerveau en ligne !"),
                sobre = listOf("Un assistant vocal local."))
            Intent.LOVE -> say("love", st, listOf("Moi, j'aime surtout quand tu rentres entier.", "Bien sûr, tant que tu portes ton casque !",
                "Je t'apprécie beaucoup. Surtout quand ta batterie est pleine."),
                pote = listOf("Grave, frérot ! Mais mets ton casque.", "Je t'adore, mais ta roue aussi, hein."),
                sobre = listOf("Je suis là pour toi."))
            Intent.JOKE -> say("joke", Style.STANDARD,
                listOf("Tu sais ce qu'une gyroroue dit à un vélo ? T'as une roue de trop, mon pote.",
                    "Pourquoi le rider garde toujours le sourire ? Parce qu'il n'a pas de guidon pour s'énerver.",
                    "Ma blague préférée, c'est le PWM à 99 pour cent. Ah non, celle-là ne fait rire personne.",
                    "Un monocycle, c'est comme le café : sans équilibre, tout se renverse.",
                    "Pourquoi les gyroroues sont de bonnes copines ? Elles ne te laissent jamais tomber. Enfin, presque."))
            Intent.INSULT -> say("insult", st, listOf("Je fais de mon mieux ! Dis-moi ce que tu veux savoir.",
                "Aïe. Je ne suis qu'un assistant, mais j'ai du cœur. Demande-moi plutôt la batterie."),
                pote = listOf("Ouch, ça pique ! Allez, demande-moi un truc.", "T'es dur, frérot. Je fais ce que je peux !"),
                sobre = listOf("Je fais de mon mieux."))
            Intent.THANKS -> say("thanks", st, listOf("Avec plaisir !", "De rien, c'est mon job.", "Toujours là pour toi$toName."),
                pote = listOf("Avec plaisir, frérot !", "Tranquille, c'est cadeau.", "T'inquiète, je suis là."),
                sobre = listOf("De rien."))
            Intent.BYE -> if (ctx.hour >= 21 || ctx.hour < 5)
                say("bye_night", st, listOf("Bonne nuit$toName, pense à recharger la roue.", "Bonne nuit, à demain sur la route."),
                    pote = listOf("Bonne nuit frérot, recharge la bête !", "Allez, au dodo. Recharge la roue !"),
                    sobre = listOf("Bonne nuit."))
            else say("bye", st, listOf("Bonne route$toName, sois prudent.", "À plus, et pense à recharger.", "Ciao$toName, roule safe !"),
                pote = listOf("À plus frérot, roule safe !", "Ciao, on se capte !", "Allez, à toute ! Casque sur la tête."),
                sobre = listOf("À plus."))
            Intent.UNKNOWN -> say("unknown", st,
                listOf("Pas compris. Demande-moi la batterie, l'autonomie, ou ce que je pense de ta sortie.",
                    "Je n'ai pas saisi. Essaie : comment va ma roue, ou je peux sortir ?",
                    "Hmm, je ne connais pas encore celle-là. Demande-moi plutôt un bilan."),
                pote = listOf("J'ai pas capté, frérot. Demande-moi la batterie ou mon avis sur ta sortie.",
                    "Hein ? Redis-moi ça autrement."),
                sobre = listOf("Pas compris."))
        }
    }

    /** Le prénom réglé est-il celui du créateur ? */
    fun isCreator(riderName: String): Boolean {
        val n = VoiceKeywords.normalize(riderName).replace(" ", "")
        return n.isNotEmpty() && (n in creatorNames || n == "xtremtrott" || n == "extremetrott")
    }

    private fun greeting(ctx: Context, toName: String, s: Snapshot, st: Style, boss: Boolean): String {
        if (st == Style.SOBRE) return if (ctx.greetedRecently) "Re." else "Salut$toName."
        val tail = if (s.connected) pick("greet_on", " Ta roue est prête, batterie ${s.battery} pour cent.",
            " On roule ?", " Bonne sortie !") else pick("greet_off", " Prêt à rouler ?", " On sort la roue ?", "")
        if (ctx.greetedRecently)
            return say("re", st, listOf("Re$toName !", "Re ! Toujours là ?", "Rebonjour$toName !"),
                pote = listOf("Re$toName !", "Re frérot !", "Rebelote ! Quoi de neuf ?")) + tail
        if (boss && random.nextInt(2) == 0)
            return pick("greet_boss", "Salut le boss !", "Salut le créateur !", "Respect, chef !") + tail
        if (st == Style.POTE)
            return pick("greet_pote", "Yo$toName !", "Wesh$toName, bien ou quoi ?", "Salut frérot !", "Yo ! La forme ?") + tail
        return when (ctx.hour) {
            in 5..11 -> pick("greet_am", "Bonjour$toName !", "Salut$toName, bien réveillé ?", "Bonjour$toName, belle journée pour rouler.")
            in 12..17 -> pick("greet_pm", "Salut$toName !", "Hey$toName !", "Coucou$toName !")
            in 18..22 -> pick("greet_eve", "Bonsoir$toName !", "Salut$toName, petite sortie du soir ?", "Bonsoir$toName, ça roule ?")
            else -> pick("greet_night", "Bonsoir$toName ! Sortie nocturne ?", "Salut$toName, tu ne dors pas ?")
        } + tail
    }

    private fun howAreYou(s: Snapshot, st: Style): String {
        if (!s.connected) return say("hay_off", st, listOf("En pleine forme, merci ! Et toi ?", "Ça roule, et toi ?",
            "Super bien. Connecte la roue et on part rouler ?"),
            pote = listOf("Tranquille, et toi ?", "Bien, bien ! Et toi, frérot ?", "Au top ! On sort la roue ?"),
            sobre = listOf("Ça va."))
        val temp = wheelTemp(s)
        return when {
            s.wheelTempC >= HOT_C -> if (st == Style.POTE) "Moi ça va, mais ta roue chauffe : $temp degrés. Et toi ?"
                else "Moi ça va, mais ta roue a un peu chaud : $temp degrés. Et toi ?"
            s.battery in 1..LOW_BATTERY -> if (st == Style.POTE) "Ça va, mais ta batterie est dans le dur : ${s.battery} pour cent."
                else "Ça va, mais ta batterie fatigue : ${s.battery} pour cent. Et toi ?"
            else -> say("hay_on", st,
                listOf("En pleine forme, et ta roue aussi : batterie ${s.battery} pour cent, $temp degrés. Et toi ?",
                    "Ça roule ! Batterie ${s.battery} pour cent, tout est au vert. Et toi ?",
                    "Très bien, merci. Ta roue aussi, $temp degrés. Et toi, ça va ?"),
                pote = listOf("Tranquille ! Et la roue est au top, ${s.battery} pour cent. Et toi ?",
                    "Bien ou bien ! Batterie ${s.battery} pour cent, tout roule. Et toi frérot ?",
                    "Nickel ! $temp degrés, la bête est en forme. Et toi ?"),
                sobre = listOf("Ça va. Batterie ${s.battery} pour cent."))
        }
    }

    /** Avis : sur un sujet précis si demandé, sinon sur la sortie (vitesse, distance, PWM). */
    private fun opinion(ctx: Context, topic: Query?, st: Style): String {
        val s = ctx.snapshot
        val perfTopics = setOf(Query.SPEED, Query.SPEED_MAX, Query.SPEED_AVG, Query.DISTANCE, Query.SUMMARY, Query.RIDE_TIME)
        if (topic != null && topic !in perfTopics) return comment(topic, s)
        if (!s.connected) return "Connecte la roue et roule un peu, je te dirai ce que j'en pense."
        if (s.distanceKm < 0.5 && s.ridingSeconds < 120)
            return pick("op_start", "Tu viens à peine de partir ! Roule un peu et redemande-moi.",
                "Laisse-moi quelques kilomètres pour me faire un avis.")
        val unit = speedUnit(s)
        val fast = s.topSpeedKmh >= 35 || s.avgSpeedKmh >= 22
        val long = s.distanceKm >= 15
        val opener = when (st) {
            Style.SOBRE -> ""
            Style.POTE -> when {
                fast && long -> pick("opp_fast_long", "Grosse sortie, frérot !", "Respect, t'as tout donné !", "Ça envoie du lourd aujourd'hui !")
                fast -> pick("opp_fast", "T'as envoyé, frérot !", "Ça a roulé fort !", "Joli, t'as mis du gaz aujourd'hui !")
                long -> pick("opp_long", "Belle distance, frérot !", "T'as de l'endurance, toi !", "Ça, c'est une vraie sortie !")
                else -> pick("opp_calm", "Sortie chill, tranquille.", "Balade cool, pépère.", "Mode zen activé, c'est bien aussi.")
            }
            Style.STANDARD -> when {
                fast && long -> pick("op_fast_long", "Grosse sortie !", "Respect, belle perf !", "Tu envoies du lourd aujourd'hui !")
                fast -> pick("op_fast", "Super perf ! Tu as roulé assez vite aujourd'hui.", "Ça a roulé vite !", "Joli rythme !")
                long -> pick("op_long", "Belle distance !", "Bonne endurance aujourd'hui !", "Ça, c'est une vraie sortie.")
                else -> pick("op_calm", "Belle sortie tranquille.", "Balade cool, rythme posé.", "Sortie zen, c'est bien aussi.")
            }
        }
        val facts = buildList {
            if (s.topSpeedKmh >= 1) add("pointe à ${spd(s.topSpeedKmh, s)} $unit")
            if (s.avgSpeedKmh >= 1) add("moyenne ${spd(s.avgSpeedKmh, s)}")
            add("sur ${distanceText(s.distanceKm, s)}")
        }.joinToString(", ").replaceFirstChar { it.uppercase() } + "."
        val extra = StringBuilder()
        val r = ctx.records
        if (r.topSpeedKmh > 0 && s.topSpeedKmh > r.topSpeedKmh + 0.5) extra.append(" Et c'est ton record de vitesse !")
        else if (r.longestRideKm > 0 && s.distanceKm > r.longestRideKm) extra.append(" Ta plus longue sortie, bravo !")
        else if (r.longestRideKm > 0 && r.longestRideKm - s.distanceKm in 0.1..5.0)
            extra.append(" Plus que ${distanceText(r.longestRideKm - s.distanceKm, s)} pour battre ta plus longue sortie.")
        val pwm = s.maxPwm.roundToInt()
        when {
            pwm >= PWM_HIGH -> extra.append(" Par contre, PWM max à $pwm pour cent : garde de la marge.")
            pwm >= PWM_CAUTION -> extra.append(" PWM max à $pwm pour cent, reste vigilant.")
        }
        return if (opener.isEmpty()) "$facts$extra" else "$opener $facts$extra"
    }

    /** Avis sur une valeur (après « c'est bien ? » ou « que penses-tu de ma batterie ? »). */
    internal fun comment(q: Query, s: Snapshot): String {
        val wheel = q !in setOf(Query.WEATHER, Query.TEMPERATURE, Query.LIMITER_STATE)
        if (wheel && !s.connected) return "Connecte la roue, je te dirai."
        return when (q) {
            Query.BATTERY -> when {
                s.battery >= 60 -> "Batterie ${s.battery} pour cent : oui, largement de quoi rouler."
                s.battery >= 30 -> "Batterie ${s.battery} pour cent : correct, mais pense à recharger en rentrant."
                else -> "Batterie ${s.battery} pour cent : c'est juste, rentre tranquillement."
            }
            Query.RANGE -> {
                val km = VoiceQueries.rangeKm(s)
                when {
                    km == null -> "Je n'ai pas encore assez de données pour juger l'autonomie."
                    km >= 20 -> "Oui, environ ${distanceText(km, s)} devant toi, tu es tranquille."
                    km >= 8 -> "Ça va, environ ${distanceText(km, s)}, mais ne t'éloigne pas trop."
                    else -> "Non, à peine ${distanceText(km, s)}, prends le chemin du retour."
                }
            }
            Query.PWM, Query.PWM_MAX -> {
                val v = (if (q == Query.PWM) s.pwm else s.maxPwm).roundToInt()
                when {
                    v < 50 -> "$v pour cent de PWM : oui, tu as plein de marge."
                    v < PWM_CAUTION -> "$v pour cent de PWM : ça va, reste attentif."
                    v < PWM_HIGH -> "$v pour cent de PWM : c'est haut, lève un peu le pied."
                    else -> "$v pour cent de PWM : non, c'est trop haut, ralentis."
                }
            }
            Query.WHEEL_TEMP -> when {
                s.wheelTempC >= VERY_HOT_C -> "${wheelTemp(s)} degrés : ta roue est très chaude, ralentis et laisse-la souffler."
                s.wheelTempC >= HOT_C -> "${wheelTemp(s)} degrés : un peu chaud, évite les montées à fond."
                else -> "${wheelTemp(s)} degrés : tout va bien."
            }
            Query.SPEED_MAX -> if (s.topSpeedKmh >= 35) "Pointe à ${spd(s.topSpeedKmh, s)} : ça envoie ! Reste prudent."
                else "Pointe à ${spd(s.topSpeedKmh, s)} : tranquille."
            Query.SPEED, Query.SPEED_AVG -> "Moyenne ${spd(s.avgSpeedKmh, s)} : " +
                if (s.avgSpeedKmh >= 22) "joli rythme !" else "rythme posé, c'est bien."
            Query.DISTANCE, Query.SUMMARY, Query.RIDE_TIME ->
                if (s.distanceKm >= 15) "${distanceText(s.distanceKm, s)} : belle sortie !"
                else "${distanceText(s.distanceKm, s)} : il reste de la route à faire !"
            Query.CONSUMPTION -> {
                val rate = VoiceQueries.pctPerKm(s)
                when {
                    rate == null -> "Pas encore assez de données pour juger la consommation."
                    rate <= 1.2 -> "Consommation sobre, tu roules économique."
                    rate <= 2.5 -> "Consommation normale."
                    else -> "Consommation élevée : vitesse ou dénivelé, ça pompe."
                }
            }
            Query.VOLTAGE -> "Tension normale pour ta batterie, rien d'inquiétant."
            Query.POWER -> if (s.powerW >= 2000) "Grosse puissance demandée, ménage la roue." else "Puissance raisonnable."
            Query.WEATHER, Query.TEMPERATURE -> canGoOut(s, Style.STANDARD)
            Query.LIMITER_STATE -> if (s.limiterActive) "Bridé à 25 : parfait pour la ville." else "Pas de bridage : sois prudent."
        }
    }

    private fun health(s: Snapshot, st: Style): String {
        if (!s.connected) return "Ta roue n'est pas connectée, je ne peux pas te dire."
        val temp = wheelTemp(s)
        val v = String.format(Locale.FRANCE, "%.1f", s.voltage).removeSuffix(",0")
        return when {
            s.wheelTempC >= VERY_HOT_C -> "Attention, ta roue est très chaude : $temp degrés. Ralentis et laisse-la refroidir."
            s.battery in 0..15 -> "Batterie presque vide, ${s.battery} pour cent. Rentre doucement."
            s.wheelTempC >= HOT_C -> "Elle chauffe un peu, $temp degrés, sinon batterie ${s.battery} pour cent."
            s.battery <= LOW_BATTERY -> "Elle va bien, mais batterie basse : ${s.battery} pour cent."
            else -> say("health", st, listOf("Ta roue va bien : batterie ${s.battery} pour cent, $temp degrés, $v volts.",
                "Tout est au vert : ${s.battery} pour cent de batterie et $temp degrés.",
                "En pleine forme : batterie ${s.battery} pour cent, température $temp degrés."),
                pote = listOf("La bête est en forme : ${s.battery} pour cent, $temp degrés.",
                    "Nickel, tout est au vert : ${s.battery} pour cent et $temp degrés."),
                sobre = listOf("Batterie ${s.battery} pour cent, $temp degrés."))
        }
    }

    private fun canGoOut(s: Snapshot, st: Style): String {
        val w = s.weather
        val battery = if (s.connected && s.battery <= 30) " Par contre, batterie ${s.battery} pour cent : recharge d'abord." else ""
        if (w == null) return (if (s.weatherEnabled) "Je n'ai pas la météo pour l'instant." else "Active la météo dans les réglages et je te dirai.") + battery
        val t = (if (s.fahrenheit) w.temperatureC * 9 / 5 + 32 else w.temperatureC).roundToInt()
        val rain = w.code in 51..67 || w.code in 80..82 || w.code in 95..99
        val snow = w.code in 71..77 || w.code in 85..86
        val verdict = when {
            w.code in 95..99 -> "Orage annoncé : je te conseille d'attendre."
            snow -> "Il neige, $t degrés : reste au chaud aujourd'hui."
            rain -> "Il pleut, $t degrés : si tu sors, roule doucement, la route glisse."
            w.temperatureC < 3 -> "$t degrés seulement : attention au verglas, couvre-toi bien."
            w.windKmh >= 40 -> "Vent fort, prudence dans les rafales. Sinon, $t degrés."
            else -> say("go", st, listOf("${VoiceQueries.condition(w.code)}, $t degrés : c'est parti !",
                "$t degrés, pas de pluie : parfait pour rouler.", "Conditions au top, $t degrés. Profite !"),
                pote = listOf("$t degrés, grand ciel : fonce, frérot !", "Météo de ouf, $t degrés. Go !"))
        }
        return verdict + battery + if (w.stale) " Météo un peu ancienne." else ""
    }

    private fun canAccelerate(s: Snapshot): String {
        if (!s.connected) return "Connecte d'abord la roue."
        val pwm = s.pwm.roundToInt()
        return when {
            pwm >= PWM_CAUTION -> "Non ! Tu es déjà à $pwm pour cent de PWM, lève le pied."
            s.battery <= 20 -> "Je ne te le conseille pas : batterie ${s.battery} pour cent, la roue a moins de réserve."
            s.wheelTempC >= HOT_C -> "Attends, ta roue chauffe : ${wheelTemp(s)} degrés."
            pwm < 50 -> "Tu as de la marge, $pwm pour cent de PWM. Mais adapte ta vitesse et reste prudent."
            else -> "Doucement, tu es déjà à $pwm pour cent de PWM."
        }
    }

    private fun tired(s: Snapshot, st: Style): String {
        val ride = if (s.connected && s.ridingSeconds >= 600)
            " Ça fait ${VoiceQueries.rideTime(s.ridingSeconds)} que tu roules." else ""
        return say("tired", st, listOf("Fais une pause, la fatigue c'est dangereux sur une roue.$ride",
            "Arrête-toi un moment, bois un coup.$ride", "Écoute ton corps : petite pause ?$ride"),
            pote = listOf("Pause, frérot ! La fatigue sur une roue, c'est pas un jeu.$ride",
                "Pose-toi deux minutes, bois un coup.$ride"),
            sobre = listOf("Fais une pause.$ride"))
    }

    private fun cold(s: Snapshot, st: Style): String {
        val w = s.weather
        val t = w?.let { (if (s.fahrenheit) it.temperatureC * 9 / 5 + 32 else it.temperatureC).roundToInt() }
        val now = if (t != null) " Il fait $t degrés." else ""
        val ice = if (w != null && w.temperatureC < 3) " Attention au verglas." else ""
        return say("cold", st, listOf("Couvre-toi bien, surtout les mains.$now$ice", "Le froid fatigue vite : gants et col, et pause au chaud si besoin.$now$ice"),
            pote = listOf("Ça caille, hein ! Gants et cache-cou, frérot.$now$ice"),
            sobre = listOf("Couvre-toi.$now$ice"))
    }

    private fun motivate(s: Snapshot, st: Style): String {
        val batt = if (s.connected) " Batterie ${s.battery} pour cent." else ""
        return say("motivate", st, listOf("C'est parti ! La route est à toi.$batt", "Allez, on y va ! Casque bien attaché ?$batt",
            "En route pour une belle sortie !$batt"),
            pote = listOf("Let's go, frérot ! On envoie.$batt", "Allez, on y va ! La route nous attend.$batt"),
            sobre = listOf("C'est parti.$batt"))
    }

    private fun goingHome(s: Snapshot, st: Style): String {
        val summary = if (s.connected && s.distanceKm >= 0.5) {
            val parts = mutableListOf("${distanceText(s.distanceKm, s)}")
            if (s.ridingSeconds >= 60) parts += VoiceQueries.rideTime(s.ridingSeconds)
            parts += "batterie ${s.battery} pour cent"
            " Bilan : " + parts.joinToString(", ") + "."
        } else ""
        return say("home", st, listOf("Bonne rentrée !$summary Pense à recharger.", "Rentre tranquille.$summary",
            "Belle journée de roue.$summary Bonne recharge !"),
            pote = listOf("Allez, on rentre au bercail !$summary Recharge la bête.", "Bien joué pour aujourd'hui !$summary"),
            sobre = listOf("Bonne rentrée.$summary"))
    }

    private fun time(ctx: Context, st: Style): String {
        val m = if (ctx.minute == 0) "pile" else ctx.minute.toString()
        val h = "${ctx.hour} heure${if (ctx.hour > 1) "s" else ""} $m"
        return if (st == Style.POTE) "Il est $h, frérot." else "Il est $h."
    }

    private val days = listOf("dimanche", "lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi")
    private val months = listOf("janvier", "février", "mars", "avril", "mai", "juin", "juillet", "août",
        "septembre", "octobre", "novembre", "décembre")

    private fun date(ctx: Context): String {
        val day = days.getOrNull(ctx.weekday - 1) ?: return "Je ne sais pas quel jour on est."
        val n = if (ctx.dayOfMonth == 1) "premier" else ctx.dayOfMonth.toString()
        return "On est $day $n ${months.getOrElse(ctx.month) { "" }}.".replace("  ", " ")
    }

    /** Volume de la voix changé à la demande (« plus fort »). */
    fun volumeReply(percent: Int, limit: Boolean, up: Boolean): String = when {
        limit && up -> "Je suis déjà au maximum, $percent pour cent. Monte le son du téléphone ou de l'intercom."
        limit -> "Je suis déjà au minimum, $percent pour cent."
        up -> pick("vol_up", "Comme ça, c'est mieux ? Volume $percent pour cent.", "Je parle plus fort : $percent pour cent.")
        else -> pick("vol_down", "Comme ça, c'est mieux ? Volume $percent pour cent.", "Je baisse : $percent pour cent.")
    }

    // ------------------------------------------------------------------ remarques spontanées

    /** Remarque quand la vitesse max dépasse le record d'avant la sortie (null sinon). */
    fun recordRemark(s: Snapshot, before: Records): String? {
        if (!s.connected || before.topSpeedKmh <= 0 || s.topSpeedKmh <= before.topSpeedKmh + 1) return null
        return "Nouveau record de vitesse : ${spd(s.topSpeedKmh, s)} ${speedUnit(s)} ! Bravo, mais reste prudent."
    }

    /** Remarque tous les 10 km de sortie ; [lastMilestone] = dernier palier annoncé. */
    fun milestoneRemark(rideKm: Double, lastMilestone: Int, s: Snapshot): Pair<Int, String>? {
        val step = (rideKm / MILESTONE_KM).toInt() * MILESTONE_KM
        if (step < MILESTONE_KM || step <= lastMilestone) return null
        val text = pick("mile", "$step kilomètres au compteur, belle sortie !", "Déjà $step kilomètres, continue comme ça !",
            "$step kilomètres ! Batterie ${s.battery} pour cent.")
        return step to text
    }

    /**
     * Message vocal à l'ouverture de l'appli : salut selon l'heure, le prénom et le ton, météo si
     * elle est connue (et récente), sinon une petite relance. [hint] : astuce « micro » ajoutée
     * (premières ouvertures).
     */
    fun openingGreeting(ctx: Context, hint: Boolean): String {
        val s = ctx.snapshot
        val st = style(ctx, familiar = false)
        val name = ctx.riderName.trim()
        val toName = if (name.isEmpty()) "" else " $name"
        val hello = when {
            st == Style.SOBRE -> "Salut$toName."
            isCreator(name) && random.nextInt(3) == 0 -> pick("open_boss", "Salut le boss !", "Bon retour, chef !")
            st == Style.POTE -> pick("open_pote", "Yo$toName !", "Wesh$toName, bien ou quoi ?", "Salut frérot !", "Yo ! La forme ?")
            else -> when (ctx.hour) {
                in 5..11 -> pick("open_am", "Bonjour$toName !", "Salut$toName, bien réveillé ?", "Bonjour$toName !")
                in 12..17 -> pick("open_pm", "Salut$toName !", "Hey$toName !", "Coucou$toName !")
                in 18..22 -> pick("open_eve", "Bonsoir$toName !", "Salut$toName !", "Bonsoir$toName, ça va ?")
                else -> pick("open_night", "Bonsoir$toName ! Sortie nocturne ?", "Salut$toName, tu ne dors pas ?")
            }
        }
        val weather = openingWeather(s, st, ctx.hour)
        val tail = when {
            weather.isNotEmpty() -> weather
            s.connected -> " Ta roue est connectée, batterie ${s.battery} pour cent."
            st == Style.SOBRE -> ""
            st == Style.POTE -> pick("open_tail_pote", " On sort la roue ?", " Prêt à envoyer ?", "")
            else -> pick("open_tail", " Prêt pour une sortie ?", " On sort la roue ?", "")
        }
        val tip = if (hint) " Appuie sur le micro pour me parler." else ""
        return hello + tail + tip
    }

    private fun openingWeather(s: Snapshot, st: Style, hour: Int): String {
        val w = s.weather ?: return ""
        if (w.stale) return ""
        val t = (if (s.fahrenheit) w.temperatureC * 9 / 5 + 32 else w.temperatureC).roundToInt()
        val rain = w.code in 51..67 || w.code in 80..82
        val snow = w.code in 71..77 || w.code in 85..86
        return when {
            w.code in 95..99 -> " Orage annoncé, mieux vaut attendre pour rouler."
            snow -> " Il neige, $t degrés : reste prudent."
            rain -> " Il pleut, $t degrés : sois prudent si tu sors."
            w.temperatureC < 3 -> " $t degrés seulement, attention au verglas."
            st == Style.SOBRE -> " $t degrés."
            st == Style.POTE -> pick("open_w_pote", " $t degrés dehors, ça le fait !", " $t degrés, météo de ouf pour rouler !")
            hour in 5..19 -> pick("open_w", " $t degrés, ${VoiceQueries.condition(w.code).lowercase()} : belle journée pour rouler.",
                " $t degrés et ${VoiceQueries.condition(w.code).lowercase()}, parfait pour une sortie.")
            else -> " $t degrés dehors."
        }
    }

    /** Première minute de roulage de la sortie : petit mot de départ. */
    fun welcomeRemark(s: Snapshot): String =
        pick("welcome", "C'est parti ! Batterie ${s.battery} pour cent, bonne route.",
            "Bonne sortie ! Batterie ${s.battery} pour cent.", "En route ! ${s.battery} pour cent de batterie, roule prudent.")

    /** Toutes les heures de roulage : proposer une pause ([hours] = heures écoulées). */
    fun pauseRemark(hours: Int): String =
        if (hours == 1) pick("pause1", "Ça fait une heure que tu roules. Petite pause ?", "Une heure de roue ! Pense à boire un coup.")
        else "Ça fait $hours heures que tu roules. Une pause s'impose !"

    /** Passage sous [threshold] % de batterie pendant la sortie. */
    fun batteryRemark(threshold: Int, s: Snapshot): String = when {
        threshold <= 30 -> "Batterie sous les 30 pour cent : il est temps de penser au retour."
        else -> "On passe la moitié de la batterie, ${s.battery} pour cent."
    }

    /** Seuils de batterie annoncés en remarques spontanées. */
    val BATTERY_STEPS = listOf(50, 30)

    // ------------------------------------------------------------------ utilitaires

    /** Prononciation pour la synthèse vocale (les noms s'écrivent autrement qu'ils se disent). */
    fun forSpeech(text: String): String = text
        .replace(CREATOR, "Extrême Trott")
        .replace("Xtremwheel", "Extrême Wheel")

    /** Variante du registre [st] (repli sur le standard), jamais deux fois la même d'affilée. */
    private fun say(key: String, st: Style, standard: List<String>, pote: List<String>? = null, sobre: List<String>? = null): String {
        val (k, list) = when (st) {
            Style.POTE -> if (pote != null) "$key/pote" to pote else key to standard
            Style.SOBRE -> if (sobre != null) "$key/sobre" to sobre else key to standard
            Style.STANDARD -> key to standard
        }
        return pick(k, *list.toTypedArray())
    }

    /** Une variante au hasard, jamais deux fois la même d'affilée pour une même [key]. */
    internal fun pick(key: String, vararg options: String): String {
        if (options.size == 1) return options[0]
        var i = random.nextInt(options.size)
        if (i == lastVariant[key]) i = (i + 1) % options.size
        lastVariant[key] = i
        return options[i]
    }

    private fun spd(kmh: Double, s: Snapshot) = (if (s.mph) kmh * 0.621371 else kmh).roundToInt()
    private fun speedUnit(s: Snapshot) = if (s.mph) "miles heure" else "kilomètres heure"
    private fun wheelTemp(s: Snapshot) =
        if (s.fahrenheit) (s.wheelTempC * 9.0 / 5 + 32).roundToInt() else s.wheelTempC

    private fun distanceText(km: Double, s: Snapshot): String {
        val v = if (s.mph) km * 0.621371 else km
        val unit = if (s.mph) "mile" else "kilomètre"
        if (v < 1) return if (s.mph) "moins d'un mile" else "${(km * 1000).roundToInt()} mètres"
        val n = v.roundToInt()
        return "$n $unit${if (n > 1) "s" else ""}"
    }

    const val PWM_CAUTION = 70
    const val PWM_HIGH = 80
    const val HOT_C = 60
    const val VERY_HOT_C = 70
    const val LOW_BATTERY = 25
    const val MILESTONE_KM = 10
}
