package co.voik.agesandtheart.desk

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus
import co.voik.agesandtheart.age.aspect.Sky
import co.voik.agesandtheart.age.reward.PaperTreeWindow
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier

/**
 * What the frequency tuner proposes: a book the writer could bind, from their own words, within the desk's tier, as
 * unstable as the interference dial says and no more — the same one for the same signal.
 */
@Tags(NEEDS_REGISTRIES)
class ProposedBookCheck : FunSpec({

    val vocabulary by lazy { ShippedCorpus.vocabulary }
    val registries: RegistryAccess by lazy { RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY) }
    val everyWord by lazy { vocabulary.allWords.map { it.id } }
    val seeds = (0..<SIGNALS).map { Tuning.CENTRED.withDial(it % Tuning.DIALS, it % Tuning.STEPS).seed + it }

    fun propose(seed: Long, tier: ProposalTier, step: Int, known: Collection<Identifier> = everyWord) =
        ProposedBook.of(vocabulary, registries, known, seed, tier, InterferenceBand.of(step))

    /** What is wrong with [proposed] for [tier] and [step] at [seed], or null where nothing is. */
    fun complaintAbout(proposed: List<Identifier>, seed: Long, tier: ProposalTier, step: Int): String? {
        val pages = proposed.map(Identifier::getPath)
        val band = InterferenceBand.of(step)
        val written = vocabulary.written(pages, seed)
        val index = written.resolution.instability.index
        fun isTheAge(id: Identifier) = vocabulary.word(id)?.let(vocabulary::isTheAge) == true
        val inkOutOfTier = proposed.filterNot(::isTheAge).filter { id ->
            vocabulary.word(id)?.let { vocabulary.ink.tierFor(it, registries) } !in tier.inks
        }
        val structurePages = proposed.filter { id -> vocabulary.word(id)?.let(vocabulary::isAStructureWord) == true && !isTheAge(id) }
        return when {
            proposed.size > tier.mostPages -> "${proposed.size} pages: $pages"
            !written.reading.readsAsLaid -> "does not read as laid: $pages"
            index !in band.least..band.most -> "instability $index outside ${band.least}..${band.most}: $pages"
            inkOutOfTier.isNotEmpty() -> "inks beyond the tier: $inkOutOfTier"
            structurePages.isNotEmpty() && !tier.usesStructurePages -> "structure pages below the third tier: $structurePages"
            else -> null
        }
    }

    test("a proposal at a few interferences is valid at every tier") {
        val bad = mutableListOf<String>()
        for (tier in ProposalTier.entries) for (step in SAMPLED_STEPS) for (seed in seeds.take(SAMPLED_SIGNALS)) {
            val proposed = propose(seed, tier, step)
            if (proposed.isNotEmpty()) complaintAbout(proposed, seed, tier, step)?.let { bad += "$tier, step $step, seed $seed: $it" }
        }
        val silent = ProposalTier.entries.filter { tier -> seeds.take(SAMPLED_SIGNALS).all { propose(it, tier, 0).isEmpty() } }
        check(silent.isEmpty()) { "nothing coherent was proposed at $silent, so this checks nothing there" }
        check(bad.isEmpty()) { bad.joinToString("\n") }
    }

    test("the same signal proposes the same book") {
        val seed = Tuning.CENTRED.seed
        check(propose(seed, ProposalTier.THIRD, 3) == propose(seed, ProposalTier.THIRD, 3))
    }

    test("a writer who knows only a few words is proposed only those") {
        val known = listOf("age", "gentle", "pillared", "landmass", "frozen", "sky").mapNotNull { name ->
            everyWord.firstOrNull { it.path == name }
        }
        val proposed = seeds.flatMap { propose(it, ProposalTier.SECOND, 0, known) }
        check(proposed.isNotEmpty()) { "nothing was proposed from $known" }
        check(proposed.all { it in known }) { "proposed words the writer does not know: ${proposed - known.toSet()}" }
    }

    test("nothing proposed grows paper trees or holds a sun at the horizon") {
        val known = everyWord.filter { it.path in setOf("age", "setting", "rising", "polar", "tidal", "sun", "moon", "west") }
        val proposed = seeds.map { seed -> seed to propose(seed, ProposalTier.THIRD, 0, known).map(Identifier::getPath) }
        val held = proposed.filter { (seed, pages) ->
            val composition = vocabulary.written(pages, seed).resolution.composition
            Sky.hangsASunAtTheHorizon(composition) || PaperTreeWindow.wouldBeMetBy(composition, seed)
        }
        check(proposed.any { (_, pages) -> pages.isNotEmpty() }) { "nothing was proposed, so this checks nothing" }
        check(held.isEmpty()) { "gave the paper tree away: $held" }
    }

    test("a writer with no nucleus is proposed nothing") {
        val known = everyWord.filter { it.path in setOf("gentle", "landmass") }
        check(propose(Tuning.CENTRED.seed, ProposalTier.THIRD, 0, known).isEmpty())
    }

    test("a proposal is quick enough to answer a dial") {
        val started = System.nanoTime()
        for (seed in seeds.take(TIMED)) propose(seed, ProposalTier.THIRD, TIMED_STEP)
        val each = (System.nanoTime() - started) / 1_000_000 / TIMED
        println("PROPOSED in ${each}ms each")
        check(each < MOST_MILLIS) { "a proposal took ${each}ms" }
    }
}) {
    private companion object {
        const val SIGNALS = 10
        const val SAMPLED_SIGNALS = 3
        val SAMPLED_STEPS = listOf(0, 3, 6)
        const val TIMED = 10
        const val TIMED_STEP = 6
        const val MOST_MILLIS = 150
    }
}
