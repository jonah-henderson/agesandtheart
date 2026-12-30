package co.voik.agesandtheart.age.word

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus.vocabulary
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.aspect.Sky
import co.voik.agesandtheart.age.phenomena.Happenings
import co.voik.agesandtheart.age.phenomena.Meteors
import co.voik.agesandtheart.age.reading.WorldMembership
import co.voik.agesandtheart.age.reading.Writing
import co.voik.agesandtheart.age.reward.EarlyGameRareMaterial
import co.voik.agesandtheart.age.reward.EarlyGameRareMaterials
import co.voik.agesandtheart.age.word.generation.GenerationGrammar
import co.voik.agesandtheart.age.words.ShippedWords
import co.voik.agesandtheart.book.FoundBookKind
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import kotlin.random.Random

/**
 * **What the found books say of the rare materials**: half of what each wants, and never both.
 *
 * So no basic book grows one, nor any advanced one but a book of all phenomena. The two halves of an answer, written
 * together, do: a half that was not one would teach the wrong gate. [BookCheck] holds the rest of what a found book must be.
 */
@Tags(NEEDS_REGISTRIES)
class LootBookCheck : FunSpec({

    val grammar by lazy {
        vocabulary.generation.grammar(FoundBookKind.BASIC.grammar) ?: error("the pack ships no basic book")
    }

    val writing by lazy {
        Writing(ShippedWords.with(), vocabulary, WorldMembership(vocabulary)) { false }
    }

    /** What an Age of [pages] at [seed] grows. */
    fun grownIn(pages: List<String>, seed: Long): Grown {
        val resolved = writing.resolve(pages, seed)
        val composition = resolved.composition
        // A coherent book inflicts nothing, which is what an empty spending says.
        val materials = EarlyGameRareMaterials.grownIn(composition, seed, Spending(emptyMap()))
        val meteors = Happenings.claimsIn(composition).any { it.value == METEORS } ||
            Meteors.shedByItsRings(composition, seed, Spending(emptyMap()))
        return Grown(materials, meteors, resolved.instability.flaws.map { it.toString() })
    }

    /** What the book from [one] and [other] grow as one Age, which is [one]'s land with what the other says of it. */
    fun grownFrom(one: String, other: String, seed: Long): Pair<List<String>, Grown> {
        fun pagesOf(rule: String) = grammar.copy(start = rule).expand(Random(seed))
        val pages = pagesOf(one) + pagesOf(other).dropWhile { it != NUCLEUS }.drop(1)
        return pages to grownIn(pages, seed)
    }

    for ((halves, material) in HALF_ANSWERS) {
        val (one, other) = halves
        test("$one and $other together grow ${material ?: "astrite"}") {
            val missed = (1L..SEEDS).mapNotNull { seed ->
                val (pages, grown) = grownFrom(one, other, seed)
                val grows = if (material == null) grown.meteors else material in grown.materials
                if (grows) null else "seed $seed: '${pages.joinToString(" ")}' ${grown.flaws}"
            }
            check(missed.isEmpty()) { "${missed.size} of $SEEDS did not grow it, the first:\n  ${missed.take(5).joinToString("\n  ")}" }
        }
    }

    test("no found book holds a sun at the horizon") {
        val held = vocabulary.generation.grammar(FoundBookKind.ADVANCED.grammar).let { listOfNotNull(grammar, it) }.flatMap { written ->
            (1L..SEEDS).map { seed -> written.expand(Random(seed)) to seed }
        }.filter { (pages, seed) -> Sky.hangsASunAtTheHorizon(writing.resolve(pages, seed).composition) }
        check(held.isEmpty()) { "found books that hold the sun: ${held.take(5)}" }
    }

    for (kind in listOf(FoundBookKind.BASIC, FoundBookKind.ADVANCED)) {
        test("no ${kind.key} book grows a rare material, but one of all phenomena") {
            val written = vocabulary.generation.grammar(kind.grammar) ?: error("the pack ships no ${kind.key} book")
            val grew = (1L..BOOKS_DRAWN).mapNotNull { seed ->
                val pages = written.expand(Random(seed))
                if (pages.windowed(2).any { it == EVERY_PHENOMENON }) return@mapNotNull null
                val grown = grownIn(pages, seed)
                if (grown.materials.isEmpty() && !grown.meteors) null
                else "seed $seed: '${pages.joinToString(" ")}' grew ${grown.materials} meteors=${grown.meteors}"
            }
            check(grew.isEmpty()) { "${grew.size} books grew a material, the first:\n  ${grew.take(5).joinToString("\n  ")}" }
        }
    }

    test("no advanced book holds a word that has its own place to be found") {
        val written = vocabulary.generation.grammar(FoundBookKind.ADVANCED.grammar) ?: error("the pack ships no advanced book")
        val held = (1L..BOOKS_DRAWN).flatMap { seed -> written.expand(Random(seed)) }.toSet() intersect FOUND_ELSEWHERE
        check(held.isEmpty()) { "the advanced books hold ${held.joinToString()}" }
    }
})

private data class Grown(val materials: Set<EarlyGameRareMaterial>, val meteors: Boolean, val flaws: List<String>)

/** The rules for each half of an answer, and the material the two make — null for astrite, whose gate is the meteors. */
private val HALF_ANSWERS = listOf(
    ("arc_crystal_storm" to "arc_crystal_curtain") to EarlyGameRareMaterial.ARC_CRYSTAL,
    ("phasmium_depth" to "phasmium_flood") to EarlyGameRareMaterial.GLOOMGRIT,
    ("rime_cold" to "rime_blizzard") to EarlyGameRareMaterial.RIME,
    ("temperstone_heat" to "temperstone_volcano") to EarlyGameRareMaterial.TEMPERSTONE,
    ("astrite_rings" to "astrite_weight") to null,
)

/** Taught by the survey reports, item frames or something still to be built, or all of arc crystal's answer in a word. */
private val FOUND_ELSEWHERE = setOf(
    "subterranean", "chambered", "meteors", "electromagnetic", "polar", "tidal", "plasma", "algae", "asteroid_impact", "star_fissure",
)

private val EVERY_PHENOMENON = listOf("all", "phenomena")
private const val NUCLEUS = "age"
private const val METEORS = "meteors"
private const val SEEDS = 40L
private const val BOOKS_DRAWN = 500L
