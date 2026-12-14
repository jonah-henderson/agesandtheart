package co.voik.agesandtheart.age.word

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.age.aspect.Claim
import co.voik.agesandtheart.age.aspect.Colour
import co.voik.agesandtheart.age.aspect.Features
import co.voik.agesandtheart.age.aspect.Options
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * A colour said of the algae is the colour it glows, and algae nobody coloured keeps its own. Read from the features'
 * options, since offline `algae` is no word: it waits for a server.
 */
@Tags(NEEDS_REGISTRIES)
class AlgaeColourCheck : FunSpec({

    fun colourSaid(colour: String, of: List<String> = emptyList()) =
        Options(mapOf(Features.COLOUR.name to listOf(Claim(colour, members = of).spelled())))

    test("a colour said of the algae colours it") {
        for (colour in listOf("blue", "red", "green")) {
            val said = Features.algaeColourIn(colourSaid(colour, of = listOf(Features.ALGAE)))
            check(said == Colour.named(colour)) { "'$colour algae' glowed $said" }
        }
    }

    test("a colour said of every feature colours the algae too") {
        val said = Features.algaeColourIn(colourSaid("blue"))
        check(said == Colour.named("blue")) { "'blue features' left the algae $said" }
    }

    test("algae nobody coloured keeps its own") {
        check(Features.algaeColourIn(Options()) == null) { "plain algae was coloured" }
        val ofAnother = Features.algaeColourIn(colourSaid("red", of = listOf("minecraft:trees_birch")))
        check(ofAnother == null) { "red said of the birches coloured the algae $ofAnother" }
    }
})
