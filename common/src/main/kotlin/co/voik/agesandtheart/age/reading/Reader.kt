package co.voik.agesandtheart.age.reading

import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Bars
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.resolution.Effect
import co.voik.agesandtheart.age.words.Acceptance
import co.voik.agesandtheart.age.words.Audience
import co.voik.agesandtheart.age.words.CoreConcepts
import co.voik.agesandtheart.age.words.EffectTemplate
import co.voik.agesandtheart.age.words.JoinedPair
import co.voik.agesandtheart.age.words.Offer
import co.voik.agesandtheart.age.words.Outcome
import co.voik.agesandtheart.age.words.Sense
import co.voik.agesandtheart.age.words.Value
import co.voik.agesandtheart.age.words.ValueType
import co.voik.agesandtheart.age.words.Words
import co.voik.agesandtheart.math.mix64
import kotlin.random.Random

/**
 * Reads a row of pages (`notes/the-word-rework.md`): offers travel right over the terms the structure words arranged,
 * a describing word takes what it accepts and carries the rest on, and a thing either passes everything on to the
 * word after it, where that word takes what it offers, or closes a phrase — turning what reached it into effects and
 * dropping the rest. `age` hands what reaches it to every part that takes it. A page that placed nothing dangles.
 * Pure: the same words, pages, answers and seed read the same way every time.
 */
object Reader {
    fun read(words: Words, pages: List<String>, membership: Membership, seed: Long): Reading {
        val arrangement = Arrangement.of(pages, words)
        return Pass(words, pages, arrangement, membership, seed).read()
    }
}

/**
 * An offer on its way, with whatever a describing word folded into it, and the pages of the describing words that
 * reshaped it on the way — `setting` in `west setting sun` — which are placed where it is.
 */
private data class Travelling(
    val page: Int,
    val offer: Offer,
    val carrying: List<Travelling> = emptyList(),
    val joined: Int? = null,
    val reshapedBy: List<Int> = emptyList(),
)

