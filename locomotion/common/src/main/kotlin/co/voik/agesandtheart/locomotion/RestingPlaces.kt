package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.LevelHeightAccessor
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sign

/**
 * Where a car comes to rest on its line: worked out alike on the server, which sends it there, and on a client, which shows
 * where it would stand.
 */
object RestingPlaces {
    private const val SAME_PLACE = 1.0e-4
    private const val HALF_A_BLOCK = 0.5

    /** How far off an axis of the world track may run and still be square to it, as a direction. */
    private const val OFF_AN_AXIS = 1.0e-3

    /**
     * Where the car on [line], built of [body], comes to rest at [stop], arriving onward along the line where [isOnward]: with
     * the cell there that [CarBody.stopsAhead] says; or for a car with stop plates, where [platform], the plates by that dock,
     * holds any, with that cell level with the foremost of them the way it comes. So it stands square at a dock squared to the
     * world. Never so near an end of the line that a bogey would leave the track; and where it would stand partly past the
     * top or bottom of [world], back the way it came by as many whole blocks as it takes to stand inside, still at the stop;
     * or, where no such place is at the stop, as though the world had no end, for the way there to stop it short.
     */
    fun at(line: RailLine, body: CarBody, stop: Bound, isOnward: Boolean, world: LevelHeightAccessor, platform: Collection<BlockPos> = emptyList()): Bound {
        val leg = line.legs.getOrNull(stop.leg) ?: return stop
        val holding = line.holdingFor(leg.mounting)
        val ahead = aheadAlongTheTrack(leg, stop.at, line.facesOnwardOn(stop.leg))
        val meetsAt = if (body.stopPlates.isEmpty()) stop.at else foremostOf(platform, leg, stop.at, isOnward) ?: stop.at
        val comesAhead = isOnward == ahead > 0
        val heldAt = meetsAt - ahead * body.stopsAhead(holding, wasMadeOnAShaft = line.body?.wasMadeOnAShaft == true, comesAhead)
        val resting = withItsBogeysOnTheTrack(line, body, stop.leg, heldAt)
        return stop.copy(at = nearestInside(line, body, stop.copy(at = meetsAt), resting, isOnward, world) ?: resting)
    }

    /**
     * Where along [leg] the foremost of [platform] lies, going onward where [isOnward], level with the track by the dock at
     * [dockAt]; null where there are none, or the track there is not square to the world.
     */
    private fun foremostOf(platform: Collection<BlockPos>, leg: Leg, dockAt: Double, isOnward: Boolean): Double? {
        if (platform.isEmpty()) return null
        val toward = leg.track.towardAt(dockAt)
        val axis = Direction.getApproximateNearest(toward).axis
        val isSquare = abs(toward.get(axis)) > 1 - OFF_AN_AXIS
        if (!isSquare) return null
        val dock = leg.track.pointAt(dockAt).get(axis)
        val along = platform.map { dockAt + (it.get(axis) + HALF_A_BLOCK - dock) * sign(toward.get(axis)) }
        return if (isOnward) along.max() else along.min()
    }

    /** The nearest place to [resting], back the way the car came, that it stands inside [world] and is still at [stop]; null where there is none. */
    private fun nearestInside(line: RailLine, body: CarBody, stop: Bound, resting: Double, isOnward: Boolean, world: LevelHeightAccessor): Double? {
        if (standsInside(line, body, stop.leg, resting, world)) return resting
        val back = if (isOnward) -1.0 else 1.0
        val ends = endsAlongTheTrack(line, body, stop.leg, resting)
        val itsLength = ceil(ends.endInclusive - ends.start).toInt() + 1
        fun isStillAtTheStop(at: Double): Boolean {
            val endsThere = endsAlongTheTrack(line, body, stop.leg, at)
            return stop.at - at in (endsThere.start - HALF_A_BLOCK)..(endsThere.endInclusive + HALF_A_BLOCK)
        }
        fun isOnTheTrack(at: Double) = abs(withItsBogeysOnTheTrack(line, body, stop.leg, at) - at) < SAME_PLACE
        return (1..itsLength).map { resting + back * it }
            .firstOrNull { isOnTheTrack(it) && isStillAtTheStop(it) && standsInside(line, body, stop.leg, it, world) }
    }

    /** Whether the car on [line], built of [body], stands wholly between the bottom and the top of [world], as blocks can, held at [at] on leg [legIndex]. */
    private fun standsInside(line: RailLine, body: CarBody, legIndex: Int, at: Double, world: LevelHeightAccessor): Boolean {
        val leg = line.legs.getOrNull(legIndex) ?: return true
        val standing = CarState(standingAt = at, facesOnward = line.facesOnwardOn(legIndex))
        val pose = CarPose.of(leg.track, line.holdingFor(leg.mounting), standing, 0.0, besideFacing = leg.besideFacing)
        val heights = body.corners.map { pose.placeFromFloor(it).y }
        return heights.min() >= world.minY - SAME_PLACE && heights.max() <= world.maxY + 1 + SAME_PLACE
    }

