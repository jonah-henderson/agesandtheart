package co.voik.agesandtheart.age.readout

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.reading.Drawn
import co.voik.agesandtheart.age.reading.Phrase
import co.voik.agesandtheart.age.reading.Placement
import co.voik.agesandtheart.age.reading.Reading
import co.voik.agesandtheart.age.resolution.Effect
import co.voik.agesandtheart.age.resolution.Landing
import co.voik.agesandtheart.age.resolution.Members
import co.voik.agesandtheart.age.resolution.Resolution
import co.voik.agesandtheart.age.words.CoreConcepts
import co.voik.agesandtheart.age.words.DerivedWords
import co.voik.agesandtheart.age.words.Sense
import co.voik.agesandtheart.age.words.Speech
import co.voik.agesandtheart.age.words.Value
import co.voik.agesandtheart.age.words.ValueFilter
import co.voik.agesandtheart.age.words.Word
import co.voik.agesandtheart.age.words.Words
import co.voik.agesandtheart.location
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier

/**
 * **A book's readout: how things actually turned out**, said as an account of an Age — several sentences, each about
 * one thing or one part of the world, the way a chronicle describes a place rather than the way a writer laid its pages
 * (the transcription keeps those). Built on the server into [ReadoutClause]s, written as sentences by [ReadoutWriting]
 * wherever the book is read.
 *
 * - **Only what held is said**: a page whose every landing came to nothing in the resolution is left out.
 * - **Each thing is a clause**, what it took said of it. A thing naming members is the subject of what was said of
 *   them — "its spiders are large"; a group is the subject of the member it took; a formation that took a creature
 *   is what the creature comes in — "herds of wardens"; a minting is said as its shape, made of what was laid before it.
 * - **What `age` handed out is the Age's sentence**, with what the Age took itself: its template, the blocks it bans.
 * - **A dangling page is said where it landed**, as if written before the word it was drawn onto: a sheep drawn onto
 *   `herds` is "herds of sheep". The readout says what the Art made, not what was written.
 * - **Where a link arrives is said last**, in a sentence of its own.
 * - **An amount is said as how much there is of what took it**, never as a word of its own.
 */
object Readout {
    fun of(reading: Reading, drawn: Drawn, resolution: Resolution, words: Words): List<ReadoutClause> =
        Telling(reading, drawn, resolution, words).clauses()
}