private class Pass(
    private val words: Words,
    private val pages: List<String>,
    private val arrangement: Arrangement,
    private val membership: Membership,
    private val seed: Long,
) {
    private val matching = Matching(membership, words.concepts)
    private val fates = arrangement.fates.toMutableMap()
    private val senses = mutableMapOf<Int, Int>()
    private val phrases = mutableListOf<Phrase>()
    private val handedOut = mutableListOf<Placement>()
    private val placed = mutableSetOf<Int>()
    private var travelling = listOf<Travelling>()

    fun read(): Reading {
        val terms = arrangement.terms
        var passedOnFrom: Term? = null
        for ((index, term) in terms.withIndex()) {
            val reading = passedOnFrom?.let(term::saidAs) ?: term
            passedOnFrom = if (term.isAge) {
                handOut(term.pages.single())
                null
            } else {
                reading.takeIf { readTerm(reading, terms.drop(index + 1)) }
            }
        }
        handBackToTheAge(terms)
        val polarities = terms.flatMap { term -> term.pages.map { it to term.polarity } }.toMap()
        return Reading(
            pages = pages.indices.map { at ->
                PageRead(at, pages[at], senses[at], fateOf(at), polarities[at] ?: Polarity.ASSERTED)
            },
            phrases = phrases.toList(),
            handedOut = handedOut.toList(),
            arrival = arrangement.arrival,
        )
    }

    /**
     * A ban still travelling when the book ends is given to the last `age` before it, and a block it is all of likewise:
     * `age no dirt` is an Age with no dirt and `age all stone` one of stone, each being said of the whole Age wherever it
     * stands. Nothing else after the last `age` is.
     */
    private fun handBackToTheAge(terms: List<Term>) {
        val ofTheWholeAge = travelling.filter { it.offer.concept in OF_THE_WHOLE_AGE }
        val lastAge = terms.lastOrNull(Term::isAge) ?: return
        if (ofTheWholeAge.isEmpty()) return
        travelling = ofTheWholeAge
        handOut(lastAge.pages.single())
    }

    private fun fateOf(at: Int): Fate = when (val fate = fates[at]) {
        null -> if (at in placed) Fate.Placed else Fate.Dangles
        is Fate.PassedOn -> if (at in placed) fate else Fate.Dangles
        else -> fate
    }

    /** Reads [term], and says whether its things passed their pages on to the first of [after], which then closes the phrase. */
    private fun readTerm(term: Term, after: List<Term>): Boolean {
        val next = after.firstOrNull()
        val chosen = term.pages.map { at -> at to senseFor(at, term, after) }
        val (things, describing) = chosen.partition { (_, sense) -> sense.endsAPhrase }
        if (things.isEmpty()) {
            describe(term, describing)
            return false
        }
        val offered = things.flatMap { (at, sense) -> offersOf(at, sense, term) }
        val passesOn = next != null && !next.isAge && offered.any { takenByAnyOf(next, it.offer) } && !isDescribedItself(term, things, next)
        if (passesOn) {
            things.forEach { (at, _) -> fates[at] = Fate.PassedOn(next.pages.first()) }
            travelling = travelling.map { goingBy(things, it) } + offered
            return true
        }
        val reaching = travelling
        val goingOn = mutableListOf<Travelling>()
        for ((at, sense) in things) goingOn += close(at, sense, term, reaching, after)
        travelling = goingOn.distinct()
        return false
    }

    /** [reaching] as it goes on past [things] passing their own pages on, renamed where one of them renames it. */
    private fun goingBy(things: List<Pair<Int, Sense>>, reaching: Travelling): Travelling {
        if (reaching.offer.audience != Audience.Anyone) return reaching
        for ((at, sense) in things) {
            val renamed = sense.renamedInPassing(reaching.offer.concept) ?: continue
            return reaching.copy(offer = reaching.offer.copy(concept = renamed), reshapedBy = reaching.reshapedBy + at)
        }
        return reaching
    }

    /**
     * Whether [things] are a biome told something its part's page after it could not be, which stays the biome's own rather
     * than passing on with it: `red desert biomes` are red deserts. Struck or kept, it narrows the page as any other does.
     */
    private fun isDescribedItself(term: Term, things: List<Pair<Int, Sense>>, next: Term): Boolean {
        if (term.polarity != Polarity.ASSERTED || !isThePageOf(Aspect.BIOMES, next)) return false
        fun takes(sense: Sense, offer: Offer) = matching.acceptanceFor(sense, offer)?.let { matching.valueFits(sense, it, offer) } == true
        return things.any { (_, sense) ->
            travelling.any { takes(sense, it.offer) && !fitsAnyOf(next, it.offer) }
        }
    }

    /** Describing words, each taking a copy of what reached them; what none took travels on beside their offers. */
    private fun describe(term: Term, describing: List<Pair<Int, Sense>>) {
        var untaken = travelling
        val onward = mutableListOf<Travelling>()
        for ((at, sense) in describing) {
            val folded = mutableListOf<Travelling>()
            var tookSomething = false
            for (reaching in travelling) {
                val acceptance = matching.acceptanceFor(sense, reaching.offer) ?: continue
                if (!matching.valueFits(sense, acceptance, reaching.offer)) continue
                tookSomething = true
                untaken = untaken - reaching
                // What is folded or offered on is placed only where what carries it lands.
                if (acceptance.outcome is Outcome.Becomes || acceptance.outcome == Outcome.Drops) placed += reaching.page
                when (val outcome = acceptance.outcome) {
                    Outcome.Folds -> folded += reaching
                    is Outcome.Renames -> onward += reaching.copy(offer = reaching.offer.copy(concept = outcome.concept), reshapedBy = reaching.reshapedBy + at)
                    is Outcome.Scales -> onward += reaching.copy(
                        offer = reaching.offer.copy(value = scaled(reaching.offer.value, outcome.factor)),
                        reshapedBy = reaching.reshapedBy + at,
                    )
                    is Outcome.Becomes, Outcome.Drops -> Unit
                }
                if (sense.consumesWholePage) untaken = untaken.filter { it.page != reaching.page }
            }
            onward += offersOf(at, sense, term).filterNot { it.offer.onlyAlone && tookSomething }.map { it.copy(carrying = folded) }
        }
        travelling = untaken + onward
    }

    /**
     * A thing closing a phrase: what reaches it it takes where it accepts it, a member it takes naming the phrase in place
     * of its own; what it does not take is dropped, but for an offer from a page it took nothing of that is meant for
     * someone else, or that its part's own page straight after it may take — `plentiful inferno phenomena` is plentiful
     * phenomena, infernos among them — or, past a biome, that the thing after it takes: `stone jungle villages` is stone
     * villages. Returns what travels on to [after].
     */
    private fun close(at: Int, sense: Sense, term: Term, reaching: List<Travelling>, after: List<Term>): List<Travelling> {
        val next = after.firstOrNull()
        fates[at] = Fate.Closed
        placed += at
        // A negated or `only` thing is struck or kept as described, and only a description of member kinds can say which.
        val isNarrowed = term.polarity != Polarity.ASSERTED
        val taken = gathered(sense, reaching).flatMap { take(at, sense, it) }.map { if (isNarrowed) pickingOut(sense, it) else it }
        // `only teeming villages` keeps its villages teeming: an amount stacks on what `only` keeps, never on what `no` strikes.
        fun isAnAmountKept(placement: Placement) =
            term.polarity == Polarity.ONLY && placement.effects.isNotEmpty() && placement.effects.all { it is Effect.Abundance }
        fun narrows(placement: Placement) = placement.offer.concept in CoreConcepts.NARROWING || isAnAmountKept(placement)
        val placements = if (isNarrowed) taken.filter(::narrows) else taken
        placed += placements.flatMap { listOf(it.from) + it.carrying }
        val tookFrom = placements.flatMap { listOf(it.from) + it.carrying }.toSet()
        val tookAMember = placements.any { it.offer.concept == CoreConcepts.MEMBER }
        // What is said of a thing replaces what it says of itself: members as members, and a setting as the same setting.
        val named = if (tookAMember) sense.means.filterNot { namesMembersOf(it, sense.speaksFor) } else sense.means
        val saidOfIt = placements.flatMap(Placement::effects).mapNotNull { (it as? Effect.Sets)?.parameter }.toSet()
        val own = named.map { EffectTemplate.fencedTo(it, sense.speaksFor) }.filterNot { (it as? Effect.Sets)?.parameter in saidOfIt }
        phrases += Phrase(at, sense.speaksFor, own, placements, term.polarity, term.sitedIn, term.everywhere, term.everyKind, term.joined)
        val itsPartFollows = isThePageOf(sense.speaksFor, next)
        val thingAfter = after.firstOrNull { it.isAge || it.pages.any { page -> words.word(pages[page])?.defaultSense?.endsAPhrase == true } }
            ?.takeUnless { it.isAge || sense.biomeNamed == null }
        fun isForWhatFollows(it: Travelling) = itsPartFollows || (thingAfter != null && fitsAnyOf(thingAfter, it.offer))
        fun goesOn(it: Travelling) = it.page !in tookFrom && (it.offer.audience != Audience.Anyone || isForWhatFollows(it))
        return reaching.filter { travelling -> placements.none { it.from == travelling.page && it.offer == travelling.offer } }
            .filter(::goesOn)
    }

    /** Whether [term] is [part]'s own page: `phenomena` after `tempest`. */
    private fun isThePageOf(part: Aspect?, term: Term?): Boolean {
        val partPage = part?.let(words::partPage) ?: return false
        return term != null && !term.isAge && term.pages.any { words.word(pages[it])?.id == partPage.id }
    }

    /** What [sense] at [at] makes of [reaching] and what it carries: none where it does not take it. */
    private fun take(at: Int, sense: Sense, reaching: Travelling): List<Placement> {
        val acceptance = matching.acceptanceFor(sense, reaching.offer) ?: return emptyList()
        if (!matching.valueFits(sense, acceptance, reaching.offer)) return emptyList()
        val carried = reaching.carrying.flatMap { take(at, sense, it) }
        return listOf(placementOf(at, sense, sense.speaksFor, acceptance, reaching)) + carried
    }

    /**
     * [placement] as the bar it is on a struck or kept [sense], where its value picks out some members: `no red trees`. What
     * a word offers this part alone is a look it gives it, the grey of `frozen`'s leaves, and picks out none.
     */
    private fun pickingOut(sense: Sense, placement: Placement): Placement {
        val part = sense.speaksFor ?: return placement
        if (placement.offer.audience != Audience.Anyone) return placement
        val tag = sense.acceptanceOf(placement.offer.concept)?.picksOut?.tagFor(placement.offer.value) ?: return placement
        val bars = mapOf(tag to Bars.CARRIES_IT)
        val offer = placement.offer.copy(concept = CoreConcepts.BAR, value = Value.Bars(bars))
        return placement.copy(offer = offer, effects = listOf(Effect.Restricts(part, bars)))
    }

    /** The Age: what it accepts itself — a template, a ban — and the rest to every part that takes it, a block both ways. */
    private fun handOut(at: Int) {
        val age = words.word(pages[at])?.defaultSense
        val toParts = mutableListOf<Placement>()
        for (reaching in travelling.flatMap { listOf(it) + it.carrying }) {
            val ownAcceptance = age?.let { matching.acceptanceFor(it, reaching.offer, isTheAge = true) }
            if (ownAcceptance != null && reaching.offer.concept == CoreConcepts.BLOCK) {
                // Its formations are a phrase of the block's own, so nothing else said of the Age is said of them alone.
                if (matching.valueFits(age, ownAcceptance, reaching.offer)) {
                    handedOut += placementOf(reaching.page, null, null, ownAcceptance, reaching)
                    placed += reaching.page
                }
            } else if (ownAcceptance != null) {
                handedOut += placementOf(at, null, null, ownAcceptance, reaching)
                placed += reaching.page
                if (reaching.offer.concept == CoreConcepts.WHOLLY) toParts += builtOf(at, reaching)
                continue
            }
            for (part in Aspect.entries) {
                val taking = partTaking(part, reaching.offer) ?: continue
                toParts += placementOf(at, taking.page, part, taking.acceptance, reaching).copy(chance = taking.chance)
            }
        }
        val kept = withoutWhatAnAimedOfferReplaces(toParts)
        handedOut += kept
        placed += kept.flatMap { listOf(it.from) + it.carrying }
        travelling = emptyList()
    }

    /** A block the whole Age is of, as the rock, the ground and what is built take it themselves, each for certain. */
    private fun builtOf(at: Int, wholly: Travelling): List<Placement> {
        val block = wholly.copy(offer = wholly.offer.copy(concept = CoreConcepts.BLOCK))
        return BUILT_OF_A_BLOCK.mapNotNull { part ->
            val taking = partTaking(part, block.offer) ?: return@mapNotNull null
            placementOf(at, taking.page, part, taking.acceptance, block)
        }
    }

    /**
     * Where the whole Age hands a part a page's offer aimed at it by name, the page's offer of that concept to anyone does
     * not reach that part too: `looming age` presses the clouds down rather than raising them with the land. A concept a
     * part holds several values of is exempt, since those add up rather than replace one another.
     */
    private fun withoutWhatAnAimedOfferReplaces(placements: List<Placement>): List<Placement> {
        fun conceptAt(placement: Placement) = Triple(placement.from, placement.part, placement.offer.concept)
        fun holdsOneValue(placement: Placement): Boolean {
            val concept = words.concepts[placement.offer.concept]
            return concept?.joined != JoinedPair.DIVIDE && concept?.values != ValueType.WEIGHTS
        }
        val aimedAt = placements.filter { it.part != null && it.offer.audience == Audience.Part(it.part) }.map(::conceptAt).toSet()
        fun isReplaced(placement: Placement) =
            placement.offer.audience == Audience.Anyone && holdsOneValue(placement) && conceptAt(placement) in aimedAt
        return placements.filterNot(::isReplaced)
    }

    /**
     * How readily a part takes what the whole Age hands it: its own reluctance for what reaches everything, and none for
     * a meaning the word made for it by name — `frozen`'s pale halo comes on frozen's chance, not the rainbow's.
     */
    private fun willingness(acceptance: Acceptance, offer: Offer, part: Aspect): Double {
        val isNamedOutright = (offer.value as? Value.Text)?.isTag == false
        return when {
            offer.audience == Audience.Part(part) -> Offer.CERTAIN
            isNamedOutright -> acceptance.chanceNamedFromWholeAge
            else -> acceptance.chanceFromWholeAge
        }
    }

    private fun placementOf(at: Int, sense: Sense?, part: Aspect?, acceptance: Acceptance, reaching: Travelling): Placement {
        val offer = reaching.offer.copy(value = matching.filled(reaching.offer))
        val effects = matching.effectsOf(sense, part, acceptance, reaching.offer)
        val alongWithIt = reaching.carrying.map(Travelling::page) + reaching.reshapedBy
        return Placement(reaching.page, offer, at, part, effects, alongWithIt, reaching.joined, reachesHeldBack = acceptance.reachesHeldBack)
    }

    /**
     * What reaches a thing, with the parts several words give one concept made of parts gathered into one offer where
     * none gives a part twice — `ancient porous landmass` is porous at a great amount — the later pages placed with it.
     */
    private fun gathered(sense: Sense, reaching: List<Travelling>): List<Travelling> {
        val gathering = mutableListOf<Travelling>()
        for (travelling in reaching) {
            val parts = travelling.offer.value as? Value.Parts
            val joinsAt = if (parts == null || matching.acceptanceFor(sense, travelling.offer) == null) -1 else gathering.indexOfFirst { earlier ->
                val earlierParts = earlier.offer.value as? Value.Parts
                val isOfOneConcept = earlier.offer.concept == travelling.offer.concept && matching.acceptanceFor(sense, earlier.offer) != null
                isOfOneConcept && earlierParts?.with(parts) != null
            }
            if (joinsAt < 0) {
                gathering += travelling
                continue
            }
            val earlier = gathering[joinsAt]
            val together = (earlier.offer.value as? Value.Parts)?.with(parts ?: continue) ?: continue
            gathering[joinsAt] = earlier.copy(offer = earlier.offer.copy(value = together), reshapedBy = earlier.reshapedBy + travelling.page + travelling.reshapedBy)
        }
        return gathering
    }

    /**
     * Whether any word of [term] has a sense that takes [offer] — the lookahead. It reads the concept and the part a member
     * belongs to, never a group's filter: `sheep fliers` passes the sheep on, to be refused there.
     */
    private fun takenByAnyOf(term: Term, offer: Offer): Boolean = term.pages.any { at ->
        words.word(pages[at])?.senses.orEmpty().any { matching.acceptanceFor(it, offer) != null && !matching.isAMemberOfAnotherPart(it, offer) }
    }

    /**
     * Whether any word of [term] has a sense that would take [offer] and its value: what choosing a sense asks of the term
     * after, where the lookahead that passes an offer on does not look at the value.
     */
    private fun fitsAnyOf(term: Term, offer: Offer): Boolean = term.pages.any { at ->
        words.word(pages[at])?.senses.orEmpty().any { sense ->
            val isRead = !sense.onlyWherePut || term.sitedIn != null || term.everywhere
            val acceptance = matching.acceptanceFor(sense, offer).takeIf { isRead }
            acceptance != null && matching.valueFits(sense, acceptance, offer)
        }
    }

    /**
     * What the page at [at] offers in [sense]: a block made a ban for the Age where `no` stood before it, and all of what
     * takes it where `all` did. A word with a ban of its own (`snowfall`) offers that alone after `no`, and never otherwise.
     */
    private fun offersOf(at: Int, sense: Sense, term: Term): List<Travelling> = offersSaidAs(sense, term.polarity).map { offer ->
        val isABlock = !sense.endsAPhrase && offer.concept == CoreConcepts.BLOCK
        val offered = when {
            isABlock && term.polarity == Polarity.EXCEPT -> offer.copy(concept = CoreConcepts.BAN, audience = Audience.TheAge)
            isABlock && term.everyKind -> offer.copy(concept = CoreConcepts.WHOLLY)
            else -> offer
        }
        Travelling(at, offered, joined = term.joined)
    }

    private fun offersSaidAs(sense: Sense, polarity: Polarity): List<Offer> {
        val (bans, others) = sense.offers.partition { it.concept == CoreConcepts.BAN }
        return if (polarity == Polarity.EXCEPT && bans.isNotEmpty()) bans else others
    }

    /**
     * The sense [at] is read in: the one that places most of the pages reaching it, by taking or letting through to a
     * term after that would take it; then the one marked default; then whether the term after takes what it offers; then
     * the seed's. A describing sense nothing after it takes ([isReadLater]) is never chosen, nor one a place was said of.
     * So `teeming large beds piles` is the furniture, the default, the piles taking what it lets through; `clay beds` the
     * feature, which alone takes a block; `beds age` the feature, since the furniture is never said of the whole Age; and
     * `torchflower in jungle` the plant, where `torchflower patches` are of the block. A block said before a word that is
     * a block itself is never let through, since the two would argue over the next word: `clay beds lakes` are beds of clay,
     * and lakes. A name shared by a member and a
     * whole part is the whole where something is said of it or it is struck, `red ocean` and `no ocean`, and the member
     * where it is only named or a word after it takes it: `ocean biomes`.
     */
    private fun senseFor(at: Int, term: Term, after: List<Term>): Sense {
        val next = after.firstOrNull()
        val all = words.word(pages[at])?.senses.orEmpty()
        val isSaidOfAPlace = term.sitedIn != null || term.everywhere
        val wherePut = all.indexOfFirst { it.onlyWherePut }.takeIf { isSaidOfAPlace && it >= 0 }
        val chosen = wherePut ?: if (all.size == 1) 0 else {
            val nextReads = next != null && !next.isAge
            fun passes(sense: Sense) = nextReads && sense.offers.any { fitsAnyOf(requireNotNull(next), it) }
            fun hasAReader(sense: Sense): Boolean = sense.endsAPhrase || (!isSaidOfAPlace && isReadLater(at, sense, term, after))
            fun placed(sense: Sense): Int {
                val letsThrough = nextReads && (!sense.endsAPhrase || passes(sense))
                val isABlock = sense.offers.any { it.concept == CoreConcepts.BLOCK }
                fun argues(offer: Offer) = isABlock && offer.concept == CoreConcepts.BLOCK && (offer.value as? Value.Text)?.isTag == false
                fun placesIt(offer: Offer): Boolean {
                    val takesIt = matching.acceptanceFor(sense, offer) != null
                    val nextTakesIt = letsThrough && !argues(offer) && fitsAnyOf(requireNotNull(next), offer)
                    return takesIt || nextTakesIt
                }
                return travelling.filter { placesIt(it.offer) }.map { it.page }.distinct().size
            }
            val anywhere = all.indices.filterNot { all[it].onlyWherePut }
            val readable = anywhere.filter { hasAReader(all[it]) }.ifEmpty { anywhere }
            val mostPlaced = readable.maxOf { placed(all[it]) }
            val placingMost = readable.filter { placed(all[it]) == mostPlaced }
            val taken = placingMost.filter { passes(all[it]) }
            val passing = taken.ifEmpty { placingMost }
            val isDescribedOrStruck = mostPlaced > 0 || term.polarity == Polarity.EXCEPT
            val whole = placingMost.firstOrNull { words.isAPartsPage(all[it]) }.takeIf { isDescribedOrStruck && taken.isEmpty() }
            whole ?: placingMost.firstOrNull { all[it].isDefault }
                ?: passing[Random(mix64(seed xor at.toLong())).nextInt(passing.size)]
        }
        if (all.size > 1) senses[at] = chosen
        return all[chosen]
    }

    /**
     * Whether anything in [after] takes what the page at [at] offers in the describing [sense]: a word it reaches before a
     * thing closes the phrase without it, or an `age` that hands it to a part. A ban waits for whichever `age` there is.
     */
    private fun isReadLater(at: Int, sense: Sense, term: Term, after: List<Term>): Boolean {
        var goingOn = offersOf(at, sense, term).map(Travelling::offer)
        if (after.isNotEmpty() && goingOn.any { it.concept == CoreConcepts.BAN }) return true
        for (later in after) {
            if (later.isAge) return goingOn.any { ageTakes(later.pages.single(), it) }
            if (goingOn.any { fitsAnyOf(later, it) }) return true
            val closesAPhrase = later.pages.any { page -> words.word(pages[page])?.senses.orEmpty().all(Sense::endsAPhrase) }
            if (closesAPhrase) goingOn = goingOn.filter { it.audience != Audience.Anyone }
        }
        return false
    }

    /** Whether the `age` at [at] takes [offer] itself, or may hand it to a part that does. */
    private fun ageTakes(at: Int, offer: Offer): Boolean {
        val takesItItself = words.word(pages[at])?.defaultSense?.let { matching.acceptanceFor(it, offer, isTheAge = true) } != null
        return takesItItself || Aspect.entries.any { part -> partTaking(part, offer) != null }
    }

    /** How [part]'s own page takes [offer] from the whole Age, and how readily; null where it does not. */
    private fun partTaking(part: Aspect, offer: Offer): PartTaking? {
        val page = words.partPage(part)?.defaultSense ?: return null
        val acceptance = matching.acceptanceFor(page, offer, isTheAge = true) ?: return null
        val chance = offer.chanceFromWholeAge * willingness(acceptance, offer, part)
        return if (chance > 0.0 && matching.valueFits(page, acceptance, offer)) PartTaking(page, acceptance, chance) else null
    }

    private class PartTaking(val page: Sense, val acceptance: Acceptance, val chance: Double)

    private fun scaled(value: Value, factor: Double): Value = if (value is Value.Amount) Value.Amount(value.multiple * factor) else value

    private fun namesMembersOf(effect: Effect, part: Aspect?): Boolean = when (effect) {
        is Effect.Chooses -> effect.aspect == part
        is Effect.Admits -> effect.aspect == part
        is Effect.Restricts -> effect.aspect == part
        else -> false
    }

    private companion object {
        /** What is said of the whole Age whether it stands before the `age` or after it. */
        val OF_THE_WHOLE_AGE = setOf(CoreConcepts.BAN, CoreConcepts.WHOLLY)

        /** The parts of the world a block can be the stuff of. */
        val BUILT_OF_A_BLOCK = listOf(Aspect.TERRAIN, Aspect.SURFACE, Aspect.STRUCTURES)
    }
}
