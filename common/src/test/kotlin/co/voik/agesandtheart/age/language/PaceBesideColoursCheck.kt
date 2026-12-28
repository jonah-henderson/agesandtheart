package co.voik.agesandtheart.age.language

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus
import co.voik.agesandtheart.ShippedCorpus.resolved
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Options
import co.voik.agesandtheart.age.reading.Fate
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * A pace said of a body is how it moves, and only the words that turn colours take a pace for their turning (Jonah):
 * `swift prismatic sun` turns its colours faster and leaves the sun's pace alone, `prismatic swift sun` is a fast sun
 * turning at the usual pace, and `swift sun` is a fast sun. `rainbow` before a thing takes one as `prismatic` does.
 */
@Tags(NEEDS_REGISTRIES)
class PaceBesideColoursCheck : FunSpec({

    fun sunOf(book: String): Options = resolved(SEED, *book.split(" ").toTypedArray()).composition.optionsFor(Aspect.SUN, 0)

    fun pacesItself(sun: Options) = sun.allSpelled(PACE).isNotEmpty()

    fun pacesItsColours(sun: Options) = sun.allSpelled(COLOUR_PACE).isNotEmpty()

    test("swift before prismatic paces the colours alone") {
        val sun = sunOf("swift prismatic sun")
        check(pacesItsColours(sun) && !pacesItself(sun)) { "swift prismatic sun: ${sun.chosen}" }
    }

    test("swift after prismatic paces the sun alone") {
        val sun = sunOf("prismatic swift sun")
        check(pacesItself(sun) && !pacesItsColours(sun)) { "prismatic swift sun: ${sun.chosen}" }
    }

    test("swift with no colours turning paces the sun alone") {
        val sun = sunOf("swift sun")
        check(pacesItself(sun) && !pacesItsColours(sun)) { "swift sun: ${sun.chosen}" }
    }

    test("rainbow takes a pace for the colours of everything prismatic does, and one said after it is the thing's own") {
        val different = PARTS_WITH_COLOURS.flatMap { (word, part) ->
            fun pacesOf(book: String) = resolved(SEED, *book.split(" ").toTypedArray()).composition.optionsFor(part, 0)
                .let { it.allSpelled(PACE) to it.allSpelled(COLOUR_PACE) }
            listOf("swift %s $word age", "slow %s $word age", "%s swift $word age").filter { book ->
                pacesOf(book.format("rainbow")) != pacesOf(book.format("prismatic"))
            }
        }
        check(different.isEmpty()) { "rainbow and prismatic pace these differently: $different" }
        val sky = resolved(SEED, "swift", "rainbow", "sky", "age").composition.optionsFor(Aspect.SKY, 0)
        check(pacesItsColours(sky) && !pacesItself(sky)) { "swift rainbow sky: ${sky.chosen}" }
    }

    test("a rainbow that is the thing itself has no pace to take") {
        val swift = ShippedCorpus.vocabulary.written(listOf("swift", "rainbow", "age"), SEED).reading.pages.first()
        check(swift.fate == Fate.Dangles) { "swift rainbow: swift ${swift.fate}" }
    }
}) {
    private companion object {
        const val SEED = 3L
        const val PACE = "pace"
        const val COLOUR_PACE = "colour_cycle_pace"
        /** Not the phenomena, where `rainbow` names one of them and the pace is its alone. */
        val PARTS_WITH_COLOURS = listOf(
            "sky" to Aspect.SKY, "air" to Aspect.AIR, "clouds" to Aspect.CLOUD, "sun" to Aspect.SUN, "moon" to Aspect.MOON,
            "stars" to Aspect.STARS, "aurora" to Aspect.AURORA, "sea" to Aspect.WATERS, "grass" to Aspect.GRASS,
            "leaves" to Aspect.LEAVES, "planetary_rings" to Aspect.PLANETARY_RINGS,
        )
    }
}
