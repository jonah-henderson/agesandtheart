package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Legs
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil

/**
 * Where the bogeys of a car made at a dock go for one leg of its line: the [gauge] of the leg's track, the way its line lies
 * from them in the car ([rail]), and the way the car faces where they hold it beside the track. [bogeys] are where they
 * stand on the line, each with the side its partner is on where it is wide; or, where none stands there yet, where one
 * should, drawn as a ghost. A leg whose track would run across the car can have none.
 */
data class LegPlan(
    val gauge: Gauge,
    val rail: Direction,
    val besideFacing: Direction?,
    val worldRail: Direction,
    val worldAlong: Direction.Axis,
    val bogeys: Map<BlockPos, Direction?>,
    val isPlaced: Boolean,
    val isPossible: Boolean = true,
) {
    val mounting: Mounting get() = Mounting(gauge, rail)

    /** The bogeys a ghost would be, of [block]'s kind, where they would stand. */
    fun ghostOf(block: BogeyBlock): Map<BlockPos, BlockState> =
        bogeys.mapValues { (_, partner) -> block.mountedState(worldRail, worldAlong, partner) }
}

/**
 * The line through a dock, as far as its reach [box] goes: the anchors of every leg, and their [tracks]. A car made
 * there is held on this line alone, so anything another line holds is never part of it.
 */
class LineOfTheDock(private val tracks: List<Track>, private val anchors: Set<BlockPos>, private val box: BoundingBox) {
    private val points: List<Vec3> by lazy(LazyThreadSafetyMode.PUBLICATION) { pointsOf(tracks, box) }

    /** Whether a bogey in [cell] stands on this line: in a cell its track runs through, or beside wide track's line. */
    fun holdsABogeyIn(cell: BlockPos): Boolean {
        val middle = Vec3.atCenterOf(cell)
        fun isBeside(point: Vec3) = abs(point.x - middle.x) <= BESIDE_ITS_LINE && abs(point.y - middle.y) <= BESIDE_ITS_LINE && abs(point.z - middle.z) <= BESIDE_ITS_LINE
        return points.any(::isBeside)
    }

    /**
     * Whether [position] is another line's, and never this line's car: an anchor of other track, whatever it carries, or a
     * bogey standing on other track.
     */
    fun isAnotherLines(position: BlockPos, network: TrackNetwork, level: BlockGetter): Boolean {
        val isAnotherLinesAnchor = position in network.anchors && position !in anchors
        val isABogey = BogeyBlock.mountingOf(CarriedBlocks.stateAt(level, position)) != null
        return isAnotherLinesAnchor || (isABogey && !holdsABogeyIn(position))
    }

    private companion object {
        /** How far past either end of a leg's track its line is followed, where bogeys beyond a transfer may stand on it. */
        const val FOLLOWED_PAST_ITS_ENDS = BuildingSide.REACH.toDouble()
        const val FOLLOWED_EVERY = 0.25

        /** How far a bogey's middle may be from its line on any axis: within the cell it runs through, or beside wide track's. */
        const val BESIDE_ITS_LINE = 0.75

        /** Points along [tracks] and on past their ends, every [FOLLOWED_EVERY] of a block, near enough [box] to hold a bogey in it. */
        fun pointsOf(tracks: List<Track>, box: BoundingBox): List<Vec3> {
            val near = AABB.of(box).inflate(1.0)
            fun pointsAlong(track: Track): List<Vec3> {
                val reach = track.length + 2 * FOLLOWED_PAST_ITS_ENDS
                val count = ceil(reach / FOLLOWED_EVERY).toInt()
                return (0..count).map { track.pointAt(reach * it / count - FOLLOWED_PAST_ITS_ENDS) }
            }
            return tracks.flatMap(::pointsAlong).filter(near::contains)
        }
    }
}

/**
 * A car as it would be made at [dock]: standing square there as [squared] says, built on [side] of the dock's track, its
 * bogeys looked for within [reach]; held on each leg of its line as [legs] says, the dock's own first among [legsThrough]'s,
 * on [line]; facing onward along the dock's track where [facesOnward], and otherwise back along it.
 */
