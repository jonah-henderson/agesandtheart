package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Lock
import co.voik.agesandtheart.locomotion.ride.LockAlong
import co.voik.agesandtheart.locomotion.ride.LockChange
import co.voik.agesandtheart.locomotion.ride.LockPlannedFor
import co.voik.agesandtheart.locomotion.ride.OrientationMode
import co.voik.agesandtheart.locomotion.track.TrackNetwork

/**
 * Where a car locks and unlocks its orientation as it goes, by the anchors bounding it: crossing one into the side it locks
 * on, a car keeps the orientation it has there, leaning or not; crossing one out of it, it turns with its track again.
 */
object OrientationBoundaries {

    /** What [line]'s lock along the way is worked out for, as its car now goes or stands. */
    fun plannedFor(line: RailLine): LockPlannedFor {
        val journey = line.car.journey
        return LockPlannedFor(line.route, journey?.from ?: line.car.standingAt, journey?.isOnward)
    }

    /**
     * [line] with its lock along the way it now goes worked out from [base], its lock where it sets off or stands, its car
     * held as [holding].
     */
    fun planned(line: RailLine, base: Lock?, network: TrackNetwork, holding: Holding = line.holdingFor(line.mounting)): RailLine {
        val plannedFor = plannedFor(line)
        val isOnward = plannedFor.isOnward
        val followsTheAnchors = line.orientationMode == OrientationMode.AUTO
        if (isOnward == null || !followsTheAnchors) return line.copy(lockAlong = LockAlong(base, emptyList(), plannedFor))
        return line.copy(lockAlong = LockAlong(base, changesAlong(line, holding, base, isOnward, plannedFor.from, network), plannedFor))
    }

    private fun changesAlong(
        line: RailLine,
        holding: Holding,
        base: Lock?,
        isOnward: Boolean,
        from: Double,
        network: TrackNetwork,
    ): List<LockChange> {
        val leg = line.leg
        val inTheOrderPassed = if (isOnward) leg.route.indices else leg.route.indices.reversed()
        fun isAhead(along: Double) = if (isOnward) along >= from - LockAlong.NEAR_ENOUGH else along <= from + LockAlong.NEAR_ENOUGH
        val changes = mutableListOf<LockChange>()
        var lock = base
        for (index in inTheOrderPassed) {
            val anchor = leg.route[index]
            val locksOn = network.orientationBoundaryAt(anchor) ?: continue
            val along = leg.track.distanceToPoint(index)
            if (!isAhead(along)) continue
            val next = leg.route.getOrNull(if (isOnward) index + 1 else index - 1) ?: continue
            val entered = network.sideLeadingTo(anchor, next, leg.mounting.gauge) ?: continue
            val after = if (entered == locksOn) lock ?: Lock.asItIs(unlockedPoseAt(line, holding, along), line.car.facesOnward) else null
            if (after == lock) continue
            changes += LockChange(along, after)
            lock = after
        }
        return changes
    }

    /** How the car on [line], held as [holding], would be turned held [along] its leg, standing, and following its track. */
    private fun unlockedPoseAt(line: RailLine, holding: Holding, along: Double): CarPose {
        val standing = CarState(facesOnward = line.car.facesOnward, standingAt = along)
        return CarPose.of(line.track, holding, standing, 0.0, isHeldRigid = true, besideFacing = line.leg.besideFacing)
    }
}
