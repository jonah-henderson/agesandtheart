package co.voik.agesandtheart.age.resolution

import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.AuroraAspect
import co.voik.agesandtheart.age.aspect.Claim
import co.voik.agesandtheart.age.aspect.Parameter
import co.voik.agesandtheart.age.aspect.Phenomena
import co.voik.agesandtheart.age.aspect.Phenomenon
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.aspect.RainbowAspect
import co.voik.agesandtheart.age.aspect.Sea
import co.voik.agesandtheart.age.aspect.Sky
import co.voik.agesandtheart.math.mix64

/**
 * The phenomenon a book speaking of its `phenomena` and naming none has brought about, or null where it brings none:
 * one drawn from those that answer most of what was said of them, so `swift phenomena` brings one with a pace and
 * `phenomena` alone any. A lean said beside tilts which.
 *
 * None is brought where the book named one or said how many, nor where one already there answers what was said. One the
 * Age could not show is never drawn: struck out, kept from broad words, under a roof, a deluge with no sea of water,
 * or a blizzard with no snow falling.
 */
internal fun Resolving.phenomenonBroughtTo(composition: AgeComposition): Phenomenon? {
    val speaking = speakingTo(Aspect.PHENOMENA)
    if (speaking.none(::isThePageItself)) return null
    val namesSome = speaking.any { it.polarity == Polarity.ONLY || (it.polarity == Polarity.ASSERTED && it.namesOne) }
    if (namesSome || amountSaidOfTheWhole(speaking, Phenomena.HAPPENS) != null) return null

    val options = composition.optionsFor(Aspect.PHENOMENA, 0)
    val asked = options.skewOn(Phenomena.HAPPENS)
    if (asked.startsFromNothing) return null
    val dials = dialsSaidOfTheWhole(speaking)
    val alreadyHappening = Phenomena.claimsIn(options).mapNotNull { Phenomenon.named(it.value) }
    val isAnswered = alreadyHappening.any { dials.isEmpty() || it.answers(dials) > 0 }
    if (isAnswered) return null

    val isRoofed = Sky.isRoofed(composition)
    val hasASeaToRaise = Sea.areWater(composition.seas)
    fun couldBeShown(phenomenon: Phenomenon): Boolean {
        val isStruck = phenomenon.key in asked.struck
        val isShutOut = isRoofed && phenomenon.needsOpenSky
        val hasNoSea = phenomenon == Phenomenon.DELUGE && !hasASeaToRaise
        val hasNoSnow = phenomenon == Phenomenon.BLIZZARD && !composition.letsSnowFall
        return !isStruck && !isShutOut && !hasNoSea && !hasNoSnow
    }
    val possible = world.availableToBroadWordsIn(Aspect.PHENOMENA).filterIsInstance<Phenomenon>().filter(::couldBeShown)
    val mostAnswered = possible.maxOfOrNull { it.answers(dials) } ?: return null
    if (dials.isNotEmpty() && mostAnswered == 0) return null
    val among = possible.filter { it.answers(dials) == mostAnswered }.map { phenomenon ->
        val tags = world.tagsOf(phenomenon)
        val leaned = speaking.sumOf { it.leanOn(phenomenon, tags) }
        Claim(phenomenon.key) to (ALIKE + leaned).coerceAtLeast(LEAST_LIKELY)
    }
    val seed = mix64(draw xor BROUGHT_SALT)
    return drawnFew(among, howMany = 1, seed).firstOrNull()?.let(Phenomenon::named)
}

/** [this] with [phenomenon] happening in it, in place of whatever was said of how much of it there is. */
internal fun AgeComposition.withHappening(phenomenon: Phenomenon): AgeComposition {
    val held = optionsFor(Aspect.PHENOMENA, 0).allSpelled(Phenomena.HAPPENS.name)
    val others = held.filterNot { Claim.read(it).value == phenomenon.key }
    return withOptions(Aspect.PHENOMENA, Phenomena.HAPPENS.name, others + Claim(phenomenon.key).spelled())
}

/**
 * [composition] with the colours said of its phenomena worn by an aurora or a rainbow among them, which hold their
 * colours on a part of their own: `red phenomena` hangs a red aurora, and `red and green phenomena` one of both, in the
 * order written. What was said of the curtain or the bow itself comes first, and one that a word brought about itself
 * keeps its own colours beside that word's: `frozen phenomena` are grey, and their aurora is as any other.
 */
internal fun Resolving.phenomenaColoured(composition: AgeComposition): AgeComposition {
    val ofThePhenomena = speakingTo(Aspect.PHENOMENA).filter { it.polarity == Polarity.ASSERTED && !it.fromTheWholeAge }
    val happening = composition.optionsFor(Aspect.PHENOMENA, 0)
    fun coloursSaidOf(phenomenon: Phenomenon): List<String> {
        fun isSaidOfIt(landing: Landing) = landing.members?.contains(phenomenon.key) != false
        val pagesBringingIt = ofThePhenomena.filter { it.choice?.key == phenomenon.key || phenomenon.key in it.admitted }.map { it.page }.toSet()
        return ofThePhenomena.filter { isSaidOfIt(it) && it.page !in pagesBringingIt }
            .sortedBy { it.page }
            .mapNotNull { it.settings[Phenomena.COLOUR.name] }
            .distinct()
    }
    return COLOURED_ON_THEIR_OWN_PART.entries.fold(composition) { held, (phenomenon, wornOn) ->
        val (part, colour) = wornOn
        val hasItsOwn = held.optionsFor(part).allOf(colour).isNotEmpty()
        if (hasItsOwn || Phenomena.claimFor(happening, phenomenon) == null) return@fold held
        val colours = coloursSaidOf(phenomenon)
        if (colours.isEmpty()) held else held.withOptions(part, colour.name, colours)
    }
}

/** The phenomena whose colours are held by a part of their own, and where. */
private val COLOURED_ON_THEIR_OWN_PART: Map<Phenomenon, Pair<Aspect, Parameter>> = mapOf(
    Phenomenon.AURORA to (Aspect.AURORA to AuroraAspect.AURORACOLOUR),
    Phenomenon.RAINBOW to (Aspect.RAINBOW to RainbowAspect.RAINBOWCOLOUR),
)

/** The dials said of every phenomenon by the part's own page, by name: `pace` for `swift phenomena`. */
internal fun dialsSaidOfTheWhole(speaking: List<Landing>): Set<String> = speaking
    .filter { it.members == null && !it.fromTheWholeAge && it.polarity == Polarity.ASSERTED }
    .flatMap { it.settings.keys }.toSet()

/** How many of [dials] this phenomenon has. */
internal fun Phenomenon.answers(dials: Set<String>): Int = parameters.count { it.name in dials }

/** Whether [landing] is the part's own page, standing for the whole of it. */
private fun isThePageItself(landing: Landing) =
    landing.effects.isEmpty() && landing.members == null && landing.polarity == Polarity.ASSERTED

private val Landing.namesOne: Boolean get() = choice != null || admitted.isNotEmpty()

/** How likely the one most leaned against is, so that something is always drawn. */
private const val LEAST_LIKELY = 0.05

// Arbitrary, only so that this draw and the ones beside it fall apart.
private const val BROUGHT_SALT = 0x4252_4F55_4748L
