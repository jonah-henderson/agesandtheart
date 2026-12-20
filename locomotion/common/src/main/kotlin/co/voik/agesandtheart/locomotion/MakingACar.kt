package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.body.GroundAtDocks
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.StandingCar
import co.voik.agesandtheart.locomotion.body.StandingCars
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.BuildableArea
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel

/**
 * A car made at a dock squared to the world, from its screen, in two steps: detected, everything joined to the bogeys on track
 * in the dock's buildable area that is not its scenery; then made, exactly what was detected becoming a car on the line through
 * the dock, standing there as blocks. It needs a bogey for every leg of the line, where [DockPlans] says. Made again where
 * the car stands, it replaces the car's body.
 */
object MakingACar {
    /** How far the car's held point may be from the track, and still count. */
    private const val OFF_THE_TRACK = 0.02

    /**
     * What detecting found at a dock: the blocks the car would be, in the world; what is wrong with it; and, where nothing is,
     * all making needs.
     */
    class Detection internal constructor(val blocks: Set<BlockPos>, val problems: List<CarsAsBlocks.Refused>, internal val ready: Ready? = null) {
        /** What a client is told of it, so that making can be refused where the car has changed since. */
        val stamp: Int get() = blocks.hashCode()
    }

    internal class Ready(val plan: DockPlan, val found: CarsAsBlocks.Found, val along: Double, val replacing: RailLine?)

    /** The car built at [dock], as it would be made: its blocks, and what is wrong with it. */
    fun detect(dock: BlockPos, level: ServerLevel): Detection {
        val network = Tracks.of(level).network
        val scenery = GroundAtDocks.of(level)[dock] ?: return refused("dock_remembers_nothing")
        val legs = network.legsThrough(dock) ?: return refused("no_track")
        val lines = RailLines.of(level)
        val onTheTrack = legs.chains.flatMap { it.anchors }.firstNotNullOfOrNull(lines::lineThrough)
        val replacing = onTheTrack?.takeIf { isStandingAt(it, dock, level) }
        if (onTheTrack != null && replacing == null) return refused("has_a_car")
        val plan = DockPlans.of(dock, network, level) ?: return refused("track_not_square")
        val squared = plan.squared
        val ownCells = replacing?.let { line -> lines.bodyOf(line, level).blocks.keys.map(squared::worldOf).toSet() }.orEmpty()
        val detected = CarsAsBlocks.detect(squared, plan.worldBox, scenery.heldWithin(plan.worldBox), ownCells, level)
        val planProblems = buildList {
            if (plan.legs.any { !it.isPossible }) add(CarsAsBlocks.Refused("track_across_the_car"))
            plan.legs.firstOrNull { it.isPossible && !it.isPlaced }?.let { add(CarsAsBlocks.Refused("no_bogey_for", gauge = it.gauge)) }
        }
        val found = detected.found ?: return Detection(detected.blocks, detected.problems + planProblems)
        if (planProblems.isNotEmpty()) return Detection(detected.blocks, planProblems)
        val body = found.body
        val plates = body.stopPlates
        if (plates.size > 1) return Detection(detected.blocks, plates.map { CarsAsBlocks.Refused("two_stop_plates", squared.worldOf(it)) })
        val missing = plan.legs.firstOrNull { body.holdingFor(it.mounting) == null }
        if (missing != null) return Detection(detected.blocks, listOf(CarsAsBlocks.Refused("no_bogey_for", gauge = missing.gauge)))
        val dockLeg = plan.dockLeg
        val holding = body.holdingFor(dockLeg.mounting) ?: return Detection(detected.blocks, listOf(CarsAsBlocks.Refused("no_bogey_for", gauge = dockLeg.gauge)))
        val chain = legs.chains[legs.startedFrom]
        val track = network.trackOf(chain)
        val dockAt = network.distanceAlong(chain, track, dock) ?: return refused("no_track")
        val onward = track.towardAt(dockAt)
        val heldAt = squared.inTheWorld(body.floorMiddle.subtract(holding.floor))
        val fromTheDock = heldAt.subtract(track.pointAt(dockAt))
        val along = fromTheDock.dot(onward)
        val isOnTheTrack = fromTheDock.subtract(onward.scale(along)).length() < OFF_THE_TRACK
        if (!isOnTheTrack) return Detection(detected.blocks, listOf(CarsAsBlocks.Refused("bogeys_off_the_track")))
        val pose = CarPose.of(track, holding, CarState(standingAt = dockAt + along), level.gameTime.toDouble(), besideFacing = dockLeg.besideFacing)
        if (Squared.of(pose, body) != squared) return Detection(detected.blocks, listOf(CarsAsBlocks.Refused("not_square")))
        return Detection(detected.blocks, emptyList(), Ready(plan, found, along, replacing))
    }

    /**
     * Makes the car built at [dock] a car, where it is as was detected, its [stamp] the same; or else says what it is now,
     * changed since or with something wrong, to be looked over again.
     */
    fun make(dock: BlockPos, stamp: Int, level: ServerLevel): Detection? {
        val detection = detect(dock, level)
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
        val legs = plan.legsThrough
        val pace = replacing?.pace ?: Pace.ROUGH
        val besideFacings = plan.legs.map(LegPlan::besideFacing)
        val mountings = plan.legs.map(LegPlan::mounting)
        val line = lines.place(legs, network, mountings, dock, pace, ready.found.body, level, ready.along, ready.found.panels, besideFacings)
            ?: return refused("no_track")
        if (replacing?.body?.opensDoorsAtDocks == false) lines.toggleDoorsAtDocks(line.id)
        StandingCars.of(level).keep(StandingCar(line.id, plan.squared))
        return null
    }

    /**
     * Takes everything about [dock] as it stands now for its scenery, a car standing at it excepted; or says why not: a bogey
     * there that is not such a car's, round which a car is being built that would be taken for scenery too.
     */
    fun markScenery(dock: BlockPos, level: ServerLevel): CarsAsBlocks.Refused? {
        val lines = RailLines.of(level)
        val legs = Tracks.of(level).network.legsThrough(dock)
        val standing = legs?.chains?.flatMap { it.anchors }?.firstNotNullOfOrNull(lines::lineThrough)?.takeIf { isStandingAt(it, dock, level) }
        val carCells = standing?.let { line ->
            val squared = StandingCars.of(level)[line.id]?.squared ?: return@let emptySet()
            lines.bodyOf(line, level).blocks.keys.map(squared::worldOf).toSet()
        }.orEmpty()
        val reach = BuildableArea.everywhereAbout(dock)
        val strayBogey = BlockPos.betweenClosed(reach.minX(), reach.minY(), reach.minZ(), reach.maxX(), reach.maxY(), reach.maxZ())
            .firstOrNull { it !in carCells && level.getBlockState(it).block is BogeyBlock }
        if (strayBogey != null) return CarsAsBlocks.Refused("scenery_has_a_bogey", strayBogey.immutable())
        GroundAtDocks.of(level).remember(dock, level, except = carCells)
        return null
    }

    /** Whether the car on [line] stands as blocks at [dock]. */
    private fun isStandingAt(line: RailLine, dock: BlockPos, level: ServerLevel): Boolean =
        StandingCars.of(level)[line.id] != null && RailLines.of(level).dockStoodAt(line, level) == dock

    private fun refused(reason: String) = Detection(emptySet(), listOf(CarsAsBlocks.Refused(reason)))
}
