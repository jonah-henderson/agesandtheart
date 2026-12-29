package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.track.Track
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Matrix3d
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh

/**
 * How a car rides its track: where it is [heldAt], midway between where it is held at front and back; and [turned] from
 * standing level and facing north. Its own space has its right to +x, up to +y and its front to -z, about where it is held,
 * and its [floor] is there.
 */
data class CarPose(val heldAt: Vec3, val facing: Vec3, val turned: Quaterniond, val floor: Vec3) {

    /** The way it faces, in degrees as an entity's are, whatever it leans. */
    val yaw: Float get() = (atan2(-facing.x, facing.z) * DEGREES).toFloat()
    val pitch: Float get() = (-asin(facing.y.coerceIn(-1.0, 1.0)) * DEGREES).toFloat()

    /** Where [within] its own space is in the world. */
    fun place(within: Vec3): Vec3 {
        val offset = turned.transform(Vector3d(within.x, within.y, within.z))
        return heldAt.add(offset.x, offset.y, offset.z)
    }

    /** Where [within], measured from the middle of its floor, is in the world. */
    fun placeFromFloor(within: Vec3 = Vec3.ZERO): Vec3 = place(floor.add(within))

    /** How far round the way it faces is from the way [other] does, in radians. */
    fun turnTo(other: CarPose): Double = acos(facing.dot(other.facing).coerceIn(-1.0, 1.0))

    /** Whether it is turned only in quarter turns, so that a box in its own space is a box in the world. */
    val isSquare: Boolean
        get() = AXES.all { axis ->
            val turnedAxis = turned.transform(Vector3d(axis))
            val nearZero = listOf(turnedAxis.x, turnedAxis.y, turnedAxis.z).count { abs(it) < SQUARE_WITHIN }
            nearZero == 2
        }

    /** Where [within], a box in its own space measured from the middle of its floor, is in the world, while it [isSquare]. */
    fun placeBoxFromFloor(within: AABB): AABB =
        AABB(placeFromFloor(Vec3(within.minX, within.minY, within.minZ)), placeFromFloor(Vec3(within.maxX, within.maxY, within.maxZ)))

    /** Where [world] is in its own space, measured from the middle of its floor: [placeFromFloor] undone. */
    fun fromFloorOf(world: Vec3): Vec3 = turnedBack(world.subtract(heldAt)).subtract(floor)

    /** The way [within], a direction in its own space, points in the world. */
    fun turned(within: Vec3): Vec3 {
        val world = turned.transform(Vector3d(within.x, within.y, within.z))
        return Vec3(world.x, world.y, world.z)
    }

    /** The way [world], a direction in the world, points in its own space. */
    fun turnedBack(world: Vec3): Vec3 {
        val within = Quaterniond(turned).conjugate().transform(Vector3d(world.x, world.y, world.z))
        return Vec3(within.x, within.y, within.z)
    }

