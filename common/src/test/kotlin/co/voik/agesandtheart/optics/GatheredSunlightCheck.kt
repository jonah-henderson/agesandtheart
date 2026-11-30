package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.optics.GatheredSunlight.Weather
import co.voik.ephemeris.Rgba
import co.voik.ephemeris.sky.Appearance
import co.voik.ephemeris.sky.CelestialBody
import co.voik.ephemeris.sky.SkyReading
import co.voik.ephemeris.sky.SkySpec
import io.kotest.core.spec.style.FunSpec

/**
 * What a collector gathers from the sky over it ([GatheredSunlight]): a full white light from vanilla's sun at noon and
 * none at midnight, less near the horizon and under weather, a full light more for each sun, more for a glaring or
 * larger sun and less for a dim one, a coloured sun's colour, and nothing from a black one.
 */
class GatheredSunlightCheck : FunSpec({

    val noon = 6_000L
    val midnight = 18_000L
    val sun = SkySpec.VANILLA.bodies.first()

    fun skyOf(vararg suns: CelestialBody) = SkySpec.VANILLA.copy(bodies = suns.toList())

    fun CelestialBody.tinted(tint: Rgba) = copy(appearance = (appearance as Appearance.Sprite).copy(tint = tint))

    fun CelestialBody.sizedBy(times: Float) =
        copy(appearance = (appearance as Appearance.Sprite).let { it.copy(angularSize = it.angularSize * times) })

    fun intensityOf(sky: SkySpec, dayTime: Long = noon, weather: Weather = Weather.CLEAR) =
        GatheredSunlight.under(sky, dayTime, weather)?.intensity ?: 0

    test("vanilla's sun gives a full white light at noon and none at midnight") {
        val atNoon = GatheredSunlight.under(SkySpec.VANILLA, noon)
        check(atNoon == Light.SUNLIGHT) { "vanilla's noon gave $atNoon" }
        check(GatheredSunlight.under(SkySpec.VANILLA, midnight) == null) { "vanilla's midnight gave light" }
    }

    test("a sun just risen gives less than at noon") {
        val justRisen = (0L until 24_000L).first { dayTime ->
            SkyReading.of(SkySpec.VANILLA, dayTime).suns.single().altitudeDegrees in 3.0f..8.0f
        }
        val early = intensityOf(SkySpec.VANILLA, dayTime = justRisen)
        check(early in 1 until Light.FULL) { "a sun just risen gave $early" }
    }

    test("rain halves what is gathered and thunder quarters it") {
        check(intensityOf(SkySpec.VANILLA, weather = Weather.RAIN) == Light.FULL / 2) { "rain did not halve it" }
        check(intensityOf(SkySpec.VANILLA, weather = Weather.THUNDER) == Light.FULL / 4) { "thunder did not quarter it" }
    }

    test("each sun up gives a full light") {
        check(intensityOf(skyOf(sun, sun, sun)) == Light.FULL * 3) { "three suns at noon did not give three lights" }
    }

    test("a glaring sun gives up to twice the light and a dim one less") {
        check(intensityOf(skyOf(sun.copy(glare = 1.0f))) == Light.FULL * 2) { "the most glaring sun did not give two lights" }
        check(intensityOf(skyOf(sun.copy(dimming = 0.5f))) == Light.FULL / 2) { "a half-dimmed sun did not give half a light" }
    }

    test("a sun four times the size gives twice the light, and one a quarter the size half") {
        check(intensityOf(skyOf(sun.sizedBy(4f))) == Light.FULL * 2) { "a colossal sun did not give two lights" }
        check(intensityOf(skyOf(sun.sizedBy(0.25f))) == Light.FULL / 2) { "a tiny sun did not give half a light" }
    }

    test("a coloured sun gives its colour, a pale one white, and a black one nothing") {
        val red = GatheredSunlight.under(skyOf(sun.tinted(Rgba(1.0f, 0.1f, 0.1f))), noon)?.colour
        check(red == RimeColour.RED) { "a red sun gave $red light" }
        val pale = GatheredSunlight.under(skyOf(sun.tinted(Rgba(1.0f, 0.95f, 0.75f))), noon)?.colour
        check(pale == RimeColour.WHITE) { "a pale yellow sun gave $pale light" }
        check(GatheredSunlight.under(skyOf(sun.tinted(Rgba(0.1f, 0.1f, 0.12f))), noon) == null) { "a black sun gave light" }
    }
})
