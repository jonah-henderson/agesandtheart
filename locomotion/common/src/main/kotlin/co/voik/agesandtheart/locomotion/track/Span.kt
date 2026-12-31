package co.voik.agesandtheart.locomotion.track

import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos

/**
 * A length of track from one anchor to the next: a cubic curve leaving the first and reaching the second the way each is
 * aimed, and read by distance along it.
 */
class Span(from: TrackPoint, to: TrackPoint) {
    private val start = from.at
    private val end = to.at
    private val rollLeaving = from.roll
    private val rollArriving = from.roll + shorterWayRound(to.roll - from.roll)
    private val leaving: Vec3
    private val arriving: Vec3

    init {
        val reach = start.distanceTo(end) * handleShare(from.toward, to.toward)
        leaving = start.add(from.toward.scale(reach))
        arriving = end.subtract(to.toward.scale(reach))
    }

    /** The distance along the curve at each of evenly spaced parameters, from 0 at the first. */
    private val distances: DoubleArray = run {
        val pieces = ceil(start.distanceTo(end) / PIECE_LENGTH).toInt().coerceIn(FEWEST_PIECES, MOST_PIECES)
        val along = DoubleArray(pieces + 1)
        for (piece in 0..<pieces) {
            along[piece + 1] = along[piece] + lengthBetween(piece.toDouble() / pieces, (piece + 1.0) / pieces)
        }
        along
    }

    val length: Double get() = distances.last()

    fun pointAt(distance: Double): Vec3 = point(parameterAt(distance))

    /** The way the curve runs at [distance], a unit long. */
    fun towardAt(distance: Double): Vec3 = slope(parameterAt(distance)).normalize()

    /** How far it is rolled at [distance]: from one end's roll to the other's, the shorter way round, easing out of the first and into the second. */
    fun rollAt(distance: Double): Double {
        if (rollLeaving == rollArriving) return rollLeaving
        val share = if (length > 0) (distance / length).coerceIn(0.0, 1.0) else 0.0
        val eased = share * share * (3 - 2 * share)
        return rollLeaving + (rollArriving - rollLeaving) * eased
    }

    /**
     * The parameter [distance] along: between the two nearest in the table, then corrected by how far that misses, so
     * that even steps of distance are even steps along the curve.
     */
    private fun parameterAt(distance: Double): Double {
        val wanted = distance.coerceIn(0.0, length)
        val found = distances.binarySearch(wanted)
        val piece = (if (found >= 0) found else -found - 2).coerceIn(0, distances.size - 2)
        val pieces = distances.size - 1
        val pieceStart = piece.toDouble() / pieces
        val share = (wanted - distances[piece]) / (distances[piece + 1] - distances[piece])
        var parameter = (piece + share) / pieces
        repeat(CORRECTIONS) {
            val missedBy = wanted - distances[piece] - lengthBetween(pieceStart, parameter)
            parameter = (parameter + missedBy / slope(parameter).length()).coerceIn(0.0, 1.0)
        }
        return parameter
    }

    /** The curve's length between two parameters, by Simpson's rule. */
    private fun lengthBetween(first: Double, second: Double): Double {
        val middle = (first + second) / 2
        return (second - first) / 6 * (slope(first).length() + 4 * slope(middle).length() + slope(second).length())
    }

    private fun point(t: Double): Vec3 {
        val u = 1 - t
        return start.scale(u * u * u).add(leaving.scale(3 * u * u * t)).add(arriving.scale(3 * u * t * t)).add(end.scale(t * t * t))
    }

    private fun slope(t: Double): Vec3 {
        val u = 1 - t
        return leaving.subtract(start).scale(3 * u * u)
            .add(arriving.subtract(leaving).scale(6 * u * t))
            .add(end.subtract(arriving).scale(3 * t * t))
    }

    companion object {
        /** How long each piece of the table is, in blocks, and how many there may be. */
        private const val PIECE_LENGTH = 0.5
        private const val FEWEST_PIECES = 8
        private const val MOST_PIECES = 1024
        private const val CORRECTIONS = 2

        /** How far past half a turn a roll may be and still be taken as half a turn. */
        private const val HALF_A_TURN_WITHIN = 1.0e-6

        /** A roll of [radians] as the shorter way round to the same place; half a turn is kept the way it is. */
        fun shorterWayRound(radians: Double): Double = when {
            radians > PI + HALF_A_TURN_WITHIN -> radians - 2 * PI
            radians < -PI - HALF_A_TURN_WITHIN -> radians + 2 * PI
            else -> radians
        }

        /**
         * How far each end runs on straight, as a share of the distance between them: what makes a circle's arc of two
         * points on a circle, and an even straight line of two in a line.
         */
        private fun handleShare(from: Vec3, to: Vec3): Double {
            val turn = acos(from.dot(to).coerceIn(-1.0, 1.0))
            val half = cos(turn / 4)
            return 1 / (3 * half * half)
        }
    }
}
