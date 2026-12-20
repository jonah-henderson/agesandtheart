package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.body.GroundAtDocks
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.StandingCar
import co.voik.agesandtheart.locomotion.body.StandingCars
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Pace
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.levelgen.structure.BoundingBox
import kotlin.math.abs

/**
 * A car made at a dock squared to the world, from its screen: what is built in the dock's box, joined to bogeys on the track
 * there, less what stood there as the dock was placed, becomes a car on the line through it, standing there as blocks. It
 * needs a bogey for every leg of the line, where [DockPlans] says.
 */
object MakingACar {
    /** How far the car's held point may be from the track, and still count. */
    private const val OFF_THE_TRACK = 0.02

    private const val HALF_A_BLOCK = 0.5

    /** Makes what is built in the box of the dock at [dock] a car; or says why it cannot be one. */
    fun at(dock: BlockPos, level: ServerLevel): CarsAsBlocks.Refused? {
        val network = Tracks.of(level).network
        val ground = GroundAtDocks.of(level)[dock] ?: return refused("dock_remembers_nothing")
        val legs = network.legsThrough(dock) ?: return refused("no_track")
        val lines = RailLines.of(level)
        val hasACar = legs.chains.any { chain -> chain.anchors.any { lines.lineThrough(it) != null } }
        if (hasACar) return refused("has_a_car")
        val plan = DockPlans.of(dock, network, level) ?: return refused("track_not_square")
        if (plan.legs.any { !it.isPossible }) return refused("track_across_the_car")
        plan.legs.firstOrNull { !it.isPlaced }?.let { return CarsAsBlocks.Refused("no_bogey_for", gauge = it.gauge) }
        val squared = plan.squared
        val worldBox = plan.worldBox
        val box = BoundingBox.fromCorners(
            squared.cellOf(BlockPos(worldBox.minX(), worldBox.minY(), worldBox.minZ())),
            squared.cellOf(BlockPos(worldBox.maxX(), worldBox.maxY(), worldBox.maxZ())),
        )
        val found = when (val finding = CarsAsBlocks.find(squared, box, ground.heldWithin(worldBox), level)) {
            is CarsAsBlocks.Refused -> return finding
            is CarsAsBlocks.Found -> finding
        }
        val body = found.body
        val mountings = plan.legs.map(LegPlan::mounting)
        val missing = plan.legs.firstOrNull { body.holdingFor(it.mounting) == null }
        if (missing != null) return CarsAsBlocks.Refused("no_bogey_for", gauge = missing.gauge)
        val dockLeg = plan.dockLeg
        val holding = body.holdingFor(dockLeg.mounting) ?: return CarsAsBlocks.Refused("no_bogey_for", gauge = dockLeg.gauge)
        val chain = legs.chains[legs.startedFrom]
        val track = network.trackOf(chain)
        val dockAt = network.distanceAlong(chain, track, dock) ?: return refused("no_track")
        val onward = track.towardAt(dockAt)
        val heldAt = squared.inTheWorld(body.floorMiddle.subtract(holding.floor))
        val fromTheDock = heldAt.subtract(track.pointAt(dockAt))
        val along = fromTheDock.dot(onward)
        val isOnTheTrack = fromTheDock.subtract(onward.scale(along)).length() < OFF_THE_TRACK
        if (!isOnTheTrack) return refused("bogeys_off_the_track")
        if (abs(along) > HALF_A_BLOCK + OFF_THE_TRACK) return refused("bogeys_off_the_dock")
        val pose = CarPose.of(track, holding, CarState(standingAt = dockAt + along), level.gameTime.toDouble(), besideFacing = dockLeg.besideFacing)
        if (Squared.of(pose, body) != squared) return refused("not_square")
        val besideFacings = plan.legs.map(LegPlan::besideFacing)
        val line = lines.place(legs, network, mountings, dock, Pace.ROUGH, body, level, along, found.panels, besideFacings) ?: return refused("no_track")
        val heldBesides = CarsAsBlocks.heldBesides(squared.worldBoxOf(box), found.blocks, level)
        StandingCars.of(level).keep(StandingCar(line.id, squared, heldBesides))
        return null
    }

    private fun refused(reason: String) = CarsAsBlocks.Refused(reason)
}
