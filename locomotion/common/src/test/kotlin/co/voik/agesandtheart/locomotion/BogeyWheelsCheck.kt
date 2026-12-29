package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.BogeyWheels
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.Bootstrap
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import kotlin.math.abs

/** The wheels of a long car's bogeys keeping to track that bends, as `notes/rail-cars.md` rules them drawn. */
class BogeyWheelsCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()
    val gauge = Gauge.STANDARD
    val under = Mounting(gauge, Direction.DOWN)
    val bogey = unregisteredBogey(gauge).mountedState(under.rail, under.trackAxis)
    val floor = (0..8).associate { z -> BlockPos(0, 1, z) to Blocks.OAK_PLANKS.defaultBlockState() }
    val car = CarBody(floor + mapOf(BlockPos(0, 0, 0) to bogey, BlockPos(0, 0, 8) to bogey))
    val holding = checkNotNull(car.holdingFor(under))

    fun laid(anchors: List<BlockPos>) = anchors.zipWithNext().fold(TrackNetwork(anchors.toSet(), emptyList())) { network, (from, to) ->
        network.withLink(from, to, gauge, holdsLaidTrack = false).first
    }

    val anchors = listOf(BlockPos(0, 80, 0), BlockPos(0, 80, 12), BlockPos(10, 80, 22), BlockPos(22, 80, 22))
    val network = laid(anchors)
    val track = network.trackOf(checkNotNull(network.chainThrough(anchors.first())))

    for (facesOnward in listOf(true, false)) {
        test("both bogeys' wheels lie along the track all the way round a bend, for a car facing ${if (facesOnward) "onward" else "back"}") {
            for (along in 5..(track.length.toInt() - 5)) {
                val pose = CarPose.of(track, holding, CarState(standingAt = along.toDouble(), facesOnward = facesOnward), 0.0)
                val wheels = BogeyWheels.of(car, track, holding, along.toDouble(), pose, besideFacing = null)
                check(wheels.size == 2)
                for ((cell, stance) in wheels) {
                    val ahead = stance.turned.transform(Vector3d(0.0, 0.0, -1.0))
                    val inTheWorld = pose.turned(Vec3(ahead.x, ahead.y, ahead.z))
                    val at = pose.placeFromFloor(car.bogeyMiddle(cell).add(stance.shifted))
                    val nearest = (0..(track.length * 100).toInt()).minBy { track.pointAt(it / 100.0).distanceToSqr(at) } / 100.0
                    check(track.pointAt(nearest).distanceTo(at) < 0.02) { "$along along, the wheels in $cell are off the track" }
                    check(abs(inTheWorld.dot(track.towardAt(nearest))) > 0.999) { "$along along, the wheels in $cell are not along the track" }
                    check(inTheWorld.dot(pose.facing) > 0) { "$along along, the wheels in $cell face against the car" }
                }
            }
        }
    }
})
