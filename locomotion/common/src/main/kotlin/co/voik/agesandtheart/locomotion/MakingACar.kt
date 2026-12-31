package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.body.GroundAtDocks
import co.voik.agesandtheart.locomotion.body.PlatformPlates
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.StandingCar
import co.voik.agesandtheart.locomotion.body.StandingCars
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.Held
import co.voik.agesandtheart.locomotion.track.Legs
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.state.BlockState
import java.util.Objects

/**
 * A car made at a dock squared to the world, from its screen, in two steps: detected, everything joined to the bogeys on the
 * dock's line that is not its scenery nor another line's; then made, exactly what was detected becoming a car on the line through
 * the dock, standing there as blocks. Made again where the car stands, it replaces the car's body, facing the way that car faces.
 */
object MakingACar {
    /** How far the car's held point may be from the track, and still count. */
    private const val OFF_THE_TRACK = 0.02

    /**
     * What detecting found at a dock: the blocks the car would be, in the world; what is wrong with it; and, where nothing is,
     * all making needs.
     */
    class Detection internal constructor(
        val blocks: Set<BlockPos>,
        val problems: List<CarsAsBlocks.Refused>,
        internal val ready: Ready? = null,
        val facing: Direction? = null,
    ) {
        /** What a client is told of it, so that making can be refused where the car or the way it faces has changed since. */
        val stamp: Int get() = Objects.hash(blocks, facing)
    }

    internal class Ready(val plan: DockPlan, val found: CarsAsBlocks.Found, val along: Double, val replacing: RailLine?)

    /**
     * The car built at [dock], as it would be made: its blocks, what is wrong with it, and the way it faces, as the car standing
     * there does or else onward along the dock's track, or the other way where [isFlipped].
     */
    fun detect(dock: BlockPos, level: ServerLevel, isFlipped: Boolean = false): Detection {
        val network = Tracks.of(level).network
        val legs = network.legsThrough(dock) ?: return refused("no_track")
        val lines = RailLines.of(level)
        val replacing = lines.all.firstOrNull { isStandingAt(it, dock, level) }
        val time = level.gameTime.toDouble()
        fun isGoingThrough(line: RailLine) = !line.isAtRest(time) && line.runsThrough(dock)
        if (lines.all.any(::isGoingThrough)) return refused("car_going_through")
        val replacingFacing = replacing?.poseAt(time)?.facing
        val plan = DockPlans.of(dock, network, level, facing = replacingFacing, isFlipped = isFlipped) ?: return refused("track_not_square")
        fun facingTheWayPlanned(blocks: Set<BlockPos>, problems: List<CarsAsBlocks.Refused>, ready: Ready? = null) = Detection(blocks, problems, ready, plan.facing)
        val squared = plan.squared
        val ownCells = replacing?.let { line -> lines.bodyOf(line, level).blocks.keys.map(squared::worldOf).toSet() }.orEmpty()
        val otherCars = lines.cellsStandingAsBlocks(level, except = replacing?.id)
        val scenery = sceneryAt(plan, level)
        fun isAnotherLines(position: BlockPos) = plan.line.isAnotherLines(position, level)
        val detected = CarsAsBlocks.detect(squared, plan.reach, scenery, ownCells, otherCars, level, ::isAnotherLines, plan.line::holdsABogeyIn)
        val dockLeg = plan.dockLeg
        val planProblems = buildList {
            if (!dockLeg.isPlaced) add(CarsAsBlocks.Refused("no_bogey_for", gauge = dockLeg.gauge))
        }
        val found = detected.found ?: return facingTheWayPlanned(detected.blocks, detected.problems + planProblems)
        if (planProblems.isNotEmpty()) return facingTheWayPlanned(detected.blocks, planProblems)
        val body = found.body
        val reachesTheDock = body.blocks.keys.any { it.get(dockLeg.mounting.trackAxis) == squared.cellOf(dock).get(dockLeg.mounting.trackAxis) }
        val itsPlates = body.stopPlates.map(squared::worldOf)
        val isAtItsPlatform = !reachesTheDock && itsPlates.isNotEmpty() &&
            PlatformPlates.linesUp(itsPlates, PlatformPlates.of(level).at(dock, level) - found.blocks, dockLeg.worldAlong)
        if (!reachesTheDock && !isAtItsPlatform && replacing == null) return facingTheWayPlanned(detected.blocks, listOf(CarsAsBlocks.Refused("not_at_the_dock")))
        val holding = body.holdingFor(dockLeg.mounting) ?: return facingTheWayPlanned(detected.blocks, listOf(CarsAsBlocks.Refused("no_bogey_for", gauge = dockLeg.gauge)))
        val chain = legs.chains[legs.startedFrom]
        val track = network.trackOf(chain)
        val dockAt = network.distanceAlong(chain, track, dock) ?: return refused("no_track")
        val onward = track.towardAt(dockAt)
        val heldAt = squared.inTheWorld(body.floorMiddle.subtract(holding.floor))
        val fromTheDock = heldAt.subtract(track.pointAt(dockAt))
        val along = fromTheDock.dot(onward)
        val isOnTheTrack = fromTheDock.subtract(onward.scale(along)).length() < OFF_THE_TRACK
        if (!isOnTheTrack) return facingTheWayPlanned(detected.blocks, listOf(CarsAsBlocks.Refused("bogeys_off_the_track")))
        val pose = CarPose.of(track, holding, CarState(facesOnward = plan.facesOnward, standingAt = dockAt + along), level.gameTime.toDouble(), besideFacing = dockLeg.besideFacing)
        if (Squared.of(pose, body) != squared) return facingTheWayPlanned(detected.blocks, listOf(CarsAsBlocks.Refused("not_square")))
        return facingTheWayPlanned(detected.blocks, emptyList(), Ready(plan, found, along, replacing))
    }

