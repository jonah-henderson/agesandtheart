package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.WideBogeyBlock
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Held
import co.voik.agesandtheart.locomotion.track.Legs
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.Setting
import co.voik.agesandtheart.locomotion.track.SpanBetween
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Blocks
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
 * would.
 */
data class LegPlan(
    val gauge: Gauge,
    val rail: Direction,
    val besideFacing: Direction?,
    val worldRail: Direction,
    val worldAlong: Direction.Axis,
    val bogeys: Map<BlockPos, Direction?>,
    val isPlaced: Boolean,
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
class LineOfTheDock(private val chains: List<Chain>, private val network: TrackNetwork, private val box: BoundingBox) {
    private val anchors: Set<BlockPos> = chains.flatMap { it.anchors }.toSet()
    private val points: List<Vec3> by lazy(LazyThreadSafetyMode.PUBLICATION) { pointsOf(chains.map(network::trackOf), box, FOLLOWED_PAST_ITS_ENDS) }

    /** Points along every other line's track near enough [box] to hold a bogey in it. */
    private val pointsOfOthers: List<Vec3> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        val spans = chains.flatMapTo(HashSet()) { chain -> chain.anchors.zipWithNext { from, to -> SpanBetween.of(from, to) } }
        val middle = AABB.of(box).center
        fun isAnothers(link: Link) = link.gauge in Gauge.CAR_GAUGES && SpanBetween.of(link.from.anchor, link.to.anchor) !in spans
        fun mayComeNear(link: Link): Boolean {
            val span = network.pointOf(link.from.anchor).distanceTo(network.pointOf(link.to.anchor))
            return network.pointOf(link.from.anchor).distanceTo(middle) < 2 * span + AABB.of(box).size
        }
        pointsOf(network.links.filter { isAnothers(it) && mayComeNear(it) }.map { Track(network.pointsOf(it)) }, box, pastTheirEnds = 0.0)
    }

    /** Whether a bogey in [cell] stands on this line: in a cell its track runs through, or beside wide track's line. */
    fun holdsABogeyIn(cell: BlockPos): Boolean = isAlong(points, cell)

    private fun isAlong(points: List<Vec3>, cell: BlockPos): Boolean {
        val middle = Vec3.atCenterOf(cell)
        fun isBeside(point: Vec3) = abs(point.x - middle.x) <= BESIDE_ITS_LINE && abs(point.y - middle.y) <= BESIDE_ITS_LINE && abs(point.z - middle.z) <= BESIDE_ITS_LINE
        return points.any(::isBeside)
    }

    /**
     * Whether [position] is another line's, and never this line's car: an anchor of other track, whatever it carries, or a
     * bogey standing on other track. A bogey on no track is not: a car may carry one to turn to.
     */
    fun isAnotherLines(position: BlockPos, level: BlockGetter): Boolean {
        val isAnotherLinesAnchor = position in network.anchors && position !in anchors
        val isABogey = BogeyBlock.mountingOf(CarriedBlocks.stateAt(level, position)) != null
        return isAnotherLinesAnchor || (isABogey && !holdsABogeyIn(position) && isAlong(pointsOfOthers, position))
    }

    companion object {
        /** Whether car track on [network] runs through [cell], or beside it as wide track's line does. */
        fun isOnTrack(cell: BlockPos, network: TrackNetwork): Boolean {
            val nowhere = LineOfTheDock(emptyList(), network, BoundingBox(cell))
            return nowhere.isAlong(nowhere.pointsOfOthers, cell)
        }

        /** How far past either end of a leg's track its line is followed, where bogeys beyond a transfer may stand on it. */
        private const val FOLLOWED_PAST_ITS_ENDS = BuildingSide.REACH.toDouble()
        private const val FOLLOWED_EVERY = 0.25

        /** How far a bogey's middle may be from its line on any axis: within the cell it runs through, or beside wide track's. */
        private const val BESIDE_ITS_LINE = 0.75

        /** Points along [tracks] and [pastTheirEnds] on past them, every [FOLLOWED_EVERY] of a block, near enough [box] to hold a bogey in it. */
        private fun pointsOf(tracks: List<Track>, box: BoundingBox, pastTheirEnds: Double): List<Vec3> {
            val near = AABB.of(box).inflate(1.0)
            fun pointsAlong(track: Track): List<Vec3> {
                val reach = track.length + 2 * pastTheirEnds
                val count = ceil(reach / FOLLOWED_EVERY).toInt()
                return (0..count).map { track.pointAt(reach * it / count - pastTheirEnds) }
            }
            return tracks.flatMap(::pointsAlong).filter(near::contains)
        }
    }
}

