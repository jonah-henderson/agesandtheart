package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.util.Mth
import net.minecraft.util.StringRepresentable
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** One of the three ways an anchor is turned, and the step it turns by, in degrees. */
enum class Axis(private val key: String, val stepDegrees: Double, val mostSteps: Int) : StringRepresentable {
    YAW("yaw", 15.0, Int.MAX_VALUE),
    PITCH("pitch", 5.0, 17),
    ROLL("roll", 5.0, 18),
    ;

    override fun getSerializedName(): String = key

    val next: Axis get() = entries[(ordinal + 1) % entries.size]
    val previous: Axis get() = entries[(ordinal + entries.size - 1) % entries.size]
}

/**
 * How a player has turned an anchor, in whole steps of each axis: its [yaw] round from south, its [pitch] up from level and
 * its [roll] to the right. An axis never turned is null, and left to the anchor: aimed along its spans, and flat.
 */
data class AnchorTurn(val yaw: Int? = null, val pitch: Int? = null, val roll: Int? = null) {

    val isNone: Boolean get() = yaw == null && pitch == null && roll == null

    fun stepsOn(axis: Axis): Int? = when (axis) {
        Axis.YAW -> yaw
        Axis.PITCH -> pitch
        Axis.ROLL -> roll
    }

    /** Turned [steps] on [axis] from where it stands, an axis left to the anchor starting from where [aim] puts it. */
    fun turned(axis: Axis, steps: Int, aim: Vec3): AnchorTurn {
        val from = stepsOn(axis) ?: stepsOf(axis, aim)
        val turnedTo = (from + steps).coerceIn(-axis.mostSteps, axis.mostSteps)
        return with(axis, turnedTo)
    }

    /** [axis] left to the anchor again. */
    fun reset(axis: Axis): AnchorTurn = with(axis, null)

    private fun with(axis: Axis, steps: Int?): AnchorTurn = when (axis) {
        Axis.YAW -> copy(yaw = steps?.let(::wrappedYaw))
        Axis.PITCH -> copy(pitch = steps)
        Axis.ROLL -> copy(roll = steps)
    }

    /** [automatic] with whichever of yaw and pitch were turned put in its place. */
    fun aimed(automatic: Vec3): Vec3 {
        if (yaw == null && pitch == null) return automatic
        val yawRadians = yaw?.let { it * Axis.YAW.stepDegrees * RADIANS } ?: yawOf(automatic)
        val pitchRadians = pitch?.let { it * Axis.PITCH.stepDegrees * RADIANS } ?: pitchOf(automatic)
        return Vec3(-sin(yawRadians) * cos(pitchRadians), sin(pitchRadians), cos(yawRadians) * cos(pitchRadians))
    }

    /** How far it is rolled to the right, in radians: none where it was never rolled. */
    val rollRadians: Double get() = (roll ?: 0) * Axis.ROLL.stepDegrees * RADIANS

    /** Where [axis] stands, in degrees, as [aim] puts it where it was never turned. */
    fun degreesOn(axis: Axis, aim: Vec3): Double = (stepsOn(axis) ?: stepsOf(axis, aim)) * axis.stepDegrees

    companion object {
        val NONE = AnchorTurn()

        private const val RADIANS = PI / 180
        private const val STEPS_ROUND = 24

        private fun yawOf(aim: Vec3): Double = atan2(-aim.x, aim.z)

        private fun pitchOf(aim: Vec3): Double = asin(aim.y.coerceIn(-1.0, 1.0))

        private fun stepsOf(axis: Axis, aim: Vec3): Int = when (axis) {
            Axis.YAW -> wrappedYaw((yawOf(aim) / RADIANS / axis.stepDegrees).roundToInt())
            Axis.PITCH -> (pitchOf(aim) / RADIANS / axis.stepDegrees).roundToInt()
            Axis.ROLL -> 0
        }

        private fun wrappedYaw(steps: Int): Int = Mth.positiveModulo(steps, STEPS_ROUND)

        val CODEC: Codec<AnchorTurn> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.optionalFieldOf("yaw").forGetter { Optional.ofNullable(it.yaw) },
                Codec.INT.optionalFieldOf("pitch").forGetter { Optional.ofNullable(it.pitch) },
                Codec.INT.optionalFieldOf("roll").forGetter { Optional.ofNullable(it.roll) },
            ).apply(instance) { yaw, pitch, roll -> AnchorTurn(yaw.orElse(null), pitch.orElse(null), roll.orElse(null)) }
        }
    }
}
