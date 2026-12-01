package co.voik.agesandtheart.optics

import net.minecraft.core.Direction
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot

/**
 * One of a collector's leaves: how far it has slid out of the centre, from 0 stowed to 1 at the edge it slides out
 * at; how far it has swung round from there toward its own place, in radians about the dish's normal; and how far it
 * has inclined, from 0 flat to 1 at [CollectorMotion.LEAF_INCLINE].
 */
data class LeafPose(val slidOut: Float, val swing: Float, val inclined: Float) {
    val isStowed: Boolean get() = slidOut <= 0f
}

/** What a collector's dish sounds as it unfolds: a leaf locking as it comes fully out of the centre. */
enum class CollectorSound { LOCK }

/**
 * Where a collector's dish stands: how far its neck has risen out of the base, from 0 sunk at rest to 1 standing;
 * turned [yaw] radians about the vertical with its neck, from its front facing north, and tilted [tilt] radians on its
 * hinge, its face toward its front where that is positive and away where negative; each leaf, in the order they
 * unfold; whether its servo is [driving] its neck, leaves, incline, tilt or turn; and the [sounds] it made since it
 * was last asked.
 */
data class DishPose(
    val neckRisen: Float,
    val yaw: Float,
    val tilt: Float,
    val leaves: List<LeafPose>,
    val driving: Boolean = false,
    val sounds: List<CollectorSound> = emptyList(),
) {
    /** The way its face looks. */
    val facing: Vector3f get() = Vector3f(UP).rotateX(-tilt).rotateY(yaw)
}

/**
 * A collector's moving parts as the client shows them, never saved: its focuser easing a quarter turn to the output
 * face, and its dish unfolding while a sun is up and folding away while none is.
 *
 * Unfolding, the neck first rises out of the base, lifting the centre, and each motion after it waits a moment after
 * the one before. The leaves slide out of the centre at the same edge one after another, each the moment the one before
 * is clear of it, and swing round the same way to their own eighths of the circle, the one going farthest first, so
 * none passes one already in place. They swing an eighth in the time one takes to slide out, so they go round an eighth
 * apart and all arrive as the last is out. Then all incline together; the dish tilts on its hinge to face the sun; it
 * turns with its neck about the vertical; and it follows the sun: tilted either way, whichever turns it least from
 * where it faced at rest, so a sun crossing straight overhead, as vanilla's does, is followed by the tilt alone.
 * Folding is the same run backwards, turning back to face as it did at rest before anything else, and a change of mind
 * partway turns it round where it stands.
 *
 * One seen for the first time is shown where it would have finished, unless it was just placed: that one unfolds
 * from folded and from facing north, by night as well, turning to the sun only as it rises, and folds again if no sun
 * is up.
 */
class CollectorMotion {
    private var focuserFacing: Direction? = null
    private var focuserFromYaw = 0f
    private var focuserToYaw = 0f
    private var focuserTurnStartedNanos = 0L

    private var unfoldedSeconds = Float.NaN
    private var isUnfoldingAsPlaced = false
    private var followedYaw = 0f
    private var followedTilt = 0f
    private var lastNanos = 0L

    /** How far the focuser is turned about the vertical, in radians from facing north, to show [facing] now. */
    fun focuserYawNow(facing: Direction, nowNanos: Long): Float {
        val shownFacing = focuserFacing
        if (shownFacing == null) {
            focuserFacing = facing
            focuserFromYaw = yawToward(facing.stepX.toFloat(), facing.stepZ.toFloat())
            focuserToYaw = focuserFromYaw
        } else if (shownFacing != facing) {
            val shownNow = focuserYawAt(nowNanos)
            focuserFacing = facing
            focuserFromYaw = shownNow
            focuserToYaw = shownNow + shortestTurn(shownNow, yawToward(facing.stepX.toFloat(), facing.stepZ.toFloat()))
            focuserTurnStartedNanos = nowNanos
        }
        return focuserYawAt(nowNanos)
    }

    private fun focuserYawAt(nowNanos: Long): Float {
        val progress = ((nowNanos - focuserTurnStartedNanos) / MirrorTurning.TURN_NANOS).toFloat().coerceIn(0f, 1f)
        return focuserFromYaw + (focuserToYaw - focuserFromYaw) * MirrorTurning.eased(progress)
    }

