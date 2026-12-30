package co.voik.agesandtheart.age.readout

import co.voik.agesandtheart.age.words.Speech
import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Holds
import co.voik.agesandtheart.age.aspect.Polarity
import net.minecraft.locale.Language
import java.util.Locale

/**
 * **[ReadoutClause]s written out as sentences**, in whatever language the `said` handed to [sentencesOf] speaks.
 *
 * English first and by design (§4.1): every frame is a key in the language file, so a translation can make
 * a best effort, though not every language will bend to sentences built this way. The two places English is
 * assumed outright — names lower-cased mid-sentence, and plurals and articles guessed by English rules —
 * each have a key a translation can turn off.
 *
 * Pure, so it runs wherever a book is read and a check can drive it with a map for a language file.
 */
object ReadoutWriting {
    /** The running game's language — the client's, wherever a book is read. */
    val inTheGamesLanguage: (String) -> String? = { key ->
        Language.getInstance().takeIf { it.has(key) }?.getOrDefault(key)
    }

    /** [clauses] as sentences, each capitalised and closed — one per thing said. */
    fun sentencesOf(clauses: List<ReadoutClause>, said: (String) -> String? = inTheGamesLanguage): List<String> =
        Writer(said, clauses).sentences()

    private class Writer(private val said: (String) -> String?, private val clauses: List<ReadoutClause>) {
        private val lowersNames = said(key("lowercase_names")) != "false"
        private val inflectsInEnglish = said(key("english_inflection")) != "false"

        /** How many members of each population the book describes, so a second sun is called the second. */
        private val bodies: Map<Aspect, Int> = clauses
            .filter { it.about?.holds == Holds.POPULATION }
            .groupBy { it.about!! }
            .mapValues { (_, about) -> about.mapNotNull { it.body }.distinct().size }

        fun sentences(): List<String> = clauses.flatMap { clause ->
            val about = clause.about
            val arrival = clause.arrival
            if (arrival != null) listOf(arrivalAt(arrival)) else if (about == null) listOf(theAge(clause)) else sentencesAbout(about, clause)
        }.map(::capitalised)

        /**
         * The Age itself: "A beautiful, ancient Age of basalt." Its qualities stand in front of it with
         * commas, the way a chronicle opens; anything it is made of or full of follows.
         */
        private fun theAge(clause: ReadoutClause): String {
            val qualities = qualities(clause.terms.filter { it.speech == Speech.ADJECTIVE })
            val things = clause.terms.filter { it.speech != Speech.ADJECTIVE }
            val (without, with) = things.partition { it.polarity == Polarity.EXCEPT }
            val described = qualities.joinToString(word("list.separator"))
            val opening = listOf(articleFor(described.ifEmpty { word("age.noun") }), described)
                .filter { it.isNotEmpty() }
                .joinToString(" ")
            val after = buildString {
                if (with.isNotEmpty()) append(framed("age.of", listOf(list(things(with)))))
                if (without.isNotEmpty()) append(framed("age.without", listOf(list(without.map(::bare)))))
            }
            return framed("age", listOf(opening, after))
        }

        private fun arrivalAt(arrival: ReadoutArrival): String {
            val place = if (arrival.isALandform) framed("arrival.landform", listOf(nameOf(arrival.place))) else plural(arrival.place)
            return framed(if (arrival.isNear) "arrival.near" else "arrival.in", listOf(place))
        }

