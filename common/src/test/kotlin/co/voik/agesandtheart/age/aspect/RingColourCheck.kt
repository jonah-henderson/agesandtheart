package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus
import co.voik.ephemeris.sky.PlanetaryRings
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/** That rings nobody coloured are drawn from several natural colours, dust and ice the commonest, and a named one kept. */
@Tags(NEEDS_REGISTRIES)
class RingColourCheck : FunSpec({

    fun ringsOf(seed: Long, vararg pages: String): PlanetaryRings? =
        PlanetaryRingsAspect.ringsIn(ShippedCorpus.resolved(seed, *pages).composition, seed)

    test("unsaid rings come in several colours, dust or ice the commonest") {
        val colours = SEEDS.mapNotNull { seed -> ringsOf(seed, "planetary_rings", "age")?.colour }
        check(colours.size == SEEDS.count()) { "bare planetary rings were missing for some seeds" }
        val counted = colours.groupingBy { it }.eachCount()
        check(counted.size >= SEVERAL) { "unsaid rings came in only ${counted.size} colours" }
        val commonest = counted.maxBy { it.value }.key
        check(commonest == PlanetaryRings.ORDINARY_COLOUR || commonest.blue > commonest.red) {
            "the commonest unsaid rings were $commonest, neither dust nor ice"
        }
    }

    test("rings a book coloured keep that colour on every seed") {
        val colours = SEEDS.mapNotNull { seed -> ringsOf(seed, "red", "planetary_rings", "age")?.colour }.toSet()
        check(colours.size == 1) { "red rings came out in ${colours.size} colours" }
    }
})

private val SEEDS = 0L..<100L
private const val SEVERAL = 4
