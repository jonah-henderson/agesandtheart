package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.math.mix64
import co.voik.ephemeris.sky.PlanetaryRings
import net.minecraft.util.RandomSource
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * A direction in the sky: a bearing as [MeteorFlight.comingFrom] measures it, nought to a whole turn, and an altitude,
 * both in radians.
 */
data class SkyDirection(val bearing: Float, val altitude: Float) {
    fun unit(): Vec3 {
        val across = cos(altitude).toDouble()
        return Vec3(cos(bearing) * across, sin(altitude).toDouble(), sin(bearing) * across)
    }

    companion object {
        private const val FULL_TURN = 2.0 * PI

        fun of(direction: Vec3): SkyDirection {
            val unit = direction.normalize()
            val bearing = atan2(unit.z, unit.x).mod(FULL_TURN)
            return SkyDirection(bearing.toFloat(), asin(unit.y.coerceIn(-1.0, 1.0)).toFloat())
        }
    }
}

/** A light's way off its Age's rings: where it first shows ([from]) and where it leaves them ([leaves]). */
data class RingPath(val from: SkyDirection, val leaves: SkyDirection)

/** Where a meteor its Age's rings shed comes off them ([path]), and the line it then comes in on: [bearing] and [slant]. */
data class RingBreakAway(val path: RingPath, val bearing: Float, val slant: Float)

/**
 * Meteors that come of an Age's rings rather than being written: each breaks away from a point on the rings' arch and
 * spirals in, drifting the way the rings orbit and sinking off them onto the line it falls along over its whole approach.
 * Now and then one comes round from the far side of the planet, rising over the horizon along the arch's foot.
 *
 * The server picks where on the rings a body leaves them ([breakAwayFrom]); the light's path off the rings is the
 * client's alone ([offTheRings]), and reaches the body's own line as the body is thrown.
 */
object RingShedding {

    /** How far below the rings a body's line runs, so it is seen to leave them. */
    private val PEEL: Float = Math.toRadians(5.0).toFloat()

    /** How far back along the rings a light first shows, as seen. */
    private val SLIDES_ACROSS_THE_SKY = Math.toRadians(12.0)

    /** And one coming round from the far side, which first shows under the horizon. */
    private val SLIDES_FROM_THE_FAR_SIDE = Math.toRadians(25.0)

    /** How often a light comes round from the far side, where the rings allow it. */
    private const val FROM_THE_FAR_SIDE = 0.15f

    /**
     * How fast a light drifts at first, against the pace its whole path would be covered at evenly: the rest of its
     * speed it gathers as it comes in, fastest at the last.
     */
    private const val DRIFTS_AT_FIRST = 0.25

    /** The steps a light's first point is looked for back along the rings in, in radians round the planet, and the most. */
    private const val SLIDE_STEP = 0.005f
    private const val SLIDES_AT_MOST = 1.0f

    private val SHALLOWEST = Math.toRadians(10.0).toFloat()
    private val STEEPEST = Math.toRadians(45.0).toFloat()

    /** How high on the arch a light may leave the rings: from near its feet to well up the sky. */
    private val LOWEST_LEAVING = Math.toRadians(8.0).toFloat()
    private val HIGHEST_LEAVING = Math.toRadians(70.0).toFloat()

    /** How low on the arch one from the far side leaves it, having just come over the horizon. */
    private val HIGHEST_FROM_THE_FAR_SIDE = Math.toRadians(10.0).toFloat()

    /** How far above the horizon a light must first show, and how far under it one from the far side. */
    private val CLEAR_OF_THE_HORIZON = Math.toRadians(2.0).toFloat()
    private val UNDER_THE_HORIZON = Math.toRadians(-3.0).toFloat()

    private const val CANDIDATES = 192
    private const val FULL_TURN = (2.0 * PI).toFloat()
    private const val ORBIT_SALT = 0x0_52_49_4E_47L
    private const val PROGRADE = 1.0f
    private const val RETROGRADE = -1.0f

