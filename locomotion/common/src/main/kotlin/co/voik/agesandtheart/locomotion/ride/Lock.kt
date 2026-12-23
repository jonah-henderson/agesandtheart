package co.voik.agesandtheart.locomotion.ride

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.Optional
import kotlin.math.PI
import kotlin.math.atan2

/**
 * A car's orientation locked: kept turned as [turned] says, whatever its track does. It was locked facing onward along its
 * track or not, as [facesOnward] says, so a car turned round since faces the other way.
 */
data class Lock(val turned: Quaterniond, val facesOnward: Boolean) {

    /** [pose], of the car in [state] at [time], kept turned as locked, and turned round as the car has been since. */
    fun applyTo(pose: CarPose, state: CarState, time: Double): CarPose {
        val turnedRoundSince = PI * (state.turnedRoundAt(time) - turnedRoundWhenLocked(facesOnward))
        return CarPose.turnedAs(pose, Quaterniond().rotateY(-turnedRoundSince).mul(turned))
    }

    /**
     * This lock, held by a car in state [before], carried onto the same car laid along other track in state [after] at [time]:
     * kept turned just as it is then, though the car now faces onward or not along a leg that may run the other way.
     */
    fun carriedOnto(before: CarState, after: CarState, time: Double): Lock {
        val turnedRoundBefore = PI * (before.turnedRoundAt(time) - turnedRoundWhenLocked(facesOnward))
        val turnedRoundAfter = PI * (after.turnedRoundAt(time) - turnedRoundWhenLocked(after.facesOnward))
        return Lock(Quaterniond().rotateY(turnedRoundAfter - turnedRoundBefore).mul(turned), after.facesOnward)
    }

    private fun turnedRoundWhenLocked(lockedFacingOnward: Boolean): Double = if (lockedFacingOnward) 0.0 else 1.0

    companion object {
        private const val TOO_STEEP_TO_FACE_BY = 0.1

        /**
         * Locked upright, facing as [pose] does, level: or, where it faces nearly straight up or down, the way its own floor
         * faces forward.
         */
        fun upright(pose: CarPose, facesOnward: Boolean): Lock {
            val level = Vec3(pose.facing.x, 0.0, pose.facing.z)
            val forward = if (level.length() >= TOO_STEEP_TO_FACE_BY) level else {
                val right = pose.turned.transform(Vector3d(1.0, 0.0, 0.0))
                Vec3(0.0, 1.0, 0.0).cross(Vec3(right.x, 0.0, right.z))
            }
            return Lock(CarPose.uprightFacing(atan2(-forward.x, forward.z) * 180 / PI), facesOnward)
        }

        /** Locked turned just as [pose] is, leaning or not. */
        fun asItIs(pose: CarPose, facesOnward: Boolean): Lock = Lock(Quaterniond(pose.turned), facesOnward)

        private const val X = 0
        private const val Y = 1
        private const val Z = 2
        private const val W = 3

        private val TURNED_CODEC: Codec<Quaterniond> = Codec.DOUBLE.listOf().xmap(
            { parts -> Quaterniond(parts.getOrElse(X) { 0.0 }, parts.getOrElse(Y) { 0.0 }, parts.getOrElse(Z) { 0.0 }, parts.getOrElse(W) { 1.0 }) },
            { turned -> listOf(turned.x, turned.y, turned.z, turned.w) },
        )

        /** Saved turned as it is; a lock saved as only a heading, upright, is read as one. */
        val CODEC: Codec<Lock> = RecordCodecBuilder.create { instance ->
            instance.group(
                TURNED_CODEC.optionalFieldOf("turned").forGetter { Optional.of(it.turned) },
                Codec.DOUBLE.optionalFieldOf("yaw").forGetter { Optional.empty() },
                Codec.BOOL.fieldOf("faces_onward").forGetter(Lock::facesOnward),
            ).apply(instance) { turned, yaw, facesOnward -> Lock(turned.orElseGet { CarPose.uprightFacing(yaw.orElse(0.0)) }, facesOnward) }
        }
    }
}