        /**
         * What one clause says about one part of the world: what it is like, then what it holds — two
         * sentences where it said both, since "its land is gentle" and "its land bears arches" are two
         * claims and joining them would make one of them a clause of the other. A clause about members says
         * what they are like of them — "its spiders are large" — and what they come in with them.
         */
        private fun sentencesAbout(about: Aspect, clause: ReadoutClause): List<String> {
            val where = whereOf(clause)
            clause.shape?.let { return listOf(sentence(about, "has", shaped(it), where, ordinal = null)) }
            if (saysNothingElse(clause)) return listOfNotNull(said(key("${about.key}.itself"))?.let { format(it, "", where) })
            val ordinal = clause.body?.takeIf { (bodies[about] ?: 0) > 1 }?.let { ordinal(it + 1) }
            val (emptying, terms) = clause.terms.partition { isTheWhole(it, about) && it.polarity == Polarity.EXCEPT }
            if (emptying.isNotEmpty()) return listOf(sentence(about, "none", "", where, ordinal))
            val asksForItWhole = terms.any { isTheWhole(it, about) && it.quantifier == ReadoutTerm.EVERY_KIND }
            if (asksForItWhole) return if (said(key("${about.key}.every")) == null) emptyList() else listOf(sentence(about, "every", "", where, ordinal))
            // Nothing that happens is what anything is made of: "its phenomena include tectonics".
            fun isAThing(term: ReadoutTerm) = term.speech.names || (about == Aspect.PHENOMENA && term.speech == Speech.MASS)
            val (named, described) = terms.partition(::isAThing)
            val subject = clause.subject
            if (subject != null) return sentencesOf(about, subject, clause.collective, described, named, where, ordinal)
            return buildList {
                if (described.isNotEmpty()) add(sentence(about, "is", predicate(described), where, ordinal))
                val isOnlyThese = named.all { it.polarity == Polarity.ONLY }
                if (named.isNotEmpty()) add(sentence(about, "has", list(things(named)), where, ordinal, isOnlyThese))
            }
        }

        /**
         * Whether [clause] holds only its part's own page, said with nothing about it: `planetary_rings`. It reads as the
         * part's `itself` frame, for a part whose page brings it into being, and as nothing for one with no such frame.
         */
        private fun saysNothingElse(clause: ReadoutClause): Boolean =
            clause.terms.isEmpty() && clause.subject == null && clause.collective == null

        /** Whether [term] is the page of [about] itself — `features` — rather than anything in it. */
        private fun isTheWhole(term: ReadoutTerm, about: Aspect): Boolean =
            term.word.namespace == Constants.MOD_ID && Aspect.byPage(term.word.path) == about

        /** What was said of [subject]: what it comes in, what it is like, and anything else the clause holds. */
        private fun sentencesOf(
            about: Aspect,
            subject: ReadoutTerm,
            collective: ReadoutShape?,
            described: List<ReadoutTerm>,
            named: List<ReadoutTerm>,
            where: String,
            ordinal: String?,
        ): List<String> = buildList {
            if (collective != null) {
                val comesIn = framed("collective", listOf(collectivePhrase(collective), list(things(listOf(subject.copy(quantifier = null))))))
                add(sentence(about, "has", comesIn, where, ordinal))
            }
            // A quality where there are others, or where it is all that was said of it: "its sandfalls are plentiful".
            val isAQuality = collective != null || described.isNotEmpty() || named.isEmpty()
            val rung = subject.quantifier?.takeIf { isAQuality }?.let { said(key(it)) ?: it.replace('_', ' ') }
            val qualities = listOfNotNull(rung) + listOf(predicate(described)).filter { it.isNotEmpty() }
            if (qualities.isNotEmpty()) add(framed("subject.is", listOf(bare(subject.copy(quantifier = null)), list(qualities), where)))
            if (named.isNotEmpty()) add(sentence(about, "has", list(things(named)), where, ordinal))
        }

        /** What `of` said members come in: its rung and qualities before it — "teeming colossal herds". */
        private fun collectivePhrase(collective: ReadoutShape): String {
            val named = (collective.qualities.map(::nameOf) + plural(collective.shape)).joinToString(" ")
            return quantified(collective.shape.quantifier, named)
        }

        private fun whereOf(clause: ReadoutClause): String = when {
            clause.confinedTo != null -> framed("in", listOf(plural(clause.confinedTo)))
            clause.everywhere -> word("everywhere")
            else -> ""
        }

        /** A minted shape: its rung and qualities before it, what it is made of after. */
        private fun shaped(minted: ReadoutShape): String {
            val qualities = minted.qualities.map(::nameOf)
            val named = (qualities + plural(minted.shape)).joinToString(" ")
            val madeOf = if (minted.madeOf.isEmpty()) "" else framed("shape_of", listOf(list(things(minted.madeOf))))
            return polarised(listOf(minted.shape), except = { "no" }) { named + madeOf }.single()
        }

