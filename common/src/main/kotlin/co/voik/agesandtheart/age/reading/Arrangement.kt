package co.voik.agesandtheart.age.reading

import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Materials
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.resolution.Effect
import co.voik.agesandtheart.age.words.CoreConcepts
import co.voik.agesandtheart.age.words.Sense
import co.voik.agesandtheart.age.words.Value
import co.voik.agesandtheart.age.words.Word
import co.voik.agesandtheart.age.words.Words
import net.minecraft.resources.Identifier

/**
 * A word, or words `and` joined, with what the structure words around it said of it. Offers travel over terms, and a
 * joined term's words share what reaches them.
 */
data class Term(
    val pages: List<Int>,
    val polarity: Polarity = Polarity.ASSERTED,
    val sitedIn: Identifier? = null,
    val everywhere: Boolean = false,
    /** Whether every kind of it is meant, `all monsters`, or of a block, all of what it is said of: `all stone age`. */
    val everyKind: Boolean = false,
    /** Whether an `of` turned this round to stand after the word it is said of: `herds` in `herds of warden`. */
    val saidOfWhatFollows: Boolean = false,
    val isAge: Boolean = false,
) {
    /** The page of the `and` group, where `and` joined several. */
    val joined: Int? get() = pages.first().takeIf { pages.size > 1 }

    /**
     * This term closing the phrase [passedOn] handed its pages to, taking what the structure words said of it where it
     * says nothing of its own: `no zombie inhabitants` strikes the zombies, the head standing last.
     */
    fun saidAs(passedOn: Term): Term = copy(
        polarity = if (polarity == Polarity.ASSERTED) passedOn.polarity else polarity,
        sitedIn = sitedIn ?: passedOn.sitedIn,
        everywhere = everywhere || passedOn.everywhere,
        everyKind = everyKind || passedOn.everyKind,
    )
}

/** A row of pages arranged into terms by its structure words, before anything travels. */
data class Arrangement(val terms: List<Term>, val fates: Map<Int, Fate>, val arrival: Arrival?) {
    companion object {
        fun of(pages: List<String>, words: Words): Arrangement {
            val arranging = Arranging(pages, words)
            var at = 0
            while (at < pages.size) {
                val word = arranging.word(at)
                val structure = arranging.structureAt(at)
                at += when {
                    word == null -> 1.also { arranging.fates[at] = Fate.Unknown }
                    structure != null -> 1 + structure.arrange(at, arranging)
                    else -> 1.also { arranging.addWord(at) }
                }
            }
            arranging.finish()
            return Arrangement(arranging.terms.toList(), arranging.fates.toMap(), arranging.arrival)
        }
    }
}

/** The biome this names, where it is one: the one member of the biomes it chooses. */
internal val Sense.biomeNamed: Identifier?
    get() {
        val choice = means.singleOrNull() as? Effect.Chooses ?: return null
        return if (choice.aspect == Aspect.BIOMES) Identifier.tryParse(choice.member) else null
    }

/** The arranging under way, as the structure words see it. */
class Arranging internal constructor(val pages: List<String>, private val words: Words) {
    val terms = mutableListOf<Term>()
    val fates = mutableMapOf<Int, Fate>()
    var arrival: Arrival? = null
    private var pendingPolarity: Pair<Int, Polarity>? = null
    private var pendingEveryKind: Int? = null
    private var placeOfEveryKind: Identifier? = null

    fun word(at: Int): Word? = pages.getOrNull(at)?.let(words::word)

    fun senseAt(at: Int): Sense? = word(at)?.defaultSense

    /** The last term where its last word may be read as a thing, by its default or by another of its senses. */
    fun lastThing(): Term? = lastTerm()?.takeIf { term -> !term.isAge && word(term.pages.last())?.senses.orEmpty().any(Sense::endsAPhrase) }

    fun structureAt(at: Int): StructureWord? = senseAt(at)?.behaviour?.let(StructureWords::named)

    /** Whether the page at [at] is a word that is neither unknown nor a structure word. */
    fun isPlainWord(at: Int): Boolean = word(at) != null && structureAt(at) == null

    fun lastTerm(): Term? = terms.lastOrNull()

    fun replaceLast(term: Term) {
        terms[terms.lastIndex] = term
    }

    /**
     * The last term, [thing], put in one biome, or in every place where [sitedIn] is null. A kind of tree is a thing only
     * once it is put somewhere, so what waited for one is its: `no acacia in savanna`.
     */
    fun putLast(thing: Term, sitedIn: Identifier?) {
        val put = if (sitedIn == null) thing.copy(everywhere = true) else thing.copy(sitedIn = sitedIn)
        val wasAThing = thing.pages.any { senseAt(it)?.endsAPhrase == true }
        if (wasAThing) return replaceLast(put)
        replaceLast(put.copy(polarity = pendingPolarity?.second ?: put.polarity, everyKind = put.everyKind || pendingEveryKind != null))
        pendingPolarity = null
        pendingEveryKind = null
    }

    fun binds(vararg pages: Int) = pages.forEach { fates[it] = Fate.Structure }

    fun dangles(at: Int) {
        fates[at] = Fate.Dangles
    }

