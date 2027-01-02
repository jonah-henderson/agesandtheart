package co.voik.agesandtheart.locomotion.track

import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos

/**
 * Which way up a run of track is at each of its anchors. One whose roll was never set stays the way up the track comes to it,
 * upside down over the top of a loop and after; one whose roll was set is rolled so far from the right way up. A run comes out
 * the same whichever end it is worked out from.
 */
object WayUp {
    /** A [point] of a run, its roll as its anchor was turned, and whether that was ever set; [isWhereItBegins] at a spinner's hoop, whose way up the run takes. */
    data class Turned(val point: TrackPoint, val isRollSet: Boolean, val isWhereItBegins: Boolean = false)

    /** How little of a direction is across another before it does not say which side it is on. */
    private const val NEITHER_SIDE = 0.02
    private const val UPSIDE_DOWN_BELOW = -0.1

    /** How level, and how nearly the same way on as the one before, every point of a run is that cannot turn upside down. */
    private const val LEVEL_ENOUGH = 0.5
    private const val SCORES_ALIKE = 1.0e-6

    /** What a run with one more end upside down counts for, against how much it twists on its bends. */
    private const val AN_END_UPSIDE_DOWN = 1000.0

    private const val QUARTER_TURN = PI / 2
    private const val ANGLES_ALIKE = 1.0e-6
    private val UPRIGHT = Vec3(0.0, 1.0, 0.0)

    /** The points of [run] with the roll each has from the way up track carries through them all, as [Track] reads it. */
    fun along(run: List<Turned>): List<TrackPoint> {
        if (run.size < 2 || staysUpright(run)) return run.map { it.point }
        val runsBackward = comesBefore(run.last().point.at, run.first().point.at)
        if (!runsBackward) return run.zip(rollsAlong(run)) { turned, roll -> turned.point.copy(roll = roll) }
        val backward = run.asReversed().map { it.copy(point = reversed(it.point)) }
        val rolls = rollsAlong(backward)
        val carriedAtItsEnd = Track(backward.map { it.point }).let { it.rightAt(it.length) }
        val startsUpsideDownOfIt = Track.startingRight(run.first().point).dot(carriedAtItsEnd) > 0
        val offset = if (startsUpsideDownOfIt) PI else 0.0
        return run.zip(rolls.asReversed()) { turned, roll -> turned.point.copy(roll = offset - roll) }
    }

    /** [point] as track run the other way passes it. */
    private fun reversed(point: TrackPoint) = TrackPoint(point.at, point.toward.reverse(), -point.roll, point.rightWhereUpright?.reverse())

    private fun comesBefore(one: Vec3, other: Vec3): Boolean = compareValuesBy(one, other, { it.x }, { it.y }, { it.z }) < 0

    private fun staysUpright(run: List<Turned>): Boolean {
        val isNeverRolledOver = run.none { it.isRollSet && abs(it.point.roll) > QUARTER_TURN + ANGLES_ALIKE }
        val isLevelEnough = run.all { abs(it.point.toward.y) < LEVEL_ENOUGH }
        val neverTurnsBack = run.zipWithNext().all { (here, next) -> here.point.toward.dot(next.point.toward) > 0 }
        return isNeverRolledOver && isLevelEnough && neverTurnsBack
    }

    /**
     * The rolls along [run] from the way up carried through it from its first point. An unset stretch takes its way up from one
     * side or the other, the whole run through: whichever leaves fewer of its ends upside down, and twists less on its bends.
     */
    private fun rollsAlong(run: List<Turned>): List<Double> {
        val track = Track(run.map { it.point })
        val rights = run.indices.map { track.rightAt(track.distanceToPoint(it)) }
        fun isCarriedUpsideDown(index: Int): Boolean? {
            val point = run[index].point
            val rightWayUp = point.toward.cross(UPRIGHT).takeIf { it.length() > NEITHER_SIDE } ?: point.rightWhereUpright
            val side = rightWayUp?.dot(rights[index]) ?: return null
            return if (abs(side) < NEITHER_SIDE) null else side < 0
        }
        fun rollsFrom(order: IntProgression): List<Double> {
            val rolls = DoubleArray(run.size)
            var carried = if (isCarriedUpsideDown(order.first) == true) PI else 0.0
            for (index in order) {
                val turned = run[index]
                if (!turned.isRollSet) {
                    rolls[index] = carried
                    continue
                }
                val rightWayUp = isCarriedUpsideDown(index)?.let { if (it) PI else 0.0 } ?: carried
                rolls[index] = rightWayUp + turned.point.roll
                val isRolledOver = abs(turned.point.roll) > QUARTER_TURN + ANGLES_ALIKE
                carried = if (isRolledOver) rightWayUp + (if (turned.point.roll > 0) PI else -PI) else rightWayUp
            }
            return rolls.toList()
        }
        fun isUpsideDown(index: Int, roll: Double): Boolean {
            val up = rights[index].cross(run[index].point.toward)
            return up.y * cos(roll) < UPSIDE_DOWN_BELOW
        }
        fun twistsOnBends(rolls: List<Double>): Double = rolls.zipWithNext().withIndex().sumOf { (index, ends) ->
            val bend = acos(run[index].point.toward.dot(run[index + 1].point.toward).coerceIn(-1.0, 1.0))
            abs(Span.shorterWayRound(ends.second - ends.first)) * bend
        }
        fun scoreOf(rolls: List<Double>): Double =
            listOf(0, run.lastIndex).count { isUpsideDown(it, rolls[it]) } * AN_END_UPSIDE_DOWN + twistsOnBends(rolls)

        val fromTheFirst = rollsFrom(run.indices)
        val fromTheLast = rollsFrom(run.indices.reversed())
        val mustBeginFirst = run.first().isWhereItBegins
        val mustBeginLast = run.last().isWhereItBegins && !mustBeginFirst
        return when {
            mustBeginFirst -> fromTheFirst
            mustBeginLast -> fromTheLast
            scoreOf(fromTheLast) < scoreOf(fromTheFirst) - SCORES_ALIKE -> fromTheLast
            else -> fromTheFirst
        }
    }
}
