package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarOnTrack
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Journey
import co.voik.agesandtheart.locomotion.ride.Lock
import co.voik.agesandtheart.locomotion.ride.LockAlong
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.Routes
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import kotlin.math.ceil

/**
 * How a car stands at each place along all the track it can reach, riding every way there is from where it is: across the
 * transfers its bogeys can take, and its orientation locked and unlocked by the anchors it passes.
 */
object TrackSweep {
    /** How far apart the places along a track are, in blocks. */
    private const val SAMPLE_LENGTH = 1.0

    /** A span as a car goes along it, between the anchors on either side of it, which bend it; held, facing and locked as it is. */
    private data class SpanRidden(
        val anchors: List<BlockPos?>,
        val mounting: Mounting,
        val besideFacing: Direction?,
        val facesOnward: Boolean,
        val lock: Lock?,
    )

    /** Every place the car on [line], built of [body] and where it is at [time], stands along [network], worked out as they are asked for. */
    fun poses(line: RailLine, body: CarBody, network: TrackNetwork, time: Double): Sequence<CarPose> = sequence {
        val here = line.car.distanceAt(line.track, time)
        val ridden = HashSet<SpanRidden>()
        val rider = LineRoutes.riderOf(body)
        for (way in Routes.everyWay(network, LineRoutes.settingsOf(line, network, here), rider)) {
            val laid = LineRoutes.goingBy(line, way, network, here, rider) ?: continue
            val lock = line.lockNow(time)?.carriedOnto(line.car, laid.car, time)
            yieldAll(posesAlong(laid, lock, way.last().chain.anchors.last(), body, network, ridden))
        }
    }

    /** The places along [laid], setting off locked as [lock], as far as [end] on its last leg, leaving out every span in [ridden]. */
    private fun posesAlong(
        laid: RailLine,
        lock: Lock?,
        end: BlockPos,
        body: CarBody,
        network: TrackNetwork,
        ridden: MutableSet<SpanRidden>,
    ): Sequence<CarPose> = sequence {
        var line = laid.copy(lockAlong = LockAlong(lock))
        while (true) {
            val leg = line.leg
            val isTheLast = line.onLeg == line.legs.lastIndex
            val endsAt = if (isTheLast) leg.track.distanceToPoint(leg.route.lastIndexOf(end)) else leg.track.length
            val from = line.car.standingAt
            val to = maxOf(from, RestingPlaces.withItsBogeysOnTheTrack(line, body, line.onLeg, endsAt))
            val going = line.copy(car = line.car.copy(journey = Journey(from, to, departed = 0, line.pace)))
            val planned = OrientationBoundaries.planned(going, line.lockAlong.base, network)
            val car = CarOnTrack(body, line.holdingFor(leg.mounting), leg.besideFacing, line.car.facesOnward)
            for (index in 0..<leg.route.lastIndex) {
                val start = maxOf(leg.track.distanceToPoint(index), from)
                val finish = minOf(leg.track.distanceToPoint(index + 1), to)
                if (start >= finish) continue
                val anchors = (index - 1..index + 2).map(leg.route::getOrNull)
                val lockThere = planned.lockAlong.lockAt((start + finish) / 2)
                val isNew = ridden.add(SpanRidden(anchors, leg.mounting, leg.besideFacing, line.car.facesOnward, lockThere))
                if (!isNew) continue
                val samples = ceil((finish - start) / SAMPLE_LENGTH).toInt()
                for (sample in 0..samples) {
                    yield(CarRoom.poseAt(leg.track, car, start + (finish - start) * sample / samples, planned.lockAlong))
                }
            }
            if (isTheLast) break
            val atTheEnd = CarState(facesOnward = line.car.facesOnward, standingAt = to)
            line = planned.copy(car = atTheEnd).arrivedAcross(Crossing(line.onLeg + 1, departed = 0))
        }
    }
}