class DockPlan(
    val dock: BlockPos,
    val squared: Squared,
    val reach: BoundingBox,
    val side: Direction,
    val trackAxis: Direction.Axis,
    val legsThrough: Legs,
    val legs: List<LegPlan>,
    val hasABogey: Boolean,
    val line: LineOfTheDock,
    val facesOnward: Boolean = true,
    val facing: Direction = Direction.NORTH,
) {
    val dockLeg: LegPlan get() = legs[legsThrough.startedFrom]

    /** The legs whose bogeys are still to be put in place, once one is: the first goes on the track where the player puts it. */
    val ghosts: List<LegPlan> get() = if (hasABogey) legs.filter { !it.isPlaced && it.isPossible } else emptyList()
}

/**
 * How a car made at a dock would be held: by bogeys on the dock's track on the side the car is built on, and on every leg
 * beyond a transfer by bogeys beside that leg's line as it runs past the car standing at the transfer, within the car as
 * detected where it has been, on the side of the line the car's middle is.
 */
object DockPlans {
    /** How far along the track either side of the dock its way is read, in blocks; and how far off square it may run. */
    private const val LOOKED_ALONG = 0.05
    private const val TURNED_OFF = 1.0e-3
    private const val HALF_A_BLOCK = 0.5

    /** How far out from its bogeys a car not yet detected is taken to have its middle, on the side it is built on. */
    private const val MIDDLE_STANDS_OUT = 2.0

    /**
     * The plan for a car at [dock], built on [onSide] of the track where given, its bogeys beyond a transfer within [carCells]
     * where it has been detected, facing the way along the track nearer [facing] where given and otherwise onward, or the
     * other way where [isFlipped]; or null where no track runs square through it. A car on upright track faces its platform.
     */
    fun of(
        dock: BlockPos,
        network: TrackNetwork,
        level: BlockGetter,
        onSide: Direction? = null,
        carCells: Set<BlockPos> = emptySet(),
        facing: Vec3? = null,
        isFlipped: Boolean = false,
    ): DockPlan? {
        val legs = network.legsThrough(dock) ?: return null
        val chain = legs.chains[legs.startedFrom]
        val track = network.trackOf(chain)
        val dockAt = network.distanceAlong(chain, track, dock) ?: return null
        val onward = track.pointAt(dockAt + LOOKED_ALONG).subtract(track.pointAt(dockAt - LOOKED_ALONG)).normalize()
        val runs = Direction.getApproximateNearest(onward)
        if (onward.dot(runs.unitVec3) < 1 - TURNED_OFF) return null
        val platform = DockBlock.exitSideOf(level.getBlockState(dock))
        val kept = network.stopAt(dock).building
        val building = if (onSide != null && BuildingSide.mayLie(onSide, runs.axis)) BuildingSide(onSide) else kept
        val side = building.sideAbout(runs.axis, platform)
        val facesOnwardUnflipped = facing == null || facing.dot(onward) >= 0
        val facesOnward = runs.axis.isVertical || facesOnwardUnflipped != isFlipped
        val carFacing = when {
            runs.axis.isVertical -> platform ?: side
            facesOnward -> runs
            else -> runs.opposite
        }
        val squared = Squared(dock, Squared.rotationFacing(carFacing))
        val reach = BuildingSide.reachAbout(dock)
        val line = LineOfTheDock(legs.chains.map(network::trackOf), legs.chains.flatMap { it.anchors }.toSet(), reach)
        val placed = bogeysIn(reach, level).filterKeys(line::holdsABogeyIn)
        val plans = arrayOfNulls<Planned>(legs.chains.size)

        val dockRail = side.opposite
        val dockCells = cellsAround(track.pointAt(dockAt), thirdAxis(runs.axis, side.axis), chain.gauge)
        val dockPlanned = planned(chain.gauge, dockRail, runs.axis, dockCells, carFacing.takeIf { runs.axis.isVertical }, placed, squared, track)
        plans[legs.startedFrom] = dockPlanned
        val cellBox = BoundingBox.encapsulatingPositions(carCells.map(squared::cellOf)).orElse(null)
        val carMiddle = cellBox?.let(::middleOf) ?: dockPlanned.heldAt.add(squared.inTheCar(side).unitVec3.scale(MIDDLE_STANDS_OUT))

        fun across(index: Int, neighbour: Int) {
            val from = plans[neighbour] ?: return
            val reached = network.trackOf(legs.chains[index])
            val gauge = legs.chains[index].gauge
            val beyond = bogeysBeyond(from.track, from.holding, from.heldAt, from.plan.besideFacing, index > neighbour, reached, gauge, cellBox, carMiddle, facesOnward)
            if (beyond == null) {
                plans[index] = impossible(gauge, reached)
                return
            }
            val worldCells = beyond.cells.entries.associate { (cell, partner) -> squared.worldOf(cell) to partner?.let(squared::inTheWorld) }
            plans[index] = planned(gauge, squared.inTheWorld(beyond.rail), squared.inTheWorld(along(beyond.runs)).axis, worldCells, beyond.facing, placed, squared, reached)
        }
        for (index in legs.startedFrom + 1..legs.chains.lastIndex) across(index, index - 1)
        for (index in legs.startedFrom - 1 downTo 0) across(index, index + 1)

        val legPlans = plans.map { requireNotNull(it) { "every leg is planned from the one beside it" }.plan }
        return DockPlan(dock, squared, reach, side, runs.axis, legs, legPlans, placed.isNotEmpty(), line, facesOnward, carFacing)
    }