    companion object {
        private const val DEGREES = 180.0 / PI
        /** How far off a quarter turn it may be turned and still be square, as a car squared at a dock may be. */
        private const val SQUARE_WITHIN = 1.0e-3
        private val AXES = listOf(Vector3d(1.0, 0.0, 0.0), Vector3d(0.0, 1.0, 0.0), Vector3d(0.0, 0.0, 1.0))

        /** The most it swings out on a bend, in radians, and the sideways pull that takes it most of the way, in blocks a tick a tick. */
        private const val SWINGS_AT_MOST = 0.42
        private const val SWINGS_BY = 0.06

        /** The pull it feels only half of, in blocks a tick a tick: a slighter one hardly stirs it, a harder one is felt nearly whole. */
        private const val SWING_HALF_FELT = 0.006

        /** How long it takes to swing out and back, in ticks, and to settle; and how far back a pull is still felt. */
        private const val SWING_PERIOD = 44.0
        private const val SWING_SETTLES_IN = 12.0
        private const val SWING_FELT_FOR = 48
        private const val SWING_STEP = 2

        /** How much of the pull over each step back is felt now, as a hanging weight answers one, adding up to all of it. */
        private val SWING_WEIGHTS: List<Double> = (0..<SWING_FELT_FOR step SWING_STEP)
            .map { it + SWING_STEP / 2.0 }
            .map { exp(-it / SWING_SETTLES_IN) * sin(2 * PI * it / SWING_PERIOD) }
            .let { felt -> felt.map { it / felt.sum() } }

        /**
         * Partway from [from] to [to], [fraction] of the way, eased at both ends: its floor moved straight across and turned
         * evenly between the two, as a car crossing a transfer is.
         */
        fun between(from: CarPose, to: CarPose, fraction: Double): CarPose {
            val eased = fraction * fraction * (3 - 2 * fraction)
            val turned = Quaterniond(from.turned).slerp(to.turned, eased)
            val floor = from.floor.lerp(to.floor, eased)
            val floorAt = from.placeFromFloor().lerp(to.placeFromFloor(), eased)
            val floorOffset = turned.transform(Vector3d(floor.x, floor.y, floor.z))
            val heldAt = floorAt.subtract(floorOffset.x, floorOffset.y, floorOffset.z)
            val front = turned.transform(Vector3d(0.0, 0.0, -1.0))
            return CarPose(heldAt, Vec3(front.x, front.y, front.z), turned, floor)
        }

        /** How far round a pivoting car is, a [fraction] of the way through the time it takes, setting off and stopping gently. */
        fun easedPivot(fraction: Double): Double = fraction * fraction * (3 - 2 * fraction)

        /** A car turning about where it is held, a [fraction] of the way from [from] to [to], as one on a single bogey pivots about it. */
        fun pivotedBetween(from: CarPose, to: CarPose, fraction: Double): CarPose {
            val eased = easedPivot(fraction)
            val turned = Quaterniond(from.turned).slerp(to.turned, eased)
            val front = turned.transform(Vector3d(0.0, 0.0, -1.0))
            return CarPose(from.heldAt.lerp(to.heldAt, eased), Vec3(front.x, front.y, front.z), turned, from.floor.lerp(to.floor, eased))
        }

        /** [pose] stood upright about where it is held, facing [yaw], in degrees as an entity's are. */
        fun upright(pose: CarPose, yaw: Double): CarPose = turnedAs(pose, uprightFacing(yaw))

        /** How a car upright and facing [yaw], in degrees as an entity's are, is turned. */
        fun uprightFacing(yaw: Double): Quaterniond {
            val radians = yaw / DEGREES
            val facing = Vec3(-sin(radians), 0.0, cos(radians))
            return turnedTo(facing, facing.cross(Vec3(0.0, 1.0, 0.0)), 0.0)
        }

        /** [pose] turned as [turned] says about where it is held. */
        fun turnedAs(pose: CarPose, turned: Quaterniond): CarPose {
            val front = turned.transform(Vector3d(0.0, 0.0, -1.0))
            return CarPose(pose.heldAt, Vec3(front.x, front.y, front.z), Quaterniond(turned), pose.floor)
        }

        /**
         * How the car in [state] on [track], held as [holding] says, rides at [time]; one [isHeldRigid] does not swing. Being held
         * at two places, before and behind its middle, is what eases it round bends. One held beside its track stands upright
         * along it, facing the way [besideFacing] says, nearest.
         */
        fun of(track: Track, holding: Holding, state: CarState, time: Double, isHeldRigid: Boolean = false, besideFacing: Direction? = null): CarPose {
            val along = state.distanceAt(track, time)
            val before = track.pointAt(along + holding.reach)
            val behind = track.pointAt(along - holding.reach)
            val onward = before.subtract(behind).normalize()
            if (holding.mounting.isBeside) return besideOf(track, along, holding, before.add(behind).scale(0.5), onward, besideFacing)
            val trackRight = Track.perpendicularTo(onward, track.rightAt(along))
            val turnedBy = state.turnedRoundAt(time) * PI
            val facing = onward.scale(cos(turnedBy)).add(trackRight.scale(sin(turnedBy)))
            val right = trackRight.scale(cos(turnedBy)).subtract(onward.scale(sin(turnedBy)))
            val swings = holding.mounting.swings && !isHeldRigid
            val lean = if (swings) leanOf(track, state, time, right) else rollOf(track, along, facing)
            val roughness = Roughness.of(track, holding, state, time, right, leansOut = !swings)
            val up = right.cross(facing)
            val heldAt = before.add(behind).scale(0.5).add(up.scale(roughness.lift))
            return CarPose(heldAt, facing, turnedTo(facing, right, lean + roughness.lean), holding.floor)
        }

        /**
         * How a car held as [holding] says stands [along] [track] at that one place alone, neither swinging nor shaken: along the
         * track the way nearer [facing], or beside it, facing as [besideFacing] says.
         */
        fun rigidAt(track: Track, along: Double, holding: Holding, facing: Vec3, besideFacing: Direction?): CarPose {
            val at = track.pointAt(along)
            val toward = track.towardAt(along)
            if (holding.mounting.isBeside) return besideOf(track, along, holding, at, toward, besideFacing)
            val sense = if (facing.dot(toward) < 0) -1.0 else 1.0
            val alongIt = toward.scale(sense)
            val right = Track.perpendicularTo(toward, track.rightAt(along)).scale(sense)
            return CarPose(at, alongIt, turnedTo(alongIt, right, rollOf(track, along, alongIt)), holding.floor)
        }

        /**
         * What a rough ride adds to a car's pose at a moment: a [lean] to its right, out on a bend where it does not swing and
         * shaking as it goes, and a [lift] off its track as it shakes. Nothing at all on a perfectly smooth one, or at rest.
         */
        private class Roughness(val lean: Double, val lift: Double) {
            companion object {
                private val NONE = Roughness(0.0, 0.0)

                fun of(track: Track, holding: Holding, state: CarState, time: Double, right: Vec3, leansOut: Boolean): Roughness {
                    val pace = state.journey?.pace ?: return NONE
                    val speed = state.speedAt(track, time)
                    if (pace.compensation <= 0.0 || speed <= 0.0) return NONE
                    val along = state.distanceAt(track, time)
                    val isFacingBack = right.dot(track.rightAt(along)) < 0
                    val outward = if (leansOut) {
                        val pull = pullToTheRight(track, holding.reach, state, time)
                        -pace.leansOutBy * LEANS_OUT_AT_MOST * tanh(pull / SWINGS_BY) * if (isFacingBack) -1 else 1
                    } else {
                        0.0
                    }
                    val shaking = pace.shakesBy * (speed / SHAKES_FULLY_AT).coerceAtMost(1.0)
                    return Roughness(outward + SHAKES_ROLL * shaking * wobbleAt(along, ROLL_PHASE), SHAKES_HEIGHT * shaking * wobbleAt(along, LIFT_PHASE))
                }

                /** A wobble from -1 to 1 that is the same at each place along the track, as rail joints and rough ground are. */
                private fun wobbleAt(along: Double, phase: Double): Double =
                    WOBBLE_WAVES.sumOf { (blocksPerWave, weight) -> weight * sin(2 * PI * along / blocksPerWave + phase) } / WOBBLE_WAVES.sumOf { it.second }

                /** The most a rough car leans out on a bend, in radians. */
                private const val LEANS_OUT_AT_MOST = 0.14

                /** How far a car shaking its hardest rolls and lifts, in radians and blocks, and the speed at which it does, in blocks a tick. */
                private const val SHAKES_ROLL = 0.025
                private const val SHAKES_HEIGHT = 0.035
                private const val SHAKES_FULLY_AT = 0.5
                private const val ROLL_PHASE = 0.0
                private const val LIFT_PHASE = 1.7

                /** The waves a wobble is made of: how many blocks each takes, and its weight. */
                private val WOBBLE_WAVES = listOf(0.73 to 1.0, 1.37 to 0.7, 2.9 to 0.5)
            }
        }

        /** A car held beside its track at [heldAt], its up along the track the way nearer upward, facing as near [besideFacing] as that lets it. */
        private fun besideOf(track: Track, along: Double, holding: Holding, heldAt: Vec3, onward: Vec3, besideFacing: Direction?): CarPose {
            val up = if (onward.y >= 0) onward else onward.reverse()
            val facing = Track.perpendicularTo(up, besideFacing?.unitVec3 ?: track.rightAt(along))
            val right = facing.cross(up)
            return CarPose(heldAt, facing, turnedTo(facing, right, 0.0), holding.floor)
        }

        /** How far the track at [along] leans a car facing [facing] to its right: as the track is rolled, or the other way facing back. */
        private fun rollOf(track: Track, along: Double, facing: Vec3): Double {
            val roll = track.rollAt(along)
            val isFacingBack = facing.dot(track.towardAt(along)) < 0
            return if (isFacingBack) -roll else roll
        }

        /** How far its top leans to its [right] as it swings out on bends, in radians: from all the pulls it has lately felt. */
        private fun leanOf(track: Track, state: CarState, time: Double, right: Vec3): Double {
            val along = (0..SWING_WEIGHTS.size).map { state.distanceAt(track, time - it * SWING_STEP) }
            val pulled = SWING_WEIGHTS.withIndex().sumOf { (step, weight) -> weight * pullBetween(track, along[step + 1], along[step]) }
            val felt = pulled * abs(pulled) / (abs(pulled) + SWING_HALF_FELT)
            val isFacingBack = right.dot(track.rightAt(along.first())) < 0
            return SWINGS_AT_MOST * tanh(felt / SWINGS_BY) * if (isFacingBack) -1 else 1
        }

        /**
         * How hard the track turned a car going [from] one place [to] another in a step, to the right of the way the track runs.
         * It is the whole of the turn between them, so a short sharp bend is felt as much wherever in it a step ends.
         */
        private fun pullBetween(track: Track, from: Double, to: Double): Double {
            if (from == to) return 0.0
            val turn = track.towardAt(to).subtract(track.towardAt(from)).dot(track.rightAt((from + to) / 2))
            val speed = (to - from) / SWING_STEP
            return turn * speed / SWING_STEP
        }

        /** How hard the track was turning it at [time], to the right of the way the track runs. */
        private fun pullToTheRight(track: Track, reach: Double, state: CarState, time: Double): Double {
            val speed = state.speedAt(track, time)
            if (speed == 0.0) return 0.0
            val along = state.distanceAt(track, time)
            val bend = track.towardAt(along + reach).subtract(track.towardAt(along - reach)).scale(0.5 / reach)
            return bend.dot(track.rightAt(along)) * speed * speed
        }

        private fun turnedTo(facing: Vec3, right: Vec3, lean: Double): Quaterniond {
            val up = right.cross(facing)
            val leaningUp = up.scale(cos(lean)).add(right.scale(sin(lean)))
            val leaningRight = right.scale(cos(lean)).subtract(up.scale(sin(lean)))
            val axes = Matrix3d(
                leaningRight.x, leaningRight.y, leaningRight.z,
                leaningUp.x, leaningUp.y, leaningUp.z,
                -facing.x, -facing.y, -facing.z,
            )
            return Quaterniond().setFromNormalized(axes)
        }
    }
}