        /**
         * The most particular frame the language file has for this sentence, filled. [isOnlyThese] offers a
         * `.only` frame first, for an aspect whose plain frame would misread a set cut down to what it names.
         */
        private fun sentence(
            about: Aspect,
            kind: String,
            said: String,
            where: String,
            ordinal: String?,
            isOnlyThese: Boolean = false,
        ): String {
            val base = "${about.key}.$kind"
            val candidates = buildList {
                if (isOnlyThese) add("$base.only")
                if (ordinal != null && where.isNotEmpty()) add("$base.nth.sited")
                if (where.isNotEmpty()) add("$base.sited")
                if (ordinal != null) add("$base.nth")
                add(base)
            }
            val frame = candidates.firstNotNullOfOrNull { said(key(it)) } ?: key(base)
            return format(frame, said, where, ordinal.orEmpty())
        }

        /**
         * What something is like: its qualities, and then what it is made of — each share of a part divided between
         * rival words said where it holds, "frozen in places and scorching in others".
         */
        private fun predicate(terms: List<ReadoutTerm>): String {
            val shares = terms.groupBy { it.share }
            if (shares.size < 2) return undivided(terms)
            return list(shares.values.mapIndexed { at, share -> framed(if (at == 0) "divided.first" else "divided.other", listOf(undivided(share))) })
        }

        private fun undivided(terms: List<ReadoutTerm>): String {
            val qualities = qualities(terms.filter { it.speech == Speech.ADJECTIVE })
            val substances = things(terms.filter { it.speech == Speech.MASS })
            val madeOf = if (substances.isEmpty()) emptyList() else listOf(framed("made_of", listOf(list(substances))))
            return list(qualities + madeOf)
        }

        /** Qualities, each with its rung, and `only` or `except` said as the writer laid them. */
        private fun qualities(terms: List<ReadoutTerm>): List<String> =
            polarised(terms, except = { "not" }, say = ::nameOf)

        /** Things there are, said as many where they can be counted. */
        private fun things(terms: List<ReadoutTerm>): List<String> =
            polarised(terms, except = { if (it.speech == Speech.MASS) "anything_but" else "no" }, say = ::plural)

        /** A thing as itself, with no `only` or `except` — for where the frame already says which. */
        private fun bare(term: ReadoutTerm): String = quantified(term.quantifier, plural(term))

        /**
         * [terms] said, with **one `only` or `except` over each run that shares it** — `only wolf and witch`
         * is "only wolves and witches", where saying it per term would read as two separate pins.
         */
        private fun polarised(
            terms: List<ReadoutTerm>,
            except: (ReadoutTerm) -> String,
            say: (ReadoutTerm) -> String,
        ): List<String> {
            val runs = mutableListOf<MutableList<ReadoutTerm>>()
            for (term in terms) {
                val previous = runs.lastOrNull()?.last()
                val continuesTheRun = previous != null && previous.polarity == term.polarity &&
                    except(previous) == except(term)
                if (continuesTheRun) runs.last() += term else runs += mutableListOf(term)
            }
            return runs.flatMap { run ->
                val first = run.first()
                val said = quantifiedOnce(run, say)
                when (first.polarity) {
                    Polarity.ASSERTED -> said
                    Polarity.ONLY -> listOf(framed("only", listOf(list(said))))
                    Polarity.EXCEPT -> listOf(framed(except(first), listOf(list(said))))
                }
            }
        }

        /**
         * [run] said with **one rung over each stretch that shares it**, as the writer laid it at the head of
         * their run — `teeming zombie and skeleton` is "teeming zombies and skeletons".
         */
        private fun quantifiedOnce(run: List<ReadoutTerm>, say: (ReadoutTerm) -> String): List<String> {
            val stretches = mutableListOf<MutableList<ReadoutTerm>>()
            for (term in run) {
                val rung = stretches.lastOrNull()?.last()?.quantifier
                if (rung != null && rung == term.quantifier) stretches.last() += term else stretches += mutableListOf(term)
            }
            return stretches.map { stretch -> quantified(stretch.first().quantifier, list(stretch.map(say))) }
        }

        private fun quantified(rung: String?, said: String): String {
            if (rung == null) return said
            val rungSaid = said(key(rung)) ?: rung.replace('_', ' ')
            return framed("quantified", listOf(rungSaid, said))
        }

