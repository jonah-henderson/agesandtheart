package co.voik.agesandtheart.locomotion.ride

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import kotlin.math.PI
import kotlin.math.atan2

/**
 * A car's orientation locked: kept upright and facing [yaw], in degrees as an entity's are, whatever its track does. It was
 * locked facing onward along its track or not, as [facesOnward] says, so a car turned round since faces the other way.
 */
data class Lock(val yaw: Double, val facesOnward: Boolean) {

    /** [pose], of the car in [state] at [time], kept upright and facing as locked, and turned round as the car has been. */
    fun applyTo(pose: CarPose, state: CarState, time: Double): CarPose {
        val turnedRoundWhenLocked = if (facesOnward) 0.0 else 1.0
        return CarPose.upright(pose, yaw + HALF_TURN_DEGREES * (state.turnedRoundAt(time) - turnedRoundWhenLocked))
    }

    companion object {
        private const val HALF_TURN_DEGREES = 180.0
        private const val TOO_STEEP_TO_FACE_BY = 0.1

        /**
         * Locked facing as [pose] does, level: or, where it faces nearly straight up or down, the way its own floor faces
         * forward.
         */
        fun of(pose: CarPose, facesOnward: Boolean): Lock {
            val level = Vec3(pose.facing.x, 0.0, pose.facing.z)
            val forward = if (level.length() >= TOO_STEEP_TO_FACE_BY) level else {
                val right = pose.turned.transform(Vector3d(1.0, 0.0, 0.0))
                Vec3(0.0, 1.0, 0.0).cross(Vec3(right.x, 0.0, right.z))
            }
            return Lock(atan2(-forward.x, forward.z) * 180 / PI, facesOnward)
        }

        val CODEC: Codec<Lock> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.DOUBLE.fieldOf("yaw").forGetter(Lock::yaw),
                Codec.BOOL.fieldOf("faces_onward").forGetter(Lock::facesOnward),
            ).apply(instance, ::Lock)
        }
    }
}
