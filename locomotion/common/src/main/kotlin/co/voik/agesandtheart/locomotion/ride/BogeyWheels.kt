package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.track.Track
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import kotlin.math.abs

/**
 * How a bogey's wheels stand under its plate, in the car's own space: [turned] from the way they were built and [shifted]
 * from there, about the bogey's middle on the line of its track.
 */
data class WheelStance(val turned: Quaterniond, val shifted: Vec3) {

    /** Partway from here to [other], [fraction] of the way; there already where they were turned to face the other way along the track. */
    fun toward(other: WheelStance, fraction: Double): WheelStance {
        val isTurnedAbout = abs(turned.dot(other.turned)) < ABOUT_A_QUARTER_TURN
        if (isTurnedAbout) return other
        return WheelStance(Quaterniond(turned).slerp(other.turned, fraction), shifted.lerp(other.shifted, fraction))
    }

    companion object {
        val AS_BUILT = WheelStance(Quaterniond(), Vec3.ZERO)

        /** How alike two turns a quarter turn apart are: the cosine of half of it. */
        private const val ABOUT_A_QUARTER_TURN = 0.7071
    }
}

/**
 * The wheels of a car's bogeys following its track, each bogey's turned to where it is along the track while its plate stays
 * with the car. Only how they are drawn: what holds the car is where its bogeys are held.
 */
object BogeyWheels {
    /** How far from under its plate a bogey's wheels go to stay on their track, in blocks. */
    private const val SHIFTED_AT_MOST = 0.25

    /** How many times the place on the track nearest a bogey is looked for again from the last found. */
    private const val LOOKED_AGAIN = 3

    /**
     * How the wheels of each bogey of [body] that [holding] is by stand, by cell, on a car held [along] [track] as [pose], beside
     * its track facing as [besideFacing] says where it is.
     */
    fun of(body: CarBody, track: Track, holding: Holding, along: Double, pose: CarPose, besideFacing: Direction?): Map<BlockPos, WheelStance> =
        body.bogeys.filterValues { it == holding.mounting }.keys.associateWith { cell ->
            val middle = pose.placeFromFloor(body.bogeyMiddle(cell))
            val here = nearestTo(middle, track, along)
            val rigid = CarPose.rigidAt(track, here, holding, pose.facing, besideFacing)
            val turned = Quaterniond(pose.turned).conjugate().mul(rigid.turned)
            val offTheTrack = pose.turnedBack(rigid.heldAt.subtract(middle))
            val shifted = if (offTheTrack.length() > SHIFTED_AT_MOST) offTheTrack.normalize().scale(SHIFTED_AT_MOST) else offTheTrack
            WheelStance(turned, shifted)
        }

    /** How far along [track] is nearest [place], looked for from [along]. */
    private fun nearestTo(place: Vec3, track: Track, along: Double): Double =
        (0..LOOKED_AGAIN).fold(along) { at, _ ->
            (at + place.subtract(track.pointAt(at)).dot(track.towardAt(at))).coerceIn(0.0, track.length)
        }
}