    /** Which way [rings] orbit along their arch, one way or the other, the same for every body they shed. */
    fun orbitOf(rings: PlanetaryRings): Float = if (mix64(rings.seed xor ORBIT_SALT) and 1L == 0L) PROGRADE else RETROGRADE

    /**
     * Where on [rings]' arch a body leaves them, drawn from [random]: anywhere from near the arch's feet to well up the
     * sky, or now and then low on its foot having come round from under the horizon. Its line runs [PEEL] under where
     * it leaves, held to ten to forty-five degrees; rings too low for either are left from their highest point.
     */
    fun breakAwayFrom(rings: PlanetaryRings, random: RandomSource): RingBreakAway {
        val radius = (rings.innerRadius + rings.outerRadius) / 2.0f
        val orbit = orbitOf(rings)
        fun skyAt(along: Float): SkyDirection {
            val point = rings.pointAt(along, radius)
            return SkyDirection.of(Vec3(point.x.toDouble(), point.y.toDouble(), point.z.toDouble()))
        }
        fun startOf(along: Float, slide: Double): SkyDirection {
            val leaves = skyAt(along).unit()
            fun isStillClose(back: Float) = leaves.dot(skyAt(along - orbit * back).unit()) > cos(slide)
            val back = generateSequence(SLIDE_STEP) { it + SLIDE_STEP }.first { it >= SLIDES_AT_MOST || !isStillClose(it) }
            return skyAt(along - orbit * back)
        }
        fun leavesInSight(along: Float): Boolean =
            skyAt(along).altitude in LOWEST_LEAVING..HIGHEST_LEAVING &&
                startOf(along, SLIDES_ACROSS_THE_SKY).altitude > CLEAR_OF_THE_HORIZON
        fun comesOverTheHorizon(along: Float): Boolean =
            skyAt(along).altitude in CLEAR_OF_THE_HORIZON..HIGHEST_FROM_THE_FAR_SIDE &&
                startOf(along, SLIDES_FROM_THE_FAR_SIDE).altitude < UNDER_THE_HORIZON

        val alongs = (0..<CANDIDATES).map { FULL_TURN * it / CANDIDATES }
        val fromTheFarSide = if (random.nextFloat() < FROM_THE_FAR_SIDE) alongs.filter(::comesOverTheHorizon) else emptyList()
        val inSight = alongs.filter(::leavesInSight)
        val (along, slide) = when {
            fromTheFarSide.isNotEmpty() -> fromTheFarSide[random.nextInt(fromTheFarSide.size)] to SLIDES_FROM_THE_FAR_SIDE
            inSight.isNotEmpty() -> inSight[random.nextInt(inSight.size)] to SLIDES_ACROSS_THE_SKY
            else -> alongs.maxBy { skyAt(it).altitude } to SLIDES_ACROSS_THE_SKY
        }
        val leaves = skyAt(along)
        return RingBreakAway(
            path = RingPath(from = startOf(along, slide), leaves = leaves),
            bearing = leaves.bearing,
            slant = (leaves.altitude - PEEL).coerceIn(SHALLOWEST, STEEPEST),
        )
    }

    /**
     * Which way a light lies, [nearness] of the way from first sighting to its fall: from [from] on the rings, along
     * them toward [via], where it leaves them, and curving off onto [to], its own line. It drifts steadily at first
     * and gathers speed to the end, as something falling in does.
     */
    fun offTheRings(from: Vec3, via: Vec3, to: Vec3, nearness: Float): Vec3 {
        val time = nearness.coerceIn(0.0f, 1.0f).toDouble()
        val eased = DRIFTS_AT_FIRST * time + (1.0 - DRIFTS_AT_FIRST) * time * time * time
        val stillToGo = 1.0 - eased
        return from.scale(stillToGo * stillToGo)
            .add(via.scale(2.0 * stillToGo * eased))
            .add(to.scale(eased * eased))
            .normalize()
    }
}
