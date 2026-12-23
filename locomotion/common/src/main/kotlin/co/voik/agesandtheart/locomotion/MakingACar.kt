package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.body.GroundAtDocks
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.StandingCar
import co.voik.agesandtheart.locomotion.body.StandingCars
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.track.Legs
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import java.util.Objects

/**
 * A car made at a dock squared to the world, from its screen, in two steps: detected, everything joined to the bogeys on the
 * dock's line that is not its scenery nor another line's; then made, exactly what was detected becoming a car on the line through
 * the dock, standing there as blocks. It needs a bogey for every leg of the line, where [DockPlans] says. Made again where
 * the car stands, it replaces the car's body, facing the way that car faces.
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
        val scenery = GroundAtDocks.of(level)[dock]?.heldWithin(plan.reach).orEmpty()
        fun isAnotherLines(position: BlockPos) = plan.line.isAnotherLines(position, network, level)
        val detected = CarsAsBlocks.detect(squared, plan.reach, scenery, ownCells, otherCars, level, ::isAnotherLines)
        val dockLeg = plan.dockLeg
        val planProblems = buildList {
            if (!dockLeg.isPossible) add(CarsAsBlocks.Refused("track_across_the_car"))
            if (dockLeg.isPossible && !dockLeg.isPlaced) add(CarsAsBlocks.Refused("no_bogey_for", gauge = dockLeg.gauge))
        }
        val found = detected.found ?: return facingTheWayPlanned(detected.blocks, detected.problems + planProblems)
        if (planProblems.isNotEmpty()) return facingTheWayPlanned(detected.blocks, planProblems)
        val body = found.body
        val plates = body.stopPlates
        if (plates.size > 1) return facingTheWayPlanned(detected.blocks, plates.map { CarsAsBlocks.Refused("two_stop_plates", squared.worldOf(it)) })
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
     * Which of [plan]'s legs a car built of [body] starts on: the dock's own, and those joined to it across transfers it has
     * bogeys for, as far as it has them.
     */
    private fun mountedLegs(plan: DockPlan, body: CarBody): IntRange {
        fun isMounted(index: Int) = plan.legs[index].isPossible && body.holdingFor(plan.legs[index].mounting) != null
        val dockLeg = plan.legsThrough.startedFrom
        val first = (dockLeg downTo 0).takeWhile(::isMounted).lastOrNull() ?: dockLeg
        val last = (dockLeg..plan.legs.lastIndex).takeWhile(::isMounted).lastOrNull() ?: dockLeg
        return first..last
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
        val mounted = mountedLegs(plan, ready.found.body)
        val legs = Legs(mounted.map { plan.legsThrough.chains[it] }, plan.legsThrough.startedFrom - mounted.first)
        val pace = replacing?.pace ?: Pace.SMOOTH
        val besideFacings = mounted.map { plan.legs[it].besideFacing }
        val mountings = mounted.map { plan.legs[it].mounting }
        val line = lines.place(legs, network, mountings, dock, pace, ready.found.body, level, ready.along, ready.found.panels, besideFacings, plan.facesOnward)
            ?: return refused("no_track")
        if (replacing?.body?.opensDoorsAtDocks == false) lines.toggleDoorsAtDocks(line.id)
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

    /** Whether the car on [line] stands as blocks at [dock]. */
    private fun isStandingAt(line: RailLine, dock: BlockPos, level: ServerLevel): Boolean =
        StandingCars.of(level)[line.id] != null && RailLines.of(level).dockStoodAt(line, level) == dock

    private fun refused(reason: String) = Detection(emptySet(), listOf(CarsAsBlocks.Refused(reason)))
}
