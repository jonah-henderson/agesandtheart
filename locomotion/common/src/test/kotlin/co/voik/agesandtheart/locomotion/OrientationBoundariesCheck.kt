package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Journey
import co.voik.agesandtheart.locomotion.ride.Lock
import co.voik.agesandtheart.locomotion.ride.OrientationMode
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.google.gson.JsonParser
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * Where a car locks and unlocks its orientation along the way, as `notes/rail-cars.md` rules the anchors bounding it: on
 * crossing into the side one locks on, the car keeps the orientation it has there; on crossing out, it turns with its track.
 */
class OrientationBoundariesCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()
    val anchors = listOf(BlockPos(0, 80, 0), BlockPos(0, 80, 8), BlockPos(0, 80, 16), BlockPos(0, 86, 24), BlockPos(0, 92, 32))
    val mounting = Mounting.ALL.first { it.gauge == Gauge.STANDARD && it.hold == Hold.STANDING }
    val laid = anchors.zipWithNext().fold(TrackNetwork(anchors.toSet(), emptyList())) { network, (from, to) ->
        network.withLink(from, to, mounting.gauge, holdsLaidTrack = false).first
    }
    val holding = Holding(mounting, Vec3.ZERO, HALF_A_CAR)
    val chain = checkNotNull(laid.chainThrough(anchors.first()))
    val track = laid.trackOf(chain)
    val route = chain.anchors
    fun along(anchor: BlockPos) = track.distanceToPoint(route.indexOf(anchor))

    /** The side of [anchor] its track leaves by toward [toward]. */
    fun sideToward(anchor: BlockPos, toward: BlockPos) = checkNotNull(laid.sideLeadingTo(anchor, toward, mounting.gauge))

    fun line(from: Double, to: Double, mode: OrientationMode = OrientationMode.AUTO) = RailLine(
        id = 1,
        legs = listOf(Leg(route, track, mounting)),
        pace = Pace.entries.first(),
        car = CarState(journey = Journey(from, to, 0L, Pace.entries.first()), standingAt = from),
        orientationMode = mode,
    )

    test("crossing into the locking side locks the car as it is there, and only once past the anchor") {
        val network = laid.withOrientationBoundary(anchors[1], sideToward(anchors[1], anchors[2]))
        val planned = OrientationBoundaries.planned(line(0.0, track.length), null, network, holding).lockAlong
        val at = along(anchors[1])
        check(planned.lockAt(at - 1) == null)
        check(planned.lockAt(at) == null) { "a car held at the anchor has not crossed it" }
        check(planned.lockAt(at + 1) != null)
        check(planned.lockAt(track.length) == planned.lockAt(at + 1)) { "the lock holds on up the slope" }
    }

    test("the lock keeps whatever lean the car has where it crosses") {
        val network = laid.withOrientationBoundary(anchors[3], sideToward(anchors[3], anchors[4]))
        val lock = checkNotNull(OrientationBoundaries.planned(line(0.0, track.length), null, network, holding).lockAlong.lockAt(track.length))
        val pose = CarPose.of(track, holding, CarState(standingAt = along(anchors[3])), 0.0, isHeldRigid = true)
        val locked = lock.applyTo(pose, CarState(standingAt = along(anchors[3])), 0.0)
        check(abs(locked.facing.y) > 0.1) { "it was locked level, facing ${locked.facing}" }
    }

    test("crossing back out of the locking side unlocks the car") {
        val network = laid.withOrientationBoundary(anchors[1], sideToward(anchors[1], anchors[2]))
        val going = OrientationBoundaries.planned(line(0.0, track.length), null, network, holding).lockAlong
        val lockedUpThere = going.lockAt(track.length)
        val coming = OrientationBoundaries.planned(line(track.length, 0.0), lockedUpThere, network, holding).lockAlong
        val at = along(anchors[1])
        check(coming.lockAt(at + 1) == lockedUpThere)
        check(coming.lockAt(at - 1) == null)
    }

    test("a second boundary locking the same way keeps the first lock") {
        val network = laid
            .withOrientationBoundary(anchors[1], sideToward(anchors[1], anchors[2]))
            .withOrientationBoundary(anchors[3], sideToward(anchors[3], anchors[4]))
        val planned = OrientationBoundaries.planned(line(0.0, track.length), null, network, holding).lockAlong
        check(planned.changes.size == 1) { "it changed at ${planned.changes.map { it.at }}" }
    }

    test("a boundary at the anchor the car sets off from counts as it leaves") {
        val network = laid.withOrientationBoundary(anchors[1], sideToward(anchors[1], anchors[2]))
        val at = along(anchors[1])
        val planned = OrientationBoundaries.planned(line(at, track.length), null, network, holding).lockAlong
        check(planned.lockAt(at) == null)
        check(planned.lockAt(at + 1) != null)
    }

    test("a car locked or unlocked by hand ignores the anchors") {
        val network = laid.withOrientationBoundary(anchors[1], sideToward(anchors[1], anchors[2]))
        val unlocked = OrientationBoundaries.planned(line(0.0, track.length, OrientationMode.UNLOCKED), null, network, holding).lockAlong
        check(unlocked.changes.isEmpty() && unlocked.lockAt(track.length) == null)
    }

    test("a lock saved as only a heading is read as upright facing it") {
        val saved = JsonParser.parseString("""{"yaw": 90.0, "faces_onward": true}""")
        val lock = Lock.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow()
        check(lock.turned == CarPose.uprightFacing(90.0))
    }
})

private const val HALF_A_CAR = 1.5