    /**
     * The dish now: unfolding toward [sun] (a direction from the collector, or null while none is up) where it [isOpen],
     * and folding away where it is not; [isJustPlaced] says the collector was placed a moment ago.
     */
    fun dishNow(sun: Vector3f?, nowNanos: Long, isJustPlaced: Boolean = false, isOpen: Boolean = sun != null): DishPose {
        val isFirstSeen = unfoldedSeconds.isNaN()
        val unfoldedBefore = unfoldedSeconds
        val isHeard = !isFirstSeen && (nowNanos - lastNanos) / NANOS_PER_SECOND <= HEARD_WITHIN_SECONDS
        if (isFirstSeen) {
            isUnfoldingAsPlaced = isJustPlaced
            val startsUnfolded = isOpen && !isJustPlaced
            unfoldedSeconds = if (startsUnfolded) Unfolding.TOTAL_SECONDS else 0f
            if (sun != null && !isJustPlaced) aimAt(sun)
        } else {
            val elapsedSeconds = ((nowNanos - lastNanos) / NANOS_PER_SECOND).toFloat()
            val isUnfolding = isOpen || isUnfoldingAsPlaced
            val step = if (isUnfolding) elapsedSeconds else -elapsedSeconds
            unfoldedSeconds = (unfoldedSeconds + step).coerceIn(0f, Unfolding.TOTAL_SECONDS)
            if (unfoldedSeconds >= Unfolding.TILT_STARTS) isUnfoldingAsPlaced = false
            val isShowingItsAim = unfoldedSeconds > Unfolding.TILT_STARTS
            when {
                sun == null -> Unit
                isShowingItsAim -> follow(sun, elapsedSeconds)
                else -> aimAt(sun)
            }
        }
        lastNanos = nowNanos
        val tilted = Unfolding.easedProgress(unfoldedSeconds, Unfolding.TILT_STARTS, Unfolding.TILT_SECONDS)
        val turned = Unfolding.easedProgress(unfoldedSeconds, Unfolding.TURN_STARTS, Unfolding.TURN_SECONDS)
        val neckRisen = Unfolding.easedProgress(unfoldedSeconds, 0f, Unfolding.NECK_SECONDS)
        val hasMoved = !isFirstSeen && unfoldedSeconds != unfoldedBefore
        val isDriving = hasMoved && Unfolding.drivesBetween(unfoldedBefore, unfoldedSeconds)
        val sounds = if (isHeard) Unfolding.soundsBetween(unfoldedBefore, unfoldedSeconds) else emptyList()
        val leaves = Unfolding.leavesAt(unfoldedSeconds)
        return DishPose(neckRisen, followedYaw * turned, followedTilt * tilted, leaves, isDriving, sounds)
    }

    /** Aims the dish at [sun] from how it faces at rest, for when it is shown aiming there. */
    private fun aimAt(sun: Vector3f) {
        followedYaw = leastTurnToward(sun, 0f)
        followedTilt = tiltToward(sun, followedYaw)
    }

    /** Turns the dish part of the way toward [sun], by how long it has been since it was last turned. */
    private fun follow(sun: Vector3f, elapsedSeconds: Float) {
        val share = 1f - exp(-elapsedSeconds * FOLLOWING_RATE)
        val wantedYaw = followedYaw + leastTurnToward(sun, followedYaw)
        followedTilt += (tiltToward(sun, wantedYaw) - followedTilt) * share
        followedYaw = withinAHalfTurn(followedYaw + (wantedYaw - followedYaw) * share)
    }

    /** When each part of unfolding happens, in seconds from folded. */
    private object Unfolding {
        private const val LEAVES = 8
        const val NECK_SECONDS = 1.5f

        /** How long it rests between one motion and the next, so its servo is not heard without a break. */
        private const val PAUSE_SECONDS = 0.75f
        private const val SLIDE_SECONDS = 1f
        private const val INCLINE_SECONDS = 1f
        const val TILT_SECONDS = 2f
        const val TURN_SECONDS = 2f

        /** An eighth of a turn in the time a leaf takes to slide out. */
        private const val SWING_RADIANS_PER_SECOND = 2f * PI.toFloat() / LEAVES / SLIDE_SECONDS

        /** When the [order]th leaf to unfold starts sliding out, and how far it swings: the first, seven eighths. */
        private class LeafTimes(order: Int) {
            val slideStarts = LEAVES_START + order * SLIDE_SECONDS
            val swingStarts = slideStarts + SLIDE_SECONDS
            val swing = (LEAVES - 1 - order) * 2f * PI.toFloat() / LEAVES
            val swingSeconds = swing / SWING_RADIANS_PER_SECOND
        }

        private const val LEAVES_START = NECK_SECONDS + PAUSE_SECONDS

        private val LEAF_TIMES: List<LeafTimes> = (0..<LEAVES).map(::LeafTimes)

        private val LEAVES_ARRIVE: Float = LEAF_TIMES.maxOf { it.swingStarts + it.swingSeconds }
        private val INCLINE_STARTS: Float = LEAVES_ARRIVE + PAUSE_SECONDS
        val TILT_STARTS: Float = INCLINE_STARTS + INCLINE_SECONDS + PAUSE_SECONDS
        val TURN_STARTS: Float = TILT_STARTS + TILT_SECONDS + PAUSE_SECONDS
        val TOTAL_SECONDS: Float = TURN_STARTS + TURN_SECONDS

        /** Each motion its servo drives, as when it starts and ends: the neck, the leaves, the incline, the tilt, the turn. */
        private val DRIVEN: List<ClosedFloatingPointRange<Float>> = listOf(
            0f..NECK_SECONDS,
            LEAVES_START..LEAVES_ARRIVE,
            INCLINE_STARTS..INCLINE_STARTS + INCLINE_SECONDS,
            TILT_STARTS..TILT_STARTS + TILT_SECONDS,
            TURN_STARTS..TOTAL_SECONDS,
        )

