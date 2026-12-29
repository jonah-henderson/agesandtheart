package co.voik.agesandtheart.age.word

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus
import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Atmosphere
import co.voik.agesandtheart.age.aspect.Parameter
import co.voik.agesandtheart.age.aspect.Sea
import co.voik.agesandtheart.age.aspect.Sky
import co.voik.agesandtheart.age.aspect.SkyBodies
import co.voik.agesandtheart.age.phenomena.Deluge
import co.voik.ephemeris.sky.Ellipse
import co.voik.ephemeris.sky.Held
import co.voik.ephemeris.sky.Orbit
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * A point of the compass before `rising` or `setting` says which horizon a sun or a moon comes up over or goes down
 * under, and nothing else; either alone holds a sun at that end of its path, and `rising` before the sea it climbs.
 */
@Tags(NEEDS_REGISTRIES)
class OrbitWordsCheck : FunSpec({

    fun composed(vararg pages: String): AgeComposition = ShippedCorpus.resolved(SEED, "age", *pages).composition

    fun AgeComposition.body(aspect: Aspect, parameter: Parameter): String =
        optionsFor(aspect, 0).of(parameter)

    test("a point before rising or setting aims the body after them, and only that body") {
        val sun = composed("north", "rising", "sun")
        check(sun.body(Aspect.SUN, SkyBodies.RISING) == "north") { "'north rising sun' rose ${sun.body(Aspect.SUN, SkyBodies.RISING)}" }
        check(sun.body(Aspect.MOON, SkyBodies.RISING) != "north") { "'north rising sun' moved the moon" }
        val moon = composed("north", "rising", "east", "setting", "moon")
        check(moon.body(Aspect.MOON, SkyBodies.RISING) == "north") { "'north rising east setting moon' rose ${moon.body(Aspect.MOON, SkyBodies.RISING)}" }
        check(moon.body(Aspect.MOON, SkyBodies.SETTING) == "east") { "'north rising east setting moon' set ${moon.body(Aspect.MOON, SkyBodies.SETTING)}" }
    }

    test("a point before rising says nothing of the land or the wind") {
        val composition = composed("north", "rising", "sun")
        check(composition.optionsFor(Aspect.AIR).of(Atmosphere.FROM) != "north") { "'north rising sun' turned the wind" }
    }

    test("a body set under one horizon rises over the opposite one") {
        val sun = Sky.specFor(composed("west", "setting", "sun"), SEED).bodies.first { it.phase == null }
        val node = (sun.path as? Orbit)?.ascendingNodeDegrees
        check(node == Orbit.risingAt(EAST).ascendingNodeDegrees) { "'west setting sun' rose at node $node" }
    }

    test("a body rising and setting apart comes up over the one and goes down under the other") {
        val sun = Sky.specFor(composed("north", "rising", "east", "setting", "sun"), SEED).bodies.first { it.phase == null }
        val path = sun.path
        check(path is Ellipse && path.risingDegrees == NORTH && path.settingDegrees == EAST) { "'north rising east setting sun' took $path" }
        val opposite = Sky.specFor(composed("north", "rising", "south", "setting", "sun"), SEED).bodies.first { it.phase == null }.path
        check(opposite is Orbit) { "'north rising south setting sun' left the ordinary path for $opposite" }
    }

    test("an eclipsing moon follows a sun rising and setting apart") {
        val sky = Sky.specFor(composed("north", "rising", "east", "setting", "sun", "eclipsing", "moon"), SEED)
        val moon = sky.bodies.first { it.phase != null }.path
        check(moon is Ellipse && moon.risingDegrees == NORTH && moon.settingDegrees == EAST) { "the eclipsing moon took $moon" }
    }

    test("rising or setting alone holds a sun or a moon low where it rises or sets, and a point before it does not") {
        fun bodyOf(composition: AgeComposition, isAMoon: Boolean) =
            Sky.specFor(composition, SEED).bodies.first { (it.phase != null) == isAMoon }.path
        fun sunOf(composition: AgeComposition) = bodyOf(composition, isAMoon = false)
        fun moonOf(composition: AgeComposition) = bodyOf(composition, isAMoon = true)
        for ((word, bearings) in mapOf("rising" to 0.0f..180.0f, "setting" to 180.0f..360.0f)) {
            val ofTheAge = ShippedCorpus.resolved(SEED, word, "age").composition
            for (path in listOf(sunOf(composed(word, "sun")), sunOf(ofTheAge), moonOf(composed(word, "moon")))) {
                check(path is Held) { "'$word' left a body moving on $path" }
                check(path.altitudeAt(0) in JUST_UP) { "'$word' held a body ${path.altitudeAt(0)} up" }
                check(path.bearingAt(0) in bearings) { "'$word' held a body at bearing ${path.bearingAt(0)}" }
            }
            check(moonOf(ofTheAge) !is Held) { "'$word age' stopped the moon" }
            check(sunOf(composed("north", word, "sun")) !is Held) { "'north $word sun' stopped the sun" }
            check(sunOf(composed(word, "moon")) !is Held) { "'$word moon' stopped the sun" }
        }
    }

    test("rising before a sun does not raise the sea") {
        val composition = composed("rising", "sun")
        check(composition.body(Aspect.SUN, SkyBodies.RISING) == "default") { "'rising sun' aimed the sun" }
        check(!composition.anyMemberSays(Aspect.SEA, Sea.CLIMBING)) { "'rising sun' raised the sea" }
    }

    test("a rising sea climbs without rain") {
        val composition = composed("rising", "sea")
        check(composition.anyMemberSays(Aspect.SEA, Sea.CLIMBING)) { "'rising sea' did not climb" }
        val rising = Deluge.risingIn(composition, SEED, Spending.NOTHING)
        check(rising != null) { "'rising sea' gave the sea no rise" }
        check(!rising.onlyInTheRain) { "a rising sea waited for rain" }
        check(rising.rainShare == 0.0) { "a rising sea asked for rain: ${rising.rainShare}" }
    }
})

private const val SEED = 20261111L
private const val EAST = 90.0f
private const val NORTH = 0.0f
private val JUST_UP = 2.0f..2.5f