    /**
     * How a car of [body] is held on each leg it starts with beyond the dock's own, back along the line and onward, each from
     * the dock out: those it can cross to as it stands. One it would turn to take is found when it goes there.
     */
    private fun heldBeyondTheDock(plan: DockPlan, body: CarBody, network: TrackNetwork): Pair<List<Held>, List<Held>> {
        val rider = LineRoutes.riderOf(body)
        fun heldAlong(going: List<Chain>, facesTheWayItGoes: Boolean): List<Held> {
            val held = mutableListOf(Held(plan.dockLeg.mounting, plan.dockLeg.besideFacing))
            for ((chain, next) in going.zipWithNext()) {
                val beyond = rider.heldAcross(network.trackOf(chain), held.last(), facesTheWayItGoes, network.trackOf(next), next.gauge)
                held += beyond?.takeIf { it.turn == null }?.held ?: break
            }
            return held.drop(1)
        }
        val chains = plan.legsThrough.chains
        val dockLeg = plan.legsThrough.startedFrom
        val back = chains.take(dockLeg + 1).reversed().map { it.copy(anchors = it.anchors.reversed()) }
        return heldAlong(back, !plan.facesOnward) to heldAlong(chains.drop(dockLeg), plan.facesOnward)
    }

    /**
     * Makes the car built at [dock] a car, where it is as was detected, its [stamp] the same; or else says what it is now,
     * changed since or with something wrong, to be looked over again.
     */
    fun make(dock: BlockPos, stamp: Int, level: ServerLevel, isFlipped: Boolean = false): Detection? {
        val detection = detect(dock, level, isFlipped)
        val ready = detection.ready
        if (ready == null || detection.stamp != stamp) return detection
        val lines = RailLines.of(level)
        val replacing = ready.replacing
        if (replacing != null) {
            StandingCars.of(level).forget(replacing.id)
            lines.remove(replacing.id)
        }
        val plan = ready.plan
        val network = Tracks.of(level).network
        val (back, onward) = heldBeyondTheDock(plan, ready.found.body, network)
        val held = back.reversed() + Held(plan.dockLeg.mounting, plan.dockLeg.besideFacing) + onward
        val first = plan.legsThrough.startedFrom - back.size
        val legs = Legs(plan.legsThrough.chains.subList(first, first + held.size), back.size)
        val pace = replacing?.pace ?: Pace.SMOOTH
        val line = lines.place(
            legs, network, held.map { it.mounting }, dock, pace, ready.found.body, level, ready.along, ready.found.panels, held.map { it.besideFacing }, plan.facesOnward,
            isMadeOnAShaft = plan.dockLeg.mounting.isBeside,
        )
            ?: return refused("no_track")
        if (replacing != null) lines.takeOverSettings(line.id, replacing, level)
        StandingCars.of(level).keep(StandingCar(line.id, plan.squared))
        return null
    }

