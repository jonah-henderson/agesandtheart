package co.voik.agesandtheart.age.resolution

import co.voik.agesandtheart.age.Flaw
import co.voik.agesandtheart.age.Register
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Materials
import co.voik.agesandtheart.age.word.MaterialTable
import net.minecraft.world.level.levelgen.XoroshiroRandomSource

/**
 * One book being resolved: the world it is resolved against, what landed, the Age's draw, and the flaws found so
 * far. Each part of the resolver is written against it — catalogues, steering, populations, mintings.
 */
internal class Resolving(
    val world: WorldFacts,
    landings: List<Landing>,
    val draw: Long,
    /** Where the pages could land before the draw; a page that dangled lands elsewhere too, and is not charged there. */
    private val couldLand: Set<LandingAt> = landings.map(Landing::at).toSet(),
) {

    /**
     * What landed, with every material asked for by tag settled to one block for this Age: the block named for the same
     * thing where one answers it, or else one drawn.
     */
    val said: List<Landing> = landings.map { materialised(it, landings) }

    val flaws = mutableListOf<Flaw>()

    /** What came to nothing of what landed, by where it landed — the names of [Landing.decisions] lost there. */
    private val lost = mutableMapOf<LandingAt, MutableSet<String>>()

    /** Which share of a divided part each landing went to. */
    private val shares = mutableMapOf<LandingAt, Int>()

    /** Records that [decision] of [landing] came to nothing — [Decision.WHOLE] for all of it. */
    fun lose(landing: Landing, decision: String) {
        lost.getOrPut(landing.at) { mutableSetOf() } += decision
    }

    /** Records that [landing] went to the [share]th part of a part divided between rival words. */
    fun divide(landing: Landing, share: Int) {
        shares[landing.at] = share
    }

    /**
     * Records the share each of [groups] went to of [aspect] divided between them — unless `and` joined them all,
     * which is a division the writer asked for and reads as one. One between rivals marks [aspect] [contested] and is
     * charged as they would be had they clashed ([rivalsDividing]).
     */
    fun divide(aspect: Aspect, groups: List<List<Landing>>) {
        if (groups.size < 2) return
        val joinings = groups.flatten().map { it.joined }.distinct()
        val askedFor = joinings.size == 1 && joinings.single() != null
        if (askedFor) return
        contested += aspect
        for ((share, group) in groups.withIndex()) group.forEach { divide(it, share) }
        flaws += rivalsDividing(aspect, groups).filter { rivals -> flaws.none { it.words.toSet() == rivals.words.toSet() } }
    }

    /**
     * One flaw per pair of words given ground of their own in [aspect] without `and` between them. Only what the pages
     * could do is charged, as a clash is (the-world-model.md §8): certainties where they could land. A suggestion meeting
     * a certainty yields uncharged, two suggestions would be charged at some seeds and not others, and so would a page
     * that dangled, which its clash already charged.
     */
    private fun rivalsDividing(aspect: Aspect, groups: List<List<Landing>>): List<Flaw> {
        fun isCharged(landing: Landing) = landing.chance >= CERTAIN && landing.at in couldLand
        val certain = groups.map { group -> group.filter(::isCharged) }
        val found = mutableListOf<Flaw>()
        for (first in certain.indices) {
            for (second in first + 1..<certain.size) {
                for (one in certain[first]) {
                    for (other in certain[second]) {
                        val areRivals = one.word != other.word && !one.isJoinedTo(other)
                        if (areRivals) found += flaw(Register.INCOHERENT, listOf(one, other).sortedBy { it.page }, aspect)
                    }
                }
            }
        }
        return found.distinctBy { it.words.toSet() }
    }

    private val contested = mutableSetOf<Aspect>()

    /** Whether [aspect] was divided between rival words rather than between words `and` joined. */
    fun wasContested(aspect: Aspect): Boolean = aspect in contested

    /** Which share of a divided part each landing went to, where one was divided. */
    fun divisions(): Map<LandingAt, Int> = shares.toMap()

    /** What came to nothing at each place a landing reached, by the decisions it made there ([Effect.decision]). */
    fun lostDecisions(): Map<LandingAt, Set<String>> = lost.mapValues { it.value.toSet() }

    /** Where everything that landed came to nothing. */
    fun cameToNothing(): Set<LandingAt> = said.groupBy { it.at }.filter { (at, landings) ->
        val lostHere = lost[at] ?: return@filter false
        Decision.WHOLE in lostHere || landings.flatMap { it.decisions }.all { it in lostHere }
    }.keys

    private val mintingClauses = mintingClausesIn(said)

    /** What lands on [aspect], but for what a minting's clause said beside it, which only the minting spends. */
    fun speakingTo(aspect: Aspect): List<Landing> =
        said.filter { it.aspect == aspect && mintingClauseOf(it, mintingClauses) == null }

    /** [landings] firmest first ([firmestFirst]), ties settled by the Age's draw. */
    fun ranked(aspect: Aspect, landings: List<Landing>): List<Landing> = landings.sortedWith(firmestFirst(aspect, draw))

    fun flaw(register: Register, landings: List<Landing>, aspect: Aspect?, tags: List<String> = emptyList()): Flaw {
        val oneForEachWord = landings.distinctBy(Landing::word)
        return Flaw(register, oneForEachWord.map(Landing::word), aspect, tags, oneForEachWord.map(Landing::page))
    }

    /** [landing] with each material it asks for by tag — `"stone": "#frozen"` — drawn to one block for this Age. */
    private fun materialised(landing: Landing, all: List<Landing>): Landing {
        val asksByTag = landing.effects.any { it is Effect.Sets && MaterialTable.asksByTag(it.parameter.name, it.value) }
        if (!asksByTag) return landing
        fun namedAnswering(effect: Effect.Sets): String? = all.asSequence()
            .filter { it !== landing && it.place == landing.place && it.sitedIn == landing.sitedIn }
            .mapNotNull { it.settings[effect.parameter.name] }
            .firstOrNull { !Materials.isQuery(it) && world.answers(it, effect.value) }
        val drawn = landing.effects.mapNotNull { effect ->
            if (effect !is Effect.Sets || !MaterialTable.asksByTag(effect.parameter.name, effect.value)) return@mapNotNull effect
            namedAnswering(effect)?.let { return@mapNotNull effect.copy(value = it) }
            val seed = draw xor landing.word.hashCode().toLong() xor effect.parameter.name.hashCode().toLong() xor MATERIAL_SALT
            world.drawnMaterial(effect.value, effect.parameter.name, seed)?.let { effect.copy(value = it) }
        }
        return landing.copy(effects = drawn)
    }

    companion object {
        // Arbitrary large odds, only ever needed to decorrelate one draw from another.
        const val ASPECT_STRIDE = 0x1F3B_5D79L
        const val TERRITORY_STRIDE = 0x4C9E_1A2BL
        const val COMPANY_SALT = 0x600D_C0A1L
        const val STRICTNESS_SALT = 0x5721_C7L
        const val UNASKED_LAND_SALT = 0x1A4D_0F2EL
        const val WORD_MIXER = -0x61c8_8646_80b5_83ebL
        private const val MATERIAL_SALT = 0x3A7E_41A1L
        private const val CERTAIN = 1.0
    }
}

/**
 * Firmest first: what is said of a part before what the whole Age handed it, then choosing and settling before barring
 * before leaning, then the likelier, then the higher bar — and where all of that ties, [draw], never the order the pages
 * were laid in (`the-world-model.md` §5).
 */
internal fun firmestFirst(aspect: Aspect, draw: Long): Comparator<Landing> =
    compareBy<Landing> { it.fromTheWholeAge }
        .thenByDescending { it.firmness }
        .thenByDescending { it.chance }
        .thenByDescending { it.highestBar }
        .thenBy { landing ->
            XoroshiroRandomSource(draw xor (aspect.ordinal * Resolving.ASPECT_STRIDE) xor (landing.word.hashCode().toLong() * Resolving.WORD_MIXER))
                .nextLong()
        }