private class Telling(
    private val reading: Reading,
    private val drawn: Drawn,
    private val resolution: Resolution,
    private val words: Words,
) {
    private val written = reading.pages.map { it.written }
    private val ages = reading.pages.filter { page -> words.word(page.written)?.defaultSense?.behaviour == AGE }.map { it.index }.toSet()

    fun clauses(): List<ReadoutClause> {
        val theAge = ofTheAge()
        val things = reading.phrases.sortedBy { it.head }.flatMap { phrase ->
            val head = headOf(phrase) ?: return@flatMap emptyList()
            clausesOf(head, phrase.head, phrase.head, phrase.part, phrase.polarity, phrase.sitedIn, phrase.everywhere, phrase.everyKind)
        }
        val dangled = drawn.dangling.flatMap { dangled ->
            val taker = dangled.drawnOnto?.let(words::word) ?: return@flatMap emptyList()
            clausesOf(taker, null, dangled.page, taker.defaultSense?.speaksFor, Polarity.ASSERTED, null, everywhere = false, everyKind = false)
        }
        return listOfNotNull(theAge) + joined(listOfNotNull(broughtAbout()) + things + dangled) + listOfNotNull(arrival())
    }

    /** The phenomenon drawn for a book that named none: "its phenomena include meteors". */
    private fun broughtAbout(): ReadoutClause? {
        val word = resolution.brought?.let { words.word(it.key) } ?: return null
        // A part's own page, `aurora`, has no speech of its own, and is a thing here.
        val asAThing = term(word, emptyList())?.copy(speech = word.speech ?: Speech.NOUN)
        return ReadoutClause(Aspect.PHENOMENA, listOfNotNull(asAThing))
    }

    /** Where a link arrives, said last: "links arrive in its jungles". */
    private fun arrival(): ReadoutClause? {
        val arrival = reading.arrival ?: return null
        val place = termOf(arrival.page) ?: return null
        val isALandform = arrival.anchor.aspect == Aspect.TERRAIN && place.speech == Speech.ADJECTIVE
        return ReadoutClause(about = null, terms = emptyList(), arrival = ReadoutArrival(place, arrival.anchor.isNear, isALandform))
    }

    /** The word a phrase is about: the part's own page where its thing was read as that, `ocean` as the `sea`. */
    private fun headOf(phrase: Phrase): Word? {
        val word = words.word(written[phrase.head]) ?: return null
        val isAPartsPage = senseReadAt(phrase.head)?.let(words::isAPartsPage) == true
        return if (isAPartsPage) phrase.part?.let(words::partPage) else word
    }

    // ----- What held -----

    private fun landedOf(saidOf: Int): List<Landing> = drawn.landed.filter { it.saidOf == saidOf }

    private fun held(landings: List<Landing>): Boolean = landings.any { it.at !in resolution.cameToNothing }

    /** The share of a divided part [landings] went to, where they went to one. */
    private fun shareOf(landings: List<Landing>): Int? = landings.firstNotNullOfOrNull { resolution.divided[it.at] }

    // ----- The Age -----

    private fun ofTheAge(): ReadoutClause? {
        if (ages.isEmpty()) return null
        val handed = drawn.landed.filter { it.saidOf in ages }
        val (bans, rest) = handed.partition { landing -> landing.effects.any { it is Effect.Bans } }
        val templated = reading.handedOut.filter { it.part == null && it.effects.any { effect -> effect is Effect.Template } }.map { it.from }
        val pages = (rest.filter { it.at !in resolution.cameToNothing }.map { it.page } + templated).distinct().sorted()
        val struck = bans.map { it.page }.distinct().sorted().mapNotNull { termOf(it)?.copy(polarity = Polarity.EXCEPT) }
        return ReadoutClause(about = null, terms = pages.mapNotNull { termOf(it) } + struck)
    }

    // ----- A thing -----

    /**
     * What was said of [head] — a phrase's thing at [headPage], or the word a dangling page was drawn onto, which has no
     * page of its own — with what landed said of it at [saidOf].
     */
    private fun clausesOf(
        head: Word,
        headPage: Int?,
        saidOf: Int,
        part: Aspect?,
        polarity: Polarity,
        sitedIn: Identifier?,
        everywhere: Boolean,
        everyKind: Boolean,
    ): List<ReadoutClause> {
        val about = part ?: return emptyList()
        val landed = landedOf(saidOf)
        val own = landed.filter { if (headPage != null) it.page == headPage else it.word == head.name || it.word == words.pageFor(head) }
        val ofOthers = (landed - own.toSet()).groupBy { it.page }.filterValues(::held)
        val isNarrowed = polarity != Polarity.ASSERTED
        val narrowedBy = if (isNarrowed && held(landed)) narrowing(saidOf) else emptyList()
        if (narrowedBy.isNotEmpty()) return narrowed(head, narrowedBy, saidOf, about, polarity, sitedIn, everywhere)
        val pages = ofOthers.keys.sorted()
        if (pages.isEmpty() && !held(own)) return emptyList()
        val sense = headPage?.let(::senseReadAt) ?: head.defaultSense
        val amounts = pages.filter { page -> ofOthers[page].orEmpty().any { landing -> landing.aspect == about && landing.effects.any { it is Effect.Abundance } } }
        val members = pages.filter { page -> offersAMember(page) && ofOthers[page].orEmpty().any { it.aspect == about && it.namesMembers } }
        val substances = pages.filter { page -> ofOthers[page].orEmpty().any { landing -> landing.effects.any { it is Effect.MadeOf } } }
        val described = pages - amounts.toSet() - members.toSet()
        // One biome alone is `only` it, and a thing something else was said of is said to be so, not to be all.
        val saysEveryKind = everyKind && described.isEmpty() && polarity == Polarity.ASSERTED
        val headTerm = term(head, own)?.copy(
            quantifier = amounts.firstOrNull()?.let { written[it] } ?: ReadoutTerm.EVERY_KIND.takeIf { saysEveryKind },
            polarity = polarity,
            share = shareOf(own),
        ) ?: return emptyList()
        val confinedTo = sitedIn?.let(::biomeTerm)
        val body = own.firstNotNullOfOrNull { (it.place.members as? Members.Body)?.index }
        fun termsOf(of: List<Int>) = of.mapNotNull { page -> termOf(page)?.copy(share = shareOf(ofOthers[page].orEmpty())) }
        fun said(terms: List<ReadoutTerm>, subject: ReadoutTerm? = null) =
            listOf(ReadoutClause(about, terms, confinedTo, everywhere, body, subject = subject))

        val isThePartsPage = words.partPage(about)?.id == head.id
        val announces = own.any { landing -> landing.aspect == Aspect.PHENOMENA && landing.namesMembers }
        if (isThePartsPage && announces && pages.isEmpty()) {
            val asANoun = listOf(headTerm.copy(speech = Speech.NOUN))
            return listOf(ReadoutClause(Aspect.PHENOMENA, asANoun, confinedTo, everywhere))
        }
        if (isThePartsPage) {
            val emptied = own.any { landing -> landing.effects.any { it is Effect.Excludes && Effect.Excludes.EVERY_MEMBER in it.members } }
            val isAskedForWhole = own.any { landing -> landing.effects.isEmpty() && (landing.everywhere || landing.everyKind) }
            val itself = when {
                emptied -> listOf(headTerm.copy(polarity = Polarity.EXCEPT))
                isAskedForWhole -> listOf(headTerm.copy(quantifier = ReadoutTerm.EVERY_KIND))
                else -> emptyList()
            }
            fun isAnAmountOfTheWhole(landing: Landing) =
                landing.place.members == Members.All && landing.effects.any { it is Effect.Abundance }
            fun countsTheWholeAt(page: Int) = ofOthers[page].orEmpty().any(::isAnAmountOfTheWhole)
            val countsTheWhole = !emptied && amounts.any(::countsTheWholeAt)
            if (!countsTheWhole) {
                val rung = amounts.firstOrNull()?.let { written[it] }
                fun counted(page: Int) = termsOf(listOf(page)).map { if (page in members) it.copy(quantifier = rung) else it }
                return said((members + described).sorted().flatMap(::counted) + itself)
            }
            // An amount said of the whole, with whatever else was, "its phenomena are plentiful and foreboding", after
            // any it names: "its phenomena include infernos".
            val anAmount = said(termsOf(described.sorted()), subject = headTerm)
            return if (members.isEmpty()) anAmount else said(termsOf(members.sorted())) + anAmount
        }
        val mints = sense?.means.orEmpty().any { it is Effect.Mints }
        if (mints) {
            val shape = ReadoutShape(headTerm, termsOf(substances), termsOf(described - substances.toSet()))
            return listOf(ReadoutClause(about, emptyList(), confinedTo, everywhere, body, shape))
        }
        val tookACreature = members.isNotEmpty()
        val isAFormation = sense?.acceptanceOf(CoreConcepts.MEMBER)?.only == ValueFilter.Anything
        if (tookACreature && isAFormation) {
            val collective = ReadoutShape(headTerm, qualities = termsOf(described))
            val subject = termOf(members.first()) ?: return emptyList()
            return said(emptyList(), subject).map { it.copy(collective = collective) }
        }
        val meansMembers = sense?.means.orEmpty().any { it is Effect.Chooses || it is Effect.Admits || it is Effect.Restricts }
        val offersItself = sense?.offers.orEmpty().any { it.concept == CoreConcepts.MEMBER }
        val namesMembers = tookACreature || meansMembers || offersItself
        val hasSomethingSaidOfIt = described.isNotEmpty() || amounts.isNotEmpty()
        if (namesMembers && hasSomethingSaidOfIt) {
            return said(termsOf((members + described).sorted()), subject = headTerm)
        }
        val ownTerm = listOf(headTerm).takeIf { held(own) || members.isEmpty() }.orEmpty()
        return said(termsOf((members + described).sorted()) + ownTerm)
    }

    /**
     * A negated or `only` thing with what narrowed it, [pages], said together with its polarity over both: "no oak trees",
     * "only teeming villages", "no red trees". A member it took is what it is about.
     */
    private fun narrowed(
        head: Word,
        pages: List<Int>,
        saidOf: Int,
        about: Aspect,
        polarity: Polarity,
        sitedIn: Identifier?,
        everywhere: Boolean,
    ): List<ReadoutClause> {
        val placements = reading.phrases.firstOrNull { it.head == saidOf }?.placements.orEmpty()
        fun took(page: Int, isIt: (Placement) -> Boolean) = placements.any { it.from == page && isIt(it) }
        val members = pages.filter { page -> took(page) { it.offer.concept == CoreConcepts.MEMBER } }
        val amounts = pages.filter { page -> took(page) { placement -> placement.effects.any { it is Effect.Abundance } } } - members.toSet()
        val described = (pages - members.toSet() - amounts.toSet()).mapNotNull(::termOf)
        val named = members.mapNotNull(::termOf).ifEmpty { listOfNotNull(term(head, emptyList())) }.map { term ->
            val speech = if (term.speech == Speech.ADJECTIVE) Speech.PLURAL else term.speech
            term.copy(speech = speech, polarity = polarity, quantifier = amounts.firstOrNull()?.let { written[it] })
        }
        val confinedTo = sitedIn?.let(::biomeTerm)
        if (described.isEmpty()) return listOf(ReadoutClause(about, named, confinedTo, everywhere))
        return named.map { ReadoutClause(about, emptyList(), confinedTo, everywhere, shape = ReadoutShape(it, qualities = described)) }
    }

    /** The pages a negated or `only` thing took, which narrowed it: said with it, since it lands as one claim. */
    private fun narrowing(head: Int): List<Int> = reading.phrases.firstOrNull { it.head == head }?.placements.orEmpty()
        .flatMap { listOf(it.from) + it.carrying }.filter { it != head }.distinct().sorted()

    /** Whether the word at [page] offers a member — a creature, an oak, a landform — rather than describing one. */
    private fun offersAMember(page: Int): Boolean =
        senseReadAt(page)?.offers.orEmpty().any { it.concept == CoreConcepts.MEMBER }

    /** The sense the word at [page] was read in. */
    private fun senseReadAt(page: Int): Sense? =
        words.word(written[page])?.let { word -> reading.pages[page].sense?.let(word.senses::getOrNull) ?: word.defaultSense }

    private val Landing.aspect: Aspect get() = place.aspect

    private val Landing.namesMembers: Boolean get() = effects.any { it is Effect.Chooses || it is Effect.Admits }


    // ----- Terms -----

    /**
     * The term for the page at [page]: its word, said as the word that reshaped it or took it straight after it says it
     * where the language has that pairing — `north rising sun` is "rising in the north", by `prose.<namespace>.rising_north`,
     * and `north wind` "from the north" — and otherwise by vanilla's name where vanilla has one.
     */
    private fun termOf(page: Int): ReadoutTerm? {
        val word = words.word(written[page]) ?: return null
        val base = term(word, emptyList())?.copy(quantifier = ReadoutTerm.WHOLLY.takeIf { isAllOfSomething(page) }) ?: return null
        val reshaper = reading.placements.filter { it.from == page }.flatMap { it.carrying }.firstOrNull { it != page }
        val takenStraightAfter = reading.placements.firstOrNull { it.from == page && it.at == page + 1 }?.at
        val pairedWith = reshaper ?: takenStraightAfter ?: return base
        val pairing = "prose.${word.id.namespace}.${written[pairedWith]}_${written[page]}"
        val plain = if (reshaper != null) "${written[page]} ${written[reshaper]}" else base.plain
        return base.copy(nameKey = pairing, plain = plain)
    }

    /** Whether the page at [page] is a block something is made of throughout: `all stone age`. */
    private fun isAllOfSomething(page: Int): Boolean =
        reading.placements.any { it.from == page && it.offer.concept == CoreConcepts.WHOLLY }

    private fun term(word: Word, landed: List<Landing>): ReadoutTerm? = ReadoutTerm(
        word = word.id,
        speech = word.speech ?: Speech.ADJECTIVE,
        nameKey = nameKeyOf(word),
        plain = plainNameOf(word),
        share = shareOf(landed),
    )

    /** Vanilla's name for what a derived word is, where vanilla gives it one: a block's, a creature's, a biome's. */
    private fun nameKeyOf(word: Word): String? {
        val sense = word.defaultSense ?: return null
        val offersItself = sense.offers.any { it.concept == CoreConcepts.BLOCK && it.value == Value.Text(word.id.toString()) }
        return when {
            offersItself -> BuiltInRegistries.BLOCK.getOptional(word.id).map { it.descriptionId }.orElse(null)
            sense.kind == DerivedWords.CREATURE -> BuiltInRegistries.ENTITY_TYPE.getOptional(word.id).map { it.descriptionId }.orElse(null)
            sense.kind == DerivedWords.BIOME -> "biome.${word.id.namespace}.${word.id.path}"
            else -> null
        }
    }

    private fun plainNameOf(word: Word): String {
        val sense = word.defaultSense
        val isAPlacedFeature = sense?.kind == DerivedWords.FEATURE ||
            (word.id.namespace != MOD_NAMESPACE && sense?.offers.orEmpty().any { it.concept == CoreConcepts.MEMBER })
        return if (isAPlacedFeature) FeatureNames.legible(word.id.path) else word.id.path.replace('_', ' ')
    }

    private fun biomeTerm(biome: Identifier): ReadoutTerm = ReadoutTerm(
        word = biome,
        speech = Speech.NOUN,
        nameKey = "biome.${biome.namespace}.${biome.path}",
        plain = biome.path.replace('_', ' '),
    )

    // ----- Joining -----

    /** [clauses] with every two about the same subject in the same place made one, where the first stood. */
    private fun joined(clauses: List<ReadoutClause>): List<ReadoutClause> {
        fun subjectOf(clause: ReadoutClause) =
            listOf(clause.about, clause.subject?.word, clause.body, clause.confinedTo?.word, clause.everywhere)
        val mayJoin = clauses.filter { it.shape == null && it.collective == null }
        val gathered = mayJoin.groupBy(::subjectOf).mapValues { (_, same) ->
            same.first().copy(terms = same.flatMap { it.terms }.distinct())
        }
        val placed = mutableSetOf<List<Any?>>()
        return clauses.mapNotNull { clause ->
            if (clause !in mayJoin) return@mapNotNull clause
            val subject = subjectOf(clause)
            if (placed.add(subject)) gathered.getValue(subject) else null
        }
    }

    companion object {
        private val AGE: Identifier = "age".location()
        private const val MOD_NAMESPACE = Constants.MOD_ID
    }
}
