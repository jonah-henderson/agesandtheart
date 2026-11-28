package co.voik.agesandtheart.age.phenomena

import co.voik.ephemeris.sky.PlanetaryRings
import io.kotest.core.spec.style.FunSpec
import net.minecraft.util.RandomSource
import net.minecraft.world.phys.Vec3
import kotlin.math.acos

/** That a meteor its rings shed breaks away from a point on them and comes in on a line a body may take. */
class RingSheddingCheck : FunSpec({
    fun degreesBetween(first: Vec3, second: Vec3): Double =
        Math.toDegrees(acos(first.normalize().dot(second.normalize()).coerceIn(-1.0, 1.0)))

    val shallowest = Math.toRadians(10.0).toFloat() - TOLERANCE
    val steepest = Math.toRadians(45.0).toFloat() + TOLERANCE

    test("a body's line comes in at ten to forty-five degrees, whatever the rings, and starts a few degrees off along them") {
        for (rings in RINGS) {
            val random = RandomSource.create(rings.seed)
            repeat(DRAWS) {
                val breakAway = RingShedding.breakAwayFrom(rings, random)
                check(breakAway.slant in shallowest..steepest) { "$rings gave a line at ${Math.toDegrees(breakAway.slant.toDouble())} degrees" }
                val slid = degreesBetween(breakAway.path.from.unit(), breakAway.path.leaves.unit())
                check(slid in 1.0..SLIDES_AT_MOST) { "$rings starts its light $slid degrees from where it leaves them" }
            }
        }
    }

    test("ordinary rings are left from a broad swathe of their arch, and now and then from over the horizon") {
        val random = RandomSource.create(1L)
        val breakAways = List(MANY_DRAWS) { RingShedding.breakAwayFrom(PlanetaryRings(), random) }
        val leavingAltitudes = breakAways.map { Math.toDegrees(it.path.leaves.altitude.toDouble()) }
        check(leavingAltitudes.max() - leavingAltitudes.min() > 40.0) { "left only between ${leavingAltitudes.min()} and ${leavingAltitudes.max()} degrees" }
        val fromTheFarSide = breakAways.filter { it.path.from.altitude < 0.0f }
        check(fromTheFarSide.size in 1..<MANY_DRAWS / 3) { "${fromTheFarSide.size} of $MANY_DRAWS came from under the horizon" }
        check(fromTheFarSide.all { it.slant <= shallowest + 2 * TOLERANCE }) { "one from the far side came in steeper than the shallowest" }
    }

    test("both orbits occur, and rings keep theirs") {
        val orbits = (0L..<32L).map { RingShedding.orbitOf(PlanetaryRings(seed = it)) }
        check(orbits.toSet().size == 2) { "only $orbits" }
        check(RingShedding.orbitOf(PlanetaryRings(seed = 7L)) == RingShedding.orbitOf(PlanetaryRings(seed = 7L))) { "an orbit changed" }
    }

    test("a light breaking away starts on the rings, sets off along them, and comes onto its own line at the end") {
        val from = SkyDirection(1.0f, 0.5f).unit()
        val via = SkyDirection(1.1f, 0.5f).unit()
        val to = SkyDirection(1.1f, 0.41f).unit()
        check(degreesBetween(RingShedding.offTheRings(from, via, to, 0.0f), from) < 0.01) { "did not start where it broke away" }
        check(degreesBetween(RingShedding.offTheRings(from, via, to, 1.0f), to) < 0.01) { "did not end on its own line" }
        val early = RingShedding.offTheRings(from, via, to, 0.1f)
        check(degreesBetween(early, via) < degreesBetween(from, via)) { "did not set off along the rings" }
        val lastStep = degreesBetween(RingShedding.offTheRings(from, via, to, 0.99f), to)
        check(lastStep < 0.5) { "jumped $lastStep degrees onto its line" }
    }

    test("a light drifts steadily at first and gathers speed to the end") {
        val from = SkyDirection(1.0f, 0.5f).unit()
        val via = SkyDirection(1.2f, 0.5f).unit()
        val to = SkyDirection(1.2f, 0.41f).unit()
        fun movedOver(start: Float, end: Float) =
            degreesBetween(RingShedding.offTheRings(from, via, to, start), RingShedding.offTheRings(from, via, to, end))
        val first = movedOver(0.0f, 0.1f)
        val second = movedOver(0.1f, 0.2f)
        val last = movedOver(0.9f, 1.0f)
        check(second in first * 0.8..first * 1.5) { "drifted $first then $second degrees in the first two tenths" }
        check(last > first * 3) { "moved $last degrees in the last tenth against $first in the first" }
    }
}) {
    private companion object {
        const val DRAWS = 40
        const val TOLERANCE = 1e-4f
        const val SLIDES_AT_MOST = 30.0
        const val MANY_DRAWS = 200

        val RINGS = listOf(
            PlanetaryRings(),
            PlanetaryRings(latitudeDegrees = 3.0f, bearingDegrees = 90.0f, seed = 2L),
            PlanetaryRings(latitudeDegrees = 35.0f, bearingDegrees = 233.0f, seed = 3L),
            PlanetaryRings(latitudeDegrees = 60.0f, innerRadius = 1.1f, outerRadius = 1.6f, seed = 4L),
            PlanetaryRings(latitudeDegrees = 80.0f, seed = 5L),
        )
    }
}