    /**
     * Where bogeys for a leg beyond a transfer go in a car, in its cells: [cells], each with the side its partner is on; the
     * way the leg's line lies from them ([rail]); the axis it runs along in the car ([runs]); and the way the car faces where
     * they hold it beside the track, where they do.
     */
    class Beyond(val cells: Map<BlockPos, Direction?>, val rail: Direction, val runs: Direction.Axis, val facing: Direction?)

    /**
     * Where bogeys of [gauge] go in a car held on [fromTrack] as [fromHolding] says, from [fromHeldAt] in its cells, facing
     * [fromBesideFacing] where it is held beside it, to hold it on [reached] across the transfer at the end of [fromTrack], its
     * far end where [isAfter]: beside that line where it runs past the car standing at the transfer, within [cellBox] where it
     * is given and otherwise where the line meets the transfer, on the side of the line [boxMiddle] is, the car facing onward
     * along [fromTrack] where [facesOnward]. Null where the line would run across the car.
     */
    fun bogeysBeyond(
        fromTrack: Track,
        fromHolding: Holding,
        fromHeldAt: Vec3,
        fromBesideFacing: Direction?,
        isAfter: Boolean,
        reached: Track,
        gauge: Gauge,
        cellBox: BoundingBox?,
        boxMiddle: Vec3,
        facesOnward: Boolean = true,
    ): Beyond? {
        val transferAt = if (isAfter) fromTrack.length else 0.0
        val pose = CarPose.of(fromTrack, fromHolding, CarState(standingAt = transferAt, facesOnward = facesOnward), 0.0, besideFacing = fromBesideFacing)
        val meetsAt = if (isAfter) 0.0 else reached.length
        fun inTheCar(world: Vec3) = pose.turnedBack(world.subtract(pose.heldAt)).add(fromHeldAt)
        val lineInTheCar = inTheCar(reached.pointAt(meetsAt))
        val runsInTheCar = Direction.getApproximateNearest(pose.turnedBack(reached.towardAt(meetsAt))).axis
        if (runsInTheCar == Direction.Axis.X) return null
        val sides = if (runsInTheCar.isVertical) Direction.Plane.HORIZONTAL.toList() else listOf(Direction.UP, Direction.DOWN)
        val alongTheLine = lineInTheCar.get(runsInTheCar)
        val withinTheBox = cellBox?.let { alongTheLine.coerceIn(lowestOf(it, runsInTheCar) + HALF_A_BLOCK, highestOf(it, runsInTheCar) + HALF_A_BLOCK) } ?: alongTheLine
        val nearestTheBox = lineInTheCar.with(runsInTheCar, withinTheBox)
        val rail = sides.maxBy { it.unitVec3.dot(nearestTheBox.subtract(boxMiddle)) }
        val cells = cellsAround(nearestTheBox, thirdAxis(runsInTheCar, rail.axis), gauge)
        val facing = Direction.getApproximateNearest(pose.facing.x, 0.0, pose.facing.z).takeIf { runsInTheCar.isVertical }
        return Beyond(cells, rail, runsInTheCar, facing)
    }