/**
 * A car as it would be made at [dock]: standing square there as [squared] says, built on [side] of the dock's track, its
 * bogeys looked for within [reach]; held on the dock's track, the leg of [legsThrough] it starts from, as [dockLeg] says, on
 * [line]; facing onward along the dock's track where [facesOnward], and otherwise back along it. [bogeysWanted] works out
 * the bogeys it lacks for the rest of the network.
 */
class DockPlan(
    val dock: BlockPos,
    val squared: Squared,
    val reach: BoundingBox,
    val side: Direction,
    val trackAxis: Direction.Axis,
    val legsThrough: Legs,
    val dockLeg: LegPlan,
    val hasABogey: Boolean,
    val line: LineOfTheDock,
    val facesOnward: Boolean,
    val facing: Direction,
    bogeysWanted: () -> List<LegPlan>,
) {
    /** The bogeys still to be put in place, once one is on the dock's own track, everywhere each would do: that one goes where the player puts it. */
    val ghosts: List<LegPlan> by lazy(LazyThreadSafetyMode.PUBLICATION) {
        when {
            dockLeg.isPlaced -> bogeysWanted()
            else -> emptyList()
        }
    }
}

/**
 * How a car made at a dock would be held: by bogeys on the dock's track on the side the car is built on; and what bogeys it
 * lacks to go on from there, as [BogeysWanted] finds them.
 */
object DockPlans {
    /** How far along the track either side of the dock its way is read, in blocks; and how far off square it may run. */
    private const val LOOKED_ALONG = 0.05
    private const val TURNED_OFF = 1.0e-3
    private const val HALF_A_BLOCK = 0.5

    /** How far out from its bogey a car not yet detected is taken to be, on the side it is built on; and how near its other bogeys are. */
    private const val STANDS_OUT = 2
    private const val BOGEYS_WITHIN = 8.0