        /**
         * What a word is called mid-sentence: a name written for prose, else vanilla's name for the thing,
         * else the name a page carries, else its id made legible.
         */
        private fun nameOf(term: ReadoutTerm): String {
            val id = term.word
            said("prose.${id.namespace}.${id.path}")?.let { return it }
            val named = term.nameKey?.let(said) ?: said("word.${id.namespace}.${id.path}")
            return named?.let { if (lowersNames) it.lowercase(Locale.ROOT) else it } ?: term.plain
        }

        private fun plural(term: ReadoutTerm): String {
            val id = term.word
            said("prose.${id.namespace}.${id.path}.plural")?.let { return it }
            val name = nameOf(term)
            return if (term.speech == Speech.NOUN && inflectsInEnglish) English.plural(name) else name
        }

        private fun articleFor(next: String): String =
            word(if (inflectsInEnglish && English.takesAn(next)) "an" else "a")

        private fun ordinal(position: Int): String = said(key("ordinal.$position")) ?: "$position."

        /** "a, b and c" — the separator and the last joint are the language file's. */
        private fun list(items: List<String>): String = when (items.size) {
            0 -> ""
            1 -> items.single()
            else -> framed("list.last", listOf(items.dropLast(1).joinToString(word("list.separator")), items.last()))
        }

        private fun word(name: String): String = said(key(name)) ?: name

        private fun framed(name: String, filling: List<String>): String =
            format(said(key(name)) ?: key(name), *filling.toTypedArray())

        private fun format(frame: String, vararg filling: String): String =
            runCatching { String.format(Locale.ROOT, frame, *filling) }.getOrDefault(frame)

        private fun capitalised(sentence: String): String = sentence.replaceFirstChar { it.titlecase(Locale.ROOT) }

        private fun key(name: String): String = "prose.agesandtheart.$name"
    }
}

/**
 * The two pieces of English a sentence cannot be written without and a language file cannot carry: which
 * article a word takes, and how a name is made plural. Guesses, both, and good enough that the language
 * file's `.plural` keys are for the exceptions rather than the rule.
 */
internal object English {
    /** Words already plural, or never counted — said as they stand. */
    private val UNCOUNTED = setOf(
        "algae", "bamboo", "clay", "cod", "dark", "debris", "deer", "dirt", "dripstone", "fish", "fungi", "glowstone",
        "grass", "gravel", "ice", "kelp", "lichen", "litter", "magma", "moss", "ore", "salmon", "sand",
        "seagrass", "sheep", "silverfish", "snow", "undead", "vegetation", "wildflowers",
    )

    private val IRREGULAR = mapOf(
        "wolf" to "wolves",
        "leaf" to "leaves",
        "enderman" to "endermen",
        "volcano" to "volcanoes",
        "mouse" to "mice",
    )

    /** [name] made plural, by its last word: "dark forest" → "dark forests". */
    fun plural(name: String): String {
        val last = name.substringAfterLast(' ')
        val head = name.dropLast(last.length)
        return head + pluralOf(last)
    }

    private fun pluralOf(word: String): String {
        val lower = word.lowercase(Locale.ROOT)
        IRREGULAR[lower]?.let { return it }
        return when {
            lower in UNCOUNTED || lower.endsWith("fish") -> word
            lower.endsWith("ss") || lower.endsWith("x") || lower.endsWith("z") ||
                lower.endsWith("ch") || lower.endsWith("sh") -> word + "es"
            // Already plural, as most names ending in `s` are: "plains", "badlands", "nether wastes".
            lower.endsWith("s") -> word
            lower.length > 1 && lower.endsWith("y") && lower[lower.length - 2] !in VOWELS -> word.dropLast(1) + "ies"
            else -> word + "s"
        }
    }

    /** Whether [next] takes "an" — by its first letter, which is right for every word this corpus has. */
    fun takesAn(next: String): Boolean {
        val lower = next.trimStart().lowercase(Locale.ROOT)
        if (lower.startsWith("uni") || lower.startsWith("use") || lower.startsWith("one")) return false
        return lower.firstOrNull()?.let { it in VOWELS } ?: false
    }

    private val VOWELS = setOf('a', 'e', 'i', 'o', 'u')
}