    /**
     * The places within a block or so of [near] along the leg [line] is on, nearest first, where its car, built of [body],
     * would stand square to the world and wholly inside [world], as blocks can. None on a slope or a bend.
     */
    fun squareNear(line: RailLine, body: CarBody, near: Double, world: LevelHeightAccessor): List<Double> {
        if (!isTrackSquareAt(line, near)) return emptyList()
        val toward = line.track.towardAt(near)
        val axis = Direction.getApproximateNearest(toward).axis
        val middleOfACell = poseStandingAt(line, near).placeFromFloor(body.fromFloor(BlockPos.ZERO).add(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK)).get(axis)
        val toTheGrid = (floor(middleOfACell) + HALF_A_BLOCK - middleOfACell) * sign(toward.get(axis))
        fun standsSquare(at: Double): Boolean {
            val isOnTheTrack = abs(withItsBogeysOnTheTrack(line, body, line.onLeg, at) - at) < SAME_PLACE
            return isOnTheTrack && isTrackSquareAt(line, at) && Squared.of(poseStandingAt(line, at), body) != null && standsInside(line, body, line.onLeg, at, world)
        }
        return listOf(toTheGrid, toTheGrid - 1, toTheGrid + 1).sortedBy(::abs).map { near + it }.filter(::standsSquare)
    }

    /** Whether the track [at] along the leg [line] is on runs along an axis of the world. */
    fun isTrackSquareAt(line: RailLine, at: Double): Boolean {
        val toward = line.track.towardAt(at)
        return abs(toward.get(Direction.getApproximateNearest(toward).axis)) > 1 - OFF_AN_AXIS
    }

    private fun poseStandingAt(line: RailLine, at: Double): CarPose =
        line.copy(car = CarState(standingAt = at, facesOnward = line.car.facesOnward)).poseAt(0.0)

    /** Whether the car on [line], standing [here] along its leg, would go onward along the line to reach [stop]: the way it faces, where it is there already. */
    fun isHeadedOnward(line: RailLine, stop: Bound, here: Double): Boolean = when {
        stop.leg != line.onLeg -> stop.leg > line.onLeg
        abs(stop.at - here) < SAME_PLACE -> line.car.facesOnward
        else -> stop.at > here
    }

    /** How far its back and front cells stand along the track from where the car on [line], built of [body], is held at [at] on leg [legIndex]. */
    fun endsAlongTheTrack(line: RailLine, body: CarBody, legIndex: Int, at: Double): ClosedFloatingPointRange<Double> {
        val leg = line.legs[legIndex]
        return alongTheTrack(body.endsAhead(line.holdingFor(leg.mounting)), aheadAlongTheTrack(leg, at, line.facesOnwardOn(legIndex)))
    }

    /**
     * [heldAt] on leg [legIndex] of [line], kept on its track, and from its ends where they are the line's by as far as the
     * bogeys of [body] reach past where it is held.
     */
    fun withItsBogeysOnTheTrack(line: RailLine, body: CarBody, legIndex: Int, heldAt: Double): Double {
        val leg = line.legs[legIndex]
        val bogeys = alongTheTrack(body.bogeysAhead(line.holdingFor(leg.mounting)), aheadAlongTheTrack(leg, heldAt, line.facesOnwardOn(legIndex)))
        val length = leg.track.length
        val least = if (legIndex == 0) maxOf(-bogeys.start, 0.0) else 0.0
        val most = if (legIndex == line.legs.lastIndex) minOf(length - bogeys.endInclusive, length) else length
        return if (least <= most) heldAt.coerceIn(least, most) else (least + most) / 2
    }

    /**
     * Which way along the track at [at] on [leg] a car's body counts ahead ([CarBody.endsAhead]): onward, 1, or back, -1. Its
     * front as it faces; for one held beside its track, down it, its up being the way the track runs upward.
     */
    private fun aheadAlongTheTrack(leg: Leg, at: Double, facesOnward: Boolean): Double = when {
        leg.mounting.isBeside -> if (leg.track.towardAt(at).y >= 0) -1.0 else 1.0
        facesOnward -> 1.0
        else -> -1.0
    }

    /** [ahead], counted as [CarBody.endsAhead] counts, as distances along the track from where a car is held, [onward] saying which way is ahead. */
    private fun alongTheTrack(ahead: ClosedFloatingPointRange<Double>, onward: Double): ClosedFloatingPointRange<Double> =
        if (onward > 0) ahead else -ahead.endInclusive..-ahead.start
}
