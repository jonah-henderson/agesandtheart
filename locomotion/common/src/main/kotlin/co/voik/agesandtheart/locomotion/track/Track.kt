package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * A point track passes through, the way it runs there, a unit long, and how far it is rolled to the right, in radians; and
 * where it runs straight up or down, which way is right there, since level gives none.
 */
data class TrackPoint(val at: Vec3, val toward: Vec3, val roll: Double = 0.0, val rightWhereUpright: Vec3? = null) {
    companion object {
        val CODEC: Codec<TrackPoint> = RecordCodecBuilder.create { instance ->
            instance.group(
                Vec3.CODEC.fieldOf("at").forGetter(TrackPoint::at),
                Vec3.CODEC.fieldOf("toward").forGetter(TrackPoint::toward),
                Codec.DOUBLE.optionalFieldOf("roll", 0.0).forGetter(TrackPoint::roll),
                Vec3.CODEC.optionalFieldOf("right_where_upright").forGetter { Optional.ofNullable(it.rightWhereUpright) },
            ).apply(instance) { at, toward, roll, right -> TrackPoint(at, toward, roll, right.orElse(null)) }
        }
    }
}

/** Which ways are [right] and [up] of track where it runs, each a unit long. */
data class TrackFrame(val right: Vec3, val up: Vec3)

/**
 * Track through each of [points] in turn, read by distance along the whole of it. Past either end it runs on straight,
 * for a car standing at the very end to be held by.
 */
class Track(val points: List<TrackPoint>) {

    init {
        require(points.size >= 2) { "track runs between two points at least, not ${points.size}" }
    }

    private val spans: List<Span> by lazy(LazyThreadSafetyMode.PUBLICATION) { points.zipWithNext(::Span) }

    /** How far along each span starts. */
    private val starts: DoubleArray by lazy(LazyThreadSafetyMode.PUBLICATION) { spans.runningFold(0.0) { along, span -> along + span.length }.toDoubleArray() }

    val length: Double get() = starts.last()

    /** How far along the point at [index] is. */
    fun distanceToPoint(index: Int): Double = starts[index]

    fun pointAt(distance: Double): Vec3 = when {
        distance < 0 -> points.first().run { at.add(toward.scale(distance)) }
        distance > length -> points.last().run { at.add(toward.scale(distance - length)) }
        else -> spanAt(distance).let { spans[it].pointAt(distance - starts[it]) }
    }

    /** The way it runs at [distance], a unit long. */
    fun towardAt(distance: Double): Vec3 {
        val within = distance.coerceIn(0.0, length)
        return spanAt(within).let { spans[it].towardAt(within - starts[it]) }
    }

    /** Whether it bends anywhere. */
    val bends: Boolean by lazy { bendsBetween(0.0, length) }

    /** Whether it bends between [from] and [to] along it. */
    fun bendsBetween(from: Double, to: Double): Boolean {
        val setsOff = towardAt(from)
        val samples = ceil(abs(to - from) / LOOKED_AT_EVERY).toInt().coerceAtLeast(1)
        return (1..samples).any { towardAt(from + (to - from) * it / samples).dot(setsOff) < STRAIGHT_WITHIN }
    }

    /** How far it is rolled to the right at [distance], in radians; as at either end past it. */
    fun rollAt(distance: Double): Double {
        val within = distance.coerceIn(0.0, length)
        return spanAt(within).let { spans[it].rollAt(within - starts[it]) }
    }

    /**
     * Which way is right of the way it runs at [distance], before any roll, a unit long: level wherever the track is not
     * upright, and carried on from either side through where it is, so rails keep their sides through the vertical and a
     * car that goes over the top comes down the far side upside down.
     */
    fun rightAt(distance: Double): Vec3 {
        val within = distance.coerceIn(0.0, length)
        val share = if (length > 0) within / length * (rights.size - 1) else 0.0
        val index = share.toInt().coerceIn(0, rights.size - 2)
        val between = rights[index].lerp(rights[index + 1], share - index)
        return perpendicularTo(towardAt(within), between)
    }

    /** Which ways are right and up at [distance], rolled as it is. */
    fun frameAt(distance: Double): TrackFrame {
        val levelRight = rightAt(distance)
        val levelUp = levelRight.cross(towardAt(distance))
        val roll = rollAt(distance)
        return TrackFrame(
            right = levelRight.scale(cos(roll)).subtract(levelUp.scale(sin(roll))),
            up = levelUp.scale(cos(roll)).add(levelRight.scale(sin(roll))),
        )
    }

    private val rights: List<Vec3> by lazy {
        val count = ceil(length / RIGHT_SAMPLED_EVERY).toInt().coerceAtLeast(1)
        val first = points.first()
        val seed = first.rightWhereUpright ?: first.toward.cross(UPRIGHT).takeIf { it.lengthSqr() > NONE }?.normalize() ?: EAST
        (0..count).runningFold(levelOrCarried(towardAt(0.0), seed)) { before, sample ->
            levelOrCarried(towardAt(length * sample / count), before)
        }.drop(1)
    }

    private fun spanAt(distance: Double): Int {
        val found = starts.binarySearch(distance)
        return (if (found >= 0) found else -found - 2).coerceIn(spans.indices)
    }

    companion object {
        val CODEC: Codec<Track> = TrackPoint.CODEC.listOf(2, Int.MAX_VALUE).xmap(::Track, Track::points)

        private const val RIGHT_SAMPLED_EVERY = 0.25
        private const val NONE = 1.0e-12

        /** How far off upright the way on is, as its level part, where right begins to be level, and where it is wholly. */
        private const val LEVEL_BEGINS = 0.02
        private const val LEVEL_WHOLLY = 0.2

        /** How often it is looked at for a bend, in blocks, and the cosine of the most it may turn aside and be straight: about a degree. */
        private const val LOOKED_AT_EVERY = 0.5
        private const val STRAIGHT_WITHIN = 0.9998

        private val UPRIGHT = Vec3(0.0, 1.0, 0.0)
        private val EAST = Vec3(1.0, 0.0, 0.0)

        /** Right of [toward]: level, the side nearer [before], where it can be; [before] carried on where it cannot; between, near upright. */
        fun levelOrCarried(toward: Vec3, before: Vec3): Vec3 {
            val carried = perpendicularTo(toward, before)
            val level = toward.cross(UPRIGHT)
            val levelness = level.length()
            if (levelness < LEVEL_BEGINS) return carried
            val levelRight = level.normalize().let { if (it.dot(before) < 0) it.reverse() else it }
            val weight = ((levelness - LEVEL_BEGINS) / (LEVEL_WHOLLY - LEVEL_BEGINS)).coerceIn(0.0, 1.0)
            return perpendicularTo(toward, carried.lerp(levelRight, weight))
        }

        /** [direction] made square to [toward] and a unit long; any square direction where it runs along [toward]. */
        fun perpendicularTo(toward: Vec3, direction: Vec3): Vec3 {
            val square = direction.subtract(toward.scale(direction.dot(toward)))
            if (square.lengthSqr() > NONE) return square.normalize()
            val other = if (abs(toward.x) < 0.9) EAST else Vec3(0.0, 0.0, 1.0)
            return other.subtract(toward.scale(other.dot(toward))).normalize()
        }
    }
}
