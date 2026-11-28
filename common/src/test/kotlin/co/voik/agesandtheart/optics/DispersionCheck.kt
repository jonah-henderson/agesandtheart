package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeColour
import net.minecraft.core.BlockPos
import io.kotest.core.spec.style.FunSpec
import kotlin.math.abs

/** How a dispersion lens spreads light (`optics/DispersionLens`): its apertures, and how far each reaches. */
class DispersionCheck : FunSpec({
    fun fed(percent: Int) = Light(percent, RimeColour.WHITE)
    fun reachOn(aperture: Int, percent: Int) = Dispersion.reach(aperture, Dispersion.dispersed(fed(percent)))
    val narrowest = 0
    val widest = Dispersion.APERTURES - 1

    test("there are four apertures, one for each layer of a carousel's glass, each half again as wide as the last") {
        check(Dispersion.APERTURES == CAROUSEL_LAYERS) { "${Dispersion.APERTURES} apertures" }
        for (aperture in 1..widest) {
            val widening = Dispersion.spreadAt(aperture) / Dispersion.spreadAt(aperture - 1)
            check(abs(widening - EACH_LAYER) < CLOSE_ENOUGH) { "aperture $aperture widens by $widening" }
        }
    }

    test("full light in reaches 24 blocks at the narrowest, 8 at the widest, and twice as far on twice the light") {
        check(abs(reachOn(narrowest, Light.FULL) - NARROWEST_REACH) < CLOSE_ENOUGH) { "${reachOn(narrowest, Light.FULL)}" }
        check(abs(reachOn(widest, Light.FULL) - WIDEST_REACH) < CLOSE_ENOUGH) { "${reachOn(widest, Light.FULL)}" }
        for (aperture in narrowest..widest) {
            check(abs(reachOn(aperture, 2 * Light.FULL) - 2 * reachOn(aperture, Light.FULL)) < CLOSE_ENOUGH) { "aperture $aperture" }
        }
        check(reachOn(narrowest, 5 * Light.FULL) == reachOn(narrowest, 3 * Light.FULL)) { "light past three times full reached further" }
    }

    test("the aperture turns round, wider and narrower") {
        check(Dispersion.nextAperture(widest, wider = true) == narrowest)
        check(Dispersion.nextAperture(narrowest, wider = false) == widest)
    }

    test("light mixes where lenses meet, toward white, and lights nothing coloured where none") {
        check(Light.mixed(listOf(RimeColour.RED, RimeColour.BLUE)) == RimeColour.MAGENTA)
        check(Light.mixed(listOf(RimeColour.RED, RimeColour.GREEN)) == RimeColour.YELLOW)
        check(Light.mixed(listOf(RimeColour.RED, RimeColour.GREEN, RimeColour.BLUE)) == RimeColour.WHITE)
        check(Light.mixed(emptyList()) == RimeColour.WHITE)
    }

    test("a spread armed laser hurts half, and never more than a heart") {
        check(Dispersion.hurtFor(Arc(burns = false, hurts = 2f, armedBy = BlockPos.ZERO)) == 1f)
        check(Dispersion.hurtFor(Arc(burns = true, hurts = 8f, armedBy = BlockPos.ZERO)) == 2f)
    }

    test("more charged crystal burns faster, up to eight times the least charged pile, and a spread one with it") {
        check(ArmedBeams.burningPowerFor(LEAST_CHARGED_WORTH) == 1f)
        check(ArmedBeams.burningPowerFor(LEAST_CHARGED_WORTH * 2) == 2f)
        check(ArmedBeams.burningPowerFor(MOST_BURNING_WORTH) == MOST_POWER)
        check(ArmedBeams.burningPowerFor(MOST_BURNING_WORTH * 2) == MOST_POWER) { "worth past the most burnt faster still" }
        val least = Light(Light.FULL, RimeColour.WHITE, Arc(burns = true, hurts = 4f, armedBy = BlockPos.ZERO, power = 1f))
        val most = least.copy(arc = least.arc?.copy(power = MOST_POWER))
        check(Dispersion.burnRate(most, SURFACES) == MOST_POWER * Dispersion.burnRate(least, SURFACES)) { "a lens's burning did not grow with its crystal" }
    }
})

private const val CAROUSEL_LAYERS = 4
private const val EACH_LAYER = 1.5
private const val NARROWEST_REACH = 24.0
private const val WIDEST_REACH = 8.0
private const val CLOSE_ENOUGH = 1e-9
private const val LEAST_CHARGED_WORTH = 8
private const val MOST_BURNING_WORTH = 64
private const val MOST_POWER = 8f
private const val SURFACES = 60