    fun awaitThing(at: Int, polarity: Polarity) {
        pendingPolarity?.let { (waiting, _) -> dangles(waiting) }
        pendingPolarity = at to polarity
        binds(at)
    }

    fun awaitEveryKind(at: Int) {
        pendingEveryKind?.let(::dangles)
        pendingEveryKind = at
        binds(at)
    }

    fun addAge(at: Int) {
        pendingPolarity?.let { (waiting, _) -> dangles(waiting) }
        pendingPolarity = null
        pendingEveryKind?.let(::dangles)
        pendingEveryKind = null
        terms += Term(listOf(at), isAge = true)
        binds(at)
    }

    /**
     * A plain word, as a term of its own, taking any polarity waiting for it: a thing takes it, and a word offering only
     * blocks takes `no` as a ban (`no snow`), as does one with a ban of its own (`no snowfall`). A describing word
     * lets it pass on to the thing it describes: `no red trees`.
     * A waiting `all` is taken by the next thing alike, beside any polarity, or by a block what follows can be all of.
     */
    fun addWord(at: Int) {
        val sense = senseAt(at)
        val waiting = pendingPolarity
        val isAThing = sense?.endsAPhrase == true
        val offersOnlyBlocks = sense != null && sense.offers.isNotEmpty() && sense.offers.all { it.concept == CoreConcepts.BLOCK }
        val offersABan = sense?.offers.orEmpty().any { it.concept == CoreConcepts.BAN }
        val isBanned = waiting?.second == Polarity.EXCEPT && (offersOnlyBlocks || offersABan)
        val takesIt = waiting != null && (isAThing || isBanned)
        if (takesIt) pendingPolarity = null
        if (isBanned) pendingEveryKind = null
        if (pendingEveryKind != null && isABlockOfAll(at)) {
            pendingEveryKind = null
            terms += Term(listOf(at), everyKind = true)
            return
        }
        val biome = biomeNamedAt(at)
        val isAwaited = isAThing && pendingEveryKind != null
        // `all jungle trees` is every kind of tree in the jungle, where `all jungle` alone would be nothing but jungle.
        val isThePlaceOfWhatFollows = isAwaited && biome != null && senseAt(at + 1)?.speaksFor in STANDS_IN_A_BIOME
        if (isThePlaceOfWhatFollows) placeOfEveryKind = biome
        val isEveryKind = isAwaited && !isThePlaceOfWhatFollows
        val sitedIn = placeOfEveryKind.takeIf { isEveryKind }
        if (isEveryKind) {
            pendingEveryKind = null
            placeOfEveryKind = null
        }
        val polarity = when {
            takesIt -> waiting.second
            isEveryKind && biome != null -> Polarity.ONLY
            else -> Polarity.ASSERTED
        }
        terms += Term(listOf(at), polarity, sitedIn = sitedIn, everyKind = isEveryKind)
    }

    /** Whether the page at [at] is a block that the thing or `age` it is said of can be all of. */
    private fun isABlockOfAll(at: Int): Boolean {
        val sense = senseAt(at) ?: return false
        val block = sense.offers.singleOrNull { it.concept == CoreConcepts.BLOCK }?.value as? Value.Text ?: return false
        val isSolid = !block.isTag && Materials.makesAWorld(block.text) && !Materials.holdsAFluid(block.text)
        return !sense.endsAPhrase && isSolid && canBeAllOfABlock(at + 1)
    }

    /**
     * Whether what is described at [from] takes a block as the whole of it: an `age`, structures or trees. Describing
     * words and what `and` joins are passed over, and so is a biome where it stands before one: `all stone jungle villages`.
     * Where nothing more is described it is said of the `age` before, as a ban is.
     */
    private fun canBeAllOfABlock(from: Int): Boolean {
        var isPastABiome = false
        for (at in from..pages.lastIndex) {
            val structure = structureAt(at)
            if (structure == StructureWord.And) continue
            if (structure != null) return structure == StructureWord.Age && !isPastABiome
            val sense = senseAt(at) ?: continue
            if (!sense.endsAPhrase) continue
            if (sense.biomeNamed != null) {
                isPastABiome = true
                continue
            }
            // A minted thing is of its one block already: `all gold_block pyramids` is every one.
            return sense.acceptanceOf(CoreConcepts.WHOLLY) != null && sense.means.none { it is Effect.Mints }
        }
        return terms.any(Term::isAge) && !isPastABiome
    }

    internal fun finish() {
        pendingPolarity?.let { (waiting, _) -> dangles(waiting) }
        pendingEveryKind?.let(::dangles)
    }

    /** Whether the page at [at] is [part]'s own. */
    fun isThePageOf(part: Aspect, at: Int): Boolean = word(at)?.let { it.id == words.partPage(part)?.id } == true

    /** The biome [at] names, where its word is one: the one member of the biomes it chooses. */
    fun biomeNamedAt(at: Int): Identifier? = senseAt(at)?.biomeNamed

    private companion object {
        /** The parts whose things can be put in one biome. */
        val STANDS_IN_A_BIOME = setOf(Aspect.FEATURES, Aspect.SPAWNS, Aspect.STRUCTURES)
    }
}
