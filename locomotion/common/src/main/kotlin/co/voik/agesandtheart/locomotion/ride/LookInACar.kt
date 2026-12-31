package co.voik.agesandtheart.locomotion.ride

import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Where someone in a car looks, in the car's own space, in degrees as an entity's are. */
data class LookInACar(val yaw: Double, val pitch: Double) {

    /** Turned by a mouse, and never quite straight up or down in the car, where there would be no saying which way is round. */
    fun turned(byYaw: Double, byPitch: Double): LookInACar = LookInACar(yaw + byYaw, (pitch + byPitch).coerceIn(-MOST_PITCH, MOST_PITCH))

    /** Which way it looks in the world from a car standing as [pose]. */
    fun directionFrom(pose: CarPose): Vec3 = pose.turned(directionOf(yaw, pitch))

    /** How a view looking so from a car [turned] is turned, its up the car's as near as it can be. */
    fun viewFrom(turned: Quaterniond): Quaterniond =
        Quaterniond(turned).mul(Quaterniond().rotationYXZ(Math.PI - Math.toRadians(yaw), -Math.toRadians(pitch), 0.0))

    companion object {
        private const val MOST_PITCH = 89.9

        /** How little of a look may lie level and still say which way round it is. */
        private const val NO_WAY_ROUND = 1.0e-4

        /** Which way [yaw] and [pitch] look: exactly, where vanilla's own table of sines is off by enough to drift, turned every tick. */
        fun directionOf(yaw: Double, pitch: Double): Vec3 {
            val round = Math.toRadians(yaw)
            val down = Math.toRadians(pitch)
            return Vec3(-sin(round) * cos(down), -sin(down), cos(round) * cos(down))
        }

        private fun yawOf(level: Vec3): Double = Math.toDegrees(atan2(-level.x, level.z))

        /** The look in the car standing as [pose] of someone whose own is [yaw] and [pitch] in the world. */
        fun of(pose: CarPose, yaw: Float, pitch: Float): LookInACar {
            val look = pose.turnedBack(directionOf(yaw.toDouble(), pitch.toDouble()))
            val isStraightUpOrDown = look.horizontalDistanceSqr() < NO_WAY_ROUND * NO_WAY_ROUND
            val roundBy = if (isStraightUpOrDown) {
                val overhead = pose.turnedBack(directionOf(yaw.toDouble(), pitch.toDouble() - QUARTER_TURN))
                if (look.y < 0) overhead else overhead.reverse()
            } else {
                look
            }
            return LookInACar(yawOf(roundBy), -Math.toDegrees(asin(look.y.coerceIn(-1.0, 1.0))))
        }

        /** [direction] as a yaw and a pitch in the world, the yaw a turn from [nearYaw] of no more than half way round. */
        fun anglesOf(direction: Vec3, nearYaw: Float): Pair<Float, Float> {
            val pitch = (-Math.toDegrees(asin(direction.y.coerceIn(-1.0, 1.0)))).toFloat()
            if (direction.horizontalDistanceSqr() < NO_WAY_ROUND * NO_WAY_ROUND) return nearYaw to pitch
            return nearYaw + Mth.wrapDegrees(yawOf(direction).toFloat() - nearYaw) to pitch
        }

        /** Partway from [before] to [now], the shorter way round. */
        fun between(before: LookInACar, now: LookInACar, fraction: Double): LookInACar = LookInACar(
            before.yaw + Mth.wrapDegrees(now.yaw - before.yaw) * fraction,
            before.pitch + (now.pitch - before.pitch) * fraction,
        )

        private const val QUARTER_TURN = 90.0
    }
}