        /** Whether running from [before] to [now], seconds into unfolding, either way, moves anything its servo drives. */
        fun drivesBetween(before: Float, now: Float): Boolean {
            val earlier = minOf(before, now)
            val later = maxOf(before, now)
            return DRIVEN.any { motion -> motion.start < later && motion.endInclusive > earlier }
        }

        /** Each leaf locks as it comes fully out of the centre, unfolding, before it swings round. */
        private val LOCKS_AT: List<Float> = LEAF_TIMES.map { it.swingStarts }

        /** What sounds between [before] and [now], seconds into unfolding. */
        fun soundsBetween(before: Float, now: Float): List<CollectorSound> {
            fun isPassed(at: Float) = at >= before && at < now
            return LOCKS_AT.filter(::isPassed).map { CollectorSound.LOCK }
        }

        /** How far through a motion starting at [starts] and lasting [lasts] seconds it is at [seconds], steadily. */
        fun linearProgress(seconds: Float, starts: Float, lasts: Float): Float {
            if (lasts <= 0f) return if (seconds > starts) 1f else 0f
            return ((seconds - starts) / lasts).coerceIn(0f, 1f)
        }

        /** The same, slow at either end. */
        fun easedProgress(seconds: Float, starts: Float, lasts: Float): Float =
            MirrorTurning.eased(linearProgress(seconds, starts, lasts))

        fun leavesAt(seconds: Float): List<LeafPose> {
            val inclined = easedProgress(seconds, INCLINE_STARTS, INCLINE_SECONDS)
            return LEAF_TIMES.map { leaf ->
                val slidOut = linearProgress(seconds, leaf.slideStarts, SLIDE_SECONDS)
                val swung = linearProgress(seconds, leaf.swingStarts, leaf.swingSeconds)
                LeafPose(slidOut, leaf.swing * swung, inclined)
            }
        }
    }

    companion object {
        /** How long the dish takes to unfold, or to fold. */
        val UNFOLDING_SECONDS: Float get() = Unfolding.TOTAL_SECONDS

        /** How steeply the dish tilts at most, toward a sun low in the sky. */
        const val STEEPEST_TILT = 50f * DEGREES

        /** How steeply a leaf stands up from the centre, unfolded. */
        const val LEAF_INCLINE = 15f * DEGREES

        /** How quickly the dish closes on the sun it follows, per second. */
        private const val FOLLOWING_RATE = 1.5f

        /** How near overhead a sun is, as the length of its direction's level part, for the dish to hold its yaw. */
        private const val NEARLY_OVERHEAD = 0.02f
        private const val NANOS_PER_SECOND = 1_000_000_000.0

        /** How long since it was last drawn it may be for what it passed meanwhile to be heard, and not a burst at once. */
        private const val HEARD_WITHIN_SECONDS = 0.5f

        /** The turn about the vertical, in radians, that takes north to the level part of (x, z). */
        private fun yawToward(x: Float, z: Float): Float = atan2(-x, -z)

        /**
         * The least turn about the vertical from [yaw] that puts [sun] in the plane the dish tilts in, ahead of it or
         * behind, the dish then tilting away; none while the sun is so near overhead that which way it lies means little.
         */
        private fun leastTurnToward(sun: Vector3f, yaw: Float): Float {
            val isNearlyOverhead = hypot(sun.x, sun.z) < NEARLY_OVERHEAD
            if (isNearlyOverhead) return 0f
            val turnToFaceIt = shortestTurn(yaw, yawToward(sun.x, sun.z))
            val turnToBackOntoIt = shortestTurn(yaw, yawToward(-sun.x, -sun.z))
            return if (abs(turnToFaceIt) <= abs(turnToBackOntoIt)) turnToFaceIt else turnToBackOntoIt
        }

        /**
         * How far the dish turned to [yaw] tilts toward [sun], forward or back: as far from flat as the sun is from
         * overhead in the plane it tilts in, up to [STEEPEST_TILT] either way.
         */
        private fun tiltToward(sun: Vector3f, yaw: Float): Float {
            val ahead = Vector3f(0f, 0f, -1f).rotateY(yaw)
            return atan2(sun.dot(ahead), sun.y).coerceIn(-STEEPEST_TILT, STEEPEST_TILT)
        }

        /** [yaw], turned whole turns to lie within half a turn of none. */
        private fun withinAHalfTurn(yaw: Float): Float = shortestTurn(0f, yaw)

        /** The turn from [from] to [to], in radians, the short way round. */
        private fun shortestTurn(from: Float, to: Float): Float {
            val fullTurn = 2f * PI.toFloat()
            val forward = (to - from).mod(fullTurn)
            return if (forward > PI) forward - fullTurn else forward
        }
    }
}

private const val DEGREES = (PI / 180.0).toFloat()
private val UP = Vector3f(0f, 1f, 0f)
