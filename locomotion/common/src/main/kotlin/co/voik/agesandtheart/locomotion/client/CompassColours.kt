package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.track.Axis
import net.minecraft.world.phys.Vec3
import kotlin.math.asin
import kotlin.math.atan2

/** The colours an axis is drawn and written in on the turning compass: pitch red, roll green, yaw blue, and gold for moving track. */
class CompassColours(val bright: Int, val darker: Int) {
    companion object {
        private val PITCH = CompassColours(0xFF5050, 0xA03030)
        private val ROLL = CompassColours(0x50FF50, 0x30A030)
        private val YAW = CompassColours(0x5090FF, 0x3058A8)
        private val MOVED = CompassColours(0xFFD24A, 0x8A7430)

        fun of(axis: Axis): CompassColours = when (axis) {
            Axis.PITCH -> PITCH
            Axis.ROLL -> ROLL
            Axis.YAW -> YAW
            Axis.EAST, Axis.UP, Axis.SOUTH -> MOVED
        }
    }
}

/** An anchor's bearing in degrees: its [pitch] up from level, its [roll] to the right, and its [yaw] round from south, from 0 to 360. */
data class Bearing(val pitch: Double, val roll: Double, val yaw: Double) {
    companion object {
        private const val WHOLE_TURN = 360.0
        private const val HALF_TURN = 180.0

        fun of(aim: Vec3, rollRadians: Double): Bearing {
            val along = aim.normalize()
            return Bearing(
                pitch = Math.toDegrees(asin(along.y.coerceIn(-1.0, 1.0))),
                roll = Math.toDegrees(rollRadians),
                yaw = Math.toDegrees(atan2(-along.x, along.z)).mod(WHOLE_TURN),
            )
        }

        /** How far round a yaw of [to] is from one of [from], the shorter way: from -180 to 180. */
        fun turnBetween(from: Double, to: Double): Double = (to - from + HALF_TURN).mod(WHOLE_TURN) - HALF_TURN
    }
}
