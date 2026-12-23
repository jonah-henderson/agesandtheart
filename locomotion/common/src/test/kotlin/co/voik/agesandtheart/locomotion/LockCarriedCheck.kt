package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Lock
import io.kotest.core.spec.style.FunSpec
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond

/** A car's lock carried onto other track keeps the car turned just as it was, however it now faces along its leg. */
class LockCarriedCheck : FunSpec({
    val pose = CarPose(Vec3.ZERO, Vec3(0.0, 0.0, -1.0), Quaterniond(), Vec3.ZERO)
    val time = 1000.0
    val locked = Lock(Quaterniond().rotateY(0.3), facesOnward = true)

    fun turnedAlike(one: Quaterniond, other: Quaterniond) = kotlin.math.abs(one.dot(other)) > 1 - 1e-9

    test("a car turned round since it was locked, sent back along a leg that runs the other way, stays turned round") {
        val turnedRound = CarState(facesOnward = false)
        val onTheReversedLeg = CarState(facesOnward = true)
        val before = locked.applyTo(pose, turnedRound, time).turned
        val after = locked.carriedOnto(turnedRound, onTheReversedLeg, time).applyTo(pose, onTheReversedLeg, time).turned
        check(turnedAlike(before, after))
    }

    test("a car still turning round keeps its turn part way through") {
        val turning = CarState(facesOnward = false, turnedAt = 990)
        val laidAgain = CarState(facesOnward = true, turnedAt = 990)
        val before = locked.applyTo(pose, turning, time).turned
        val after = locked.carriedOnto(turning, laidAgain, time).applyTo(pose, laidAgain, time).turned
        check(turnedAlike(before, after))
    }
})
