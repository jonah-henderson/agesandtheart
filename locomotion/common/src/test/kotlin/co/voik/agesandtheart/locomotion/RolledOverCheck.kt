package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.LookInACar
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Axis
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackPoint
import io.kotest.core.spec.style.FunSpec
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.abs

/** Track rolls right over, the way it was turned to; and whoever rides it looks about as they would upright. */
class RolledOverCheck : FunSpec({
    val north = Vec3(0.0, 0.0, -1.0)
    fun rolled(from: Int, to: Int): Track {
        fun point(z: Double, degrees: Int) = TrackPoint(Vec3(0.0, 0.0, z), north, Math.toRadians(degrees.toDouble()))
        return Track(listOf(point(0.0, from), point(-10.0, to)))
    }

    test("a roll turned on past upside down comes round the other side, and upside down keeps the way it was reached") {
        val aim = Vec3(0.0, 0.0, 1.0)
        fun turned(from: Int?, presses: Int, stride: Int = 1) = AnchorTurn(roll = from).turnedInStrides(Axis.ROLL, presses, stride, aim).roll
        check(turned(35, 1) == 36 && turned(36, 1) == -35)
        check(turned(-35, -1) == -36 && turned(-36, -1) == 35)
        check(turned(null, 5, stride = 9) == -27)
    }

    test("track rolls the shorter way between its ends") {
        check(abs(rolled(170, -170).rollAt(5.0) - PI) < 1.0e-6)
        check(abs(rolled(0, 180).rollAt(5.0) - PI / 2) < 1.0e-6)
        check(abs(rolled(0, -180).rollAt(5.0) + PI / 2) < 1.0e-6)
        check(abs(rolled(-90, 90).rollAt(5.0)) < 1.0e-6) { "as it did before it could roll further" }
    }

    test("a look in a car is the same look back from the world, upside down and on end too") {
        for (rollDegrees in listOf(0.0, 45.0, 120.0, 180.0)) for (climbDegrees in listOf(0.0, 60.0, 90.0)) {
            val turned = Quaterniond().rotationYXZ(0.7, Math.toRadians(climbDegrees), Math.toRadians(rollDegrees))
            val pose = CarPose.turnedAs(CarPose(Vec3.ZERO, north, Quaterniond(), Vec3.ZERO), turned)
            for (pitch in listOf(-80.0, 0.0, 35.0, 89.9)) {
                val look = LookInACar(130.0, pitch)
                val (yaw, xRot) = LookInACar.anglesOf(look.directionFrom(pose), nearYaw = 0f)
                val back = LookInACar.of(pose, yaw, xRot)
                check(abs(back.pitch - pitch) < 0.05) { "$pitch came back as ${back.pitch}, rolled $rollDegrees and climbing $climbDegrees" }
                val view = look.viewFrom(turned)
                val ahead = view.transform(Vector3d(0.0, 0.0, -1.0))
                check(Vec3(ahead.x, ahead.y, ahead.z).distanceTo(look.directionFrom(pose)) < 1.0e-3) { "the view is not the way they look" }
                val up = view.transform(Vector3d(0.0, 1.0, 0.0)).dot(turned.transform(Vector3d(0.0, 1.0, 0.0)))
                check(up >= 0) { "the car's up is down on the screen" }
            }
        }
    }
})