    /**
     * Takes everything about [dock] as it stands now for its scenery, every car standing as blocks excepted; or says why not: a
     * bogey on its line that is no such car's, round which a car is being built that would be taken for scenery too. Another
     * line's bogeys are never this dock's car's, scenery or not. Optional: with nothing marked, a car is what its bogeys join.
     */
    fun markScenery(dock: BlockPos, level: ServerLevel): CarsAsBlocks.Refused? {
        val carCells = RailLines.of(level).cellsStandingAsBlocks(level)
        val reach = BuildingSide.reachAbout(dock)
        val line = DockPlans.of(dock, Tracks.of(level).network, level)?.line
        fun isABogeyOfItsLine(position: BlockPos): Boolean {
            val isABogey = CarriedBlocks.stateAt(level, position).block is BogeyBlock
            return isABogey && line?.holdsABogeyIn(position) == true
        }
        val strayBogey = BlockPos.betweenClosed(reach.minX(), reach.minY(), reach.minZ(), reach.maxX(), reach.maxY(), reach.maxZ())
            .firstOrNull { it !in carCells && isABogeyOfItsLine(it) }
        if (strayBogey != null) return CarsAsBlocks.Refused("scenery_has_a_bogey", strayBogey.immutable())
        GroundAtDocks.of(level).remember(dock, level, except = carCells)
        return null
    }

    /**
     * What is scenery at the dock of [plan], and so never its car's: nothing where a bogey on its line stood there as it was
     * remembered, as where a dock is placed by a car already built, which would be scenery with it.
     */
    private fun sceneryAt(plan: DockPlan, level: ServerLevel): Map<BlockPos, BlockState> {
        val remembered = GroundAtDocks.of(level)[plan.dock]?.heldWithin(plan.reach).orEmpty()
        val holdsACar = remembered.any { (position, state) -> state.block is BogeyBlock && plan.line.holdsABogeyIn(position) }
        return if (holdsACar) emptyMap() else remembered
    }

    /** The blocks about [dock] that stand there as its scenery now, and so are never its car's. */
    fun sceneryStandingAt(dock: BlockPos, level: ServerLevel): Set<BlockPos> {
        val plan = DockPlans.of(dock, Tracks.of(level).network, level) ?: return emptySet()
        val carCells = RailLines.of(level).cellsStandingAsBlocks(level)
        fun isStillThere(position: BlockPos, state: BlockState) =
            CarsAsBlocks.isSomething(state) && level.isLoaded(position) && CarriedBlocks.carsStateAt(level, position) == state
        return sceneryAt(plan, level).filter { (position, state) -> position !in carCells && isStillThere(position, state) }.keys
    }

    /** Whether the car on [line] stands as blocks at [dock]. */
    private fun isStandingAt(line: RailLine, dock: BlockPos, level: ServerLevel): Boolean =
        StandingCars.of(level)[line.id] != null && RailLines.of(level).dockStoodAt(line, level) == dock

    private fun refused(reason: String) = Detection(emptySet(), listOf(CarsAsBlocks.Refused(reason)))
}