    /** A leg planned, with how the car would be held on it, and where, in its cells. */
    private data class Planned(val plan: LegPlan, val track: Track, val holding: Holding, val heldAt: Vec3)

    /**
     * The plan for a leg of [gauge] laid as [track], its line toward [worldRail] from its bogeys and running along [worldAlong]:
     * the bogeys of that kind [placed] on the line where there are any, and otherwise [ghostCells], a cell of the world each.
     */
    private fun planned(
        gauge: Gauge,
        worldRail: Direction,
        worldAlong: Direction.Axis,
        ghostCells: Map<BlockPos, Direction?>,
        besideFacing: Direction?,
        placed: Map<BlockPos, BlockState>,
        squared: Squared,
        track: Track,
    ): Planned {
        fun isOfThisLeg(state: BlockState): Boolean {
            val bogey = state.block as? BogeyBlock ?: return false
            return bogey.gauge == gauge && state.getValue(BogeyBlock.RAIL) == worldRail
        }
        val standing = placed.filterValues(::isOfThisLeg)
        val bogeys = if (standing.isEmpty()) ghostCells else standing.mapValues { (_, state) -> state.getOptionalValue(PARTNER).orElse(null) }
        val rail = squared.inTheCar(worldRail)
        val plan = LegPlan(gauge, rail, besideFacing, worldRail, worldAlong, bogeys, isPlaced = standing.isNotEmpty())
        val cells = bogeys.keys.map(squared::cellOf)
        val heldAt = CarBody.heldAt(cells, plan.mounting)
        return Planned(plan, track, Holding(plan.mounting, heldAt.reverse(), CarBody.reachOf(cells, plan.mounting)), heldAt)
    }

    private val PARTNER = co.voik.agesandtheart.locomotion.body.WideBogeyBlock.PARTNER

    private fun impossible(gauge: Gauge, track: Track): Planned {
        val plan = LegPlan(gauge, Direction.DOWN, null, Direction.DOWN, Direction.Axis.Z, emptyMap(), isPlaced = false, isPossible = false)
        return Planned(plan, track, Holding(plan.mounting, Vec3.ZERO, HALF_A_BLOCK), Vec3.ZERO)
    }

    /** Every bogey put on track within [box]. */
    private fun bogeysIn(box: BoundingBox, level: BlockGetter): Map<BlockPos, BlockState> =
        BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ())
            .map(BlockPos::immutable)
            .associateWith { CarriedBlocks.stateAt(level, it) }
            .filterValues { BogeyBlock.mountingOf(it) != null }

    /**
     * The cells bogeys of [gauge] go in about [point], each with the side its partner is on: the one it is in, or for wide
     * track, whose line runs along an edge, the two either side of it [across].
     */
    fun cellsAround(point: Vec3, across: Direction.Axis, gauge: Gauge): Map<BlockPos, Direction?> {
        if (gauge != Gauge.WIDE) return mapOf(BlockPos.containing(point) to null)
        val toward = Direction.get(Direction.AxisDirection.POSITIVE, across)
        val step = toward.unitVec3.scale(HALF_A_BLOCK)
        return mapOf(BlockPos.containing(point.subtract(step)) to toward, BlockPos.containing(point.add(step)) to toward.opposite)
    }

    private fun middleOf(box: BoundingBox): Vec3 =
        Vec3((box.minX() + box.maxX() + 1) / 2.0, (box.minY() + box.maxY() + 1) / 2.0, (box.minZ() + box.maxZ() + 1) / 2.0)

    private fun lowestOf(box: BoundingBox, axis: Direction.Axis): Int = axis.choose(box.minX(), box.minY(), box.minZ())
    private fun highestOf(box: BoundingBox, axis: Direction.Axis): Int = axis.choose(box.maxX(), box.maxY(), box.maxZ())

    /** The axis that is neither [first] nor [second]. */
    fun thirdAxis(first: Direction.Axis, second: Direction.Axis): Direction.Axis =
        Direction.Axis.entries.first { it != first && it != second }

    fun along(axis: Direction.Axis): Direction = Direction.get(Direction.AxisDirection.NEGATIVE, axis)
}