    /**
     * The plan for a car at [dock], built on [onSide] of the track where given, or else on the side the bogey on that
     * track nearest the dock holds a car on, of the blocks [carCells] where it has been
     * detected, facing the way along the track nearer [facing] where given and otherwise onward, or the other way where
     * [isFlipped]; or null where no track runs square through it. A car on upright track faces its platform.
     */
    fun of(
        dock: BlockPos,
        network: TrackNetwork,
        level: BlockGetter,
        onSide: Direction? = null,
        carCells: Set<BlockPos> = emptySet(),
        facing: Vec3? = null,
        isFlipped: Boolean = false,
        bogeyFor: (Gauge) -> BogeyBlock? = { LocomotionContent.bogeyFor(it) },
    ): DockPlan? {
        val legs = network.legsThrough(dock) ?: return null
        val chain = legs.chains[legs.startedFrom]
        val track = network.trackOf(chain)
        val dockAt = network.distanceAlong(chain, track, dock) ?: return null
        val onward = track.pointAt(dockAt + LOOKED_ALONG).subtract(track.pointAt(dockAt - LOOKED_ALONG)).normalize()
        val runs = Direction.getApproximateNearest(onward)
        if (onward.dot(runs.unitVec3) < 1 - TURNED_OFF) return null
        val platform = SettableAnchorBlock.exitSideOf(level.getBlockState(dock))
        val reach = BuildingSide.reachAbout(dock)
        val line = LineOfTheDock(legs.chains, network, reach)
        val bogeysAbout = bogeysIn(reach, level)
        val placed = bogeysAbout.filterKeys(line::holdsABogeyIn)

        /** The side of the dock's track that a bogey, standing as [state], holds a car on; null for one of other track. */
        fun sideHeldOn(state: BlockState): Direction? =
            state.getValue(BogeyBlock.RAIL).opposite.takeIf { (state.block as? BogeyBlock)?.gauge == chain.gauge && BuildingSide.mayLie(it, runs.axis) }
        val sideOfTheNearest = placed.entries.sortedBy { it.key.distSqr(dock) }.firstNotNullOfOrNull { sideHeldOn(it.value) }
        val side = onSide?.takeIf { BuildingSide.mayLie(it, runs.axis) } ?: sideOfTheNearest ?: BuildingSide.beforeAnyBogey(runs.axis, platform)
        val facesOnwardUnflipped = facing == null || facing.dot(onward) >= 0
        val facesOnward = runs.axis.isVertical || facesOnwardUnflipped != isFlipped
        val carFacing = when {
            runs.axis.isVertical -> platform ?: side
            facesOnward -> runs
            else -> runs.opposite
        }
        val squared = Squared(dock, Squared.rotationFacing(carFacing))
        val standing = placed.filterValues { sideHeldOn(it) == side }.mapValues { (_, state) -> state.getOptionalValue(PARTNER).orElse(null) }
        val whereOneGoes = cellsAround(track.pointAt(dockAt), thirdAxis(runs.axis, side.axis), chain.gauge)
        val besideFacing = carFacing.takeIf { runs.axis.isVertical }
        val dockLeg = LegPlan(
            chain.gauge, squared.inTheCar(side.opposite), besideFacing, side.opposite, runs.axis,
            standing.ifEmpty { whereOneGoes }, isPlaced = standing.isNotEmpty(),
        )

        fun bogeysWanted(): List<LegPlan> {
            fun mayBeTheCars(cell: BlockPos) = if (carCells.isEmpty()) {
                !line.isAnotherLines(cell, level) && placed.keys.any { it.closerThan(cell, BOGEYS_WITHIN) }
            } else {
                Direction.entries.any { cell.relative(it) in carCells } && !line.isAnotherLines(cell, level)
            }
            val blocks = carCells.associateWith { CarriedBlocks.stateAt(level, it) }.filterValues { !it.isAir } + bogeysAbout.filterKeys(::mayBeTheCars)
            val nominal = dockLeg.bogeys.keys.first().relative(side, STANDS_OUT)
            val cabin = if (carCells.isEmpty()) mapOf(nominal to Blocks.STONE.defaultBlockState()) else emptyMap()
            val body = CarBody((cabin + blocks).entries.associate { (cell, state) -> squared.cellOf(cell) to squared.inTheCar(state) })
            val settings = BogeysWanted.settingsAt(dock, chain, network, Held(dockLeg.mounting, besideFacing), facesOnward)
            return bogeysWantedBy(body, BogeysWanted(network, bogeyFor), settings, squared, level)
        }
        return DockPlan(dock, squared, reach, side, runs.axis, legs, dockLeg, placed.isNotEmpty(), line, facesOnward, carFacing, ::bogeysWanted)
    }

    /**
     * The bogeys [wanted] says a car of [body] lacks, those put where one was wanted since it was detected counted as its own,
     * as they would stand in [level] where [squared] puts it.
     */
    private fun bogeysWantedBy(body: CarBody, wanted: BogeysWanted, settings: List<Setting>, squared: Squared, level: BlockGetter): List<LegPlan> {
        fun isThere(place: BogeyPlace) = place.cells.keys.all { cell ->
            BogeyBlock.mountingOf(squared.inTheCar(CarriedBlocks.stateAt(level, squared.worldOf(cell)))) == place.mounting
        }
        tailrec fun lackedBy(body: CarBody): List<BogeyPlace> {
            val places = wanted.by(body, settings)
            val fitted = places.filter(::isThere).filter { place -> place.cells.keys.any { it !in body.blocks } }
                .fold(body) { sofar, place -> wanted.withBogeyAt(place, sofar) ?: sofar }
            return if (fitted === body) places else lackedBy(fitted)
        }
        return lackedBy(body).map { place ->
            val cells = place.cells.entries.associate { (cell, partner) -> squared.worldOf(cell) to partner?.let(squared::inTheWorld) }
            val along = squared.inTheWorld(Direction.get(Direction.AxisDirection.NEGATIVE, place.mounting.trackAxis)).axis
            LegPlan(place.mounting.gauge, place.mounting.rail, null, squared.inTheWorld(place.mounting.rail), along, cells, isPlaced = false)
        }
    }

    private val PARTNER = WideBogeyBlock.PARTNER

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

    /** The axis that is neither [first] nor [second]. */
    fun thirdAxis(first: Direction.Axis, second: Direction.Axis): Direction.Axis =
        Direction.Axis.entries.first { it != first && it != second }
}
