package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.util.Mth
import net.minecraft.util.StringRepresentable
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** How many steps of moving its track make a block. */
private const val SIXTEENTHS_A_BLOCK = 16

/**
 * One of the ways an anchor is turned, or moves its track off itself, and the step it takes: in degrees for the three it
 * turns by, and a sixteenth of a block for the three it moves by.
 */
enum class Axis(private val key: String, val stepDegrees: Double, val mostSteps: Int) : StringRepresentable {
    YAW("yaw", 15.0, Int.MAX_VALUE),
    PITCH("pitch", 5.0, 18),
    ROLL("roll", 5.0, 36),
    EAST("east", 0.0, SIXTEENTHS_A_BLOCK),
    UP("up", 0.0, SIXTEENTHS_A_BLOCK),
    SOUTH("south", 0.0, SIXTEENTHS_A_BLOCK),
    ;

    /** Whether it moves the track off the anchor, rather than turning it. */
    val isOffset: Boolean get() = stepDegrees == 0.0

    override fun getSerializedName(): String = key

    /** The axes of its own kind, those turning or those moving the track, in their order. */
    private val ofItsKind: List<Axis> get() = entries.filter { it.isOffset == isOffset }

    /** The next or the one before of its own kind, round again past the last or the first. */
    val nextOfItsKind: Axis get() = ofItsKind.let { kind -> kind[(kind.indexOf(this) + 1) % kind.size] }
    val previousOfItsKind: Axis get() = ofItsKind.let { kind -> kind[(kind.indexOf(this) + kind.size - 1) % kind.size] }
}

/**
 * How a player has turned an anchor, in whole steps of each axis: its [yaw] round from south, its [pitch] up from level and
 * its [roll] to the right; and how far its track is moved off it toward the [east], [up] and [south], in sixteenths. An
 * axis never turned is null, and left to the anchor: aimed along its spans, flat and the way up the track comes to it, and its
 * track through its middle. A roll that was set is from the right way up.
 */
data class AnchorTurn(
    val yaw: Int? = null,
    val pitch: Int? = null,
    val roll: Int? = null,
    val east: Int? = null,
    val up: Int? = null,
    val south: Int? = null,
) {

    val isNone: Boolean get() = Axis.entries.all { stepsOn(it) == null }

    fun stepsOn(axis: Axis): Int? = when (axis) {
        Axis.YAW -> yaw
        Axis.PITCH -> pitch
        Axis.ROLL -> roll
        Axis.EAST -> east
        Axis.UP -> up
        Axis.SOUTH -> south
    }

    /** How far its track is moved off its middle, in blocks. */
    val offset: Vec3 get() = Vec3((east ?: 0).toDouble(), (up ?: 0).toDouble(), (south ?: 0).toDouble()).scale(1.0 / SIXTEENTHS_A_BLOCK)

    /**
     * Turned on [axis] by [presses] strides of [stride] steps, each to the next whole stride the way it turns, so that it
     * lands on them; an axis left to the anchor starting from where [aim] puts it, and its roll from [rollStanding], in
     * radians, the way it stands. Pitched on past upright it goes over the top, and round.
     */
    fun turnedInStrides(axis: Axis, presses: Int, stride: Int, aim: Vec3, rollStanding: Double = rollRadians): AnchorTurn {
        if (axis == Axis.PITCH) {
            return (1..abs(presses)).fold(this) { turn, _ -> turn.pitchedAStride(presses > 0, stride, aim, rollStanding) }
        }
        val from = standingOn(axis, aim, rollStanding)
        fun nextStride(at: Int): Int = nextStride(at, stride, isOnward = presses > 0)
        fun kept(at: Int): Int = if (axis == Axis.ROLL) wrappedRoll(at) else at.coerceIn(-axis.mostSteps, axis.mostSteps)
        val turnedTo = (1..abs(presses)).fold(from) { at, _ -> kept(nextStride(at)) }
        return with(axis, turnedTo)
    }

    /**
     * Pitched a stride [isOnward], up while it is the right way up and down while it is upside down, so that it goes on turning
     * the same way: past upright it heads back the other way, rolled over.
     */
    private fun pitchedAStride(isOnward: Boolean, stride: Int, aim: Vec3, rollStanding: Double): AnchorTurn {
        val rollSteps = roll ?: rollOf(rollStanding)
        val isUpsideDown = abs(rollSteps) > Axis.ROLL.mostSteps / 2
        val upright = Axis.PITCH.mostSteps
        val from = pitch ?: stepsOf(Axis.PITCH, aim)
        val pitched = nextStride(from, stride, isOnward = isOnward != isUpsideDown)
        val heading = yaw ?: stepsOf(Axis.YAW, aim)
        return when {
            abs(pitched) < upright -> copy(pitch = pitched)
            abs(pitched) == upright -> copy(pitch = pitched, yaw = heading)
            else -> copy(
                pitch = (if (pitched > 0) 2 * upright else -2 * upright) - pitched,
                yaw = wrappedYaw(heading + STEPS_ROUND / 2),
                roll = wrappedRoll(rollSteps + Axis.ROLL.mostSteps),
            )
        }
    }

    /** With its yaw a quarter turn on from [aim], the way the anchor aims now. */
    fun turnedAQuarter(aim: Vec3): AnchorTurn = with(Axis.YAW, stepsOf(Axis.YAW, aim) + (QUARTER_TURN_DEGREES / Axis.YAW.stepDegrees).roundToInt())

    /**
     * Squared to the world from [aim], the way the anchor aims now: level and along the nearest of north, south, east and
     * west, or straight up or down where it aims nearer upright than level, unrolled and its track through its middle.
     */
    fun squaredToTheWorld(aim: Vec3): AnchorTurn {
        val isNearerUpright = abs(aim.y) > sin(PI / 4)
        if (isNearerUpright) return AnchorTurn(yaw = yaw, pitch = if (aim.y > 0) Axis.PITCH.mostSteps else -Axis.PITCH.mostSteps)
        val yawDegrees = Math.toDegrees(atan2(-aim.x, aim.z))
        val squaredDegrees = (yawDegrees / QUARTER_TURN_DEGREES).roundToInt() * QUARTER_TURN_DEGREES
        return AnchorTurn(yaw = (squaredDegrees / Axis.YAW.stepDegrees).roundToInt(), pitch = 0)
    }

    /** With its yaw the way a player turned [yRotDegrees] faces, to the nearest [strideDegrees], where its yaw was never turned. */
    fun facing(yRotDegrees: Double, strideDegrees: Double): AnchorTurn {
        if (yaw != null) return this
        val strides = (yRotDegrees / strideDegrees).roundToInt()
        return with(Axis.YAW, strides * (strideDegrees / Axis.YAW.stepDegrees).roundToInt())
    }

    /** [axis] left to the anchor again. */
    fun reset(axis: Axis): AnchorTurn = with(axis, null)

    private fun with(axis: Axis, steps: Int?): AnchorTurn = when (axis) {
        Axis.YAW -> copy(yaw = steps?.let(::wrappedYaw))
        Axis.PITCH -> copy(pitch = steps)
        Axis.ROLL -> copy(roll = steps)
        Axis.EAST -> copy(east = steps)
        Axis.UP -> copy(up = steps)
        Axis.SOUTH -> copy(south = steps)
    }

    /** With its track moved [blocks] off its middle, to the nearest sixteenth, wherever it was before. */
    fun movedTo(blocks: Vec3): AnchorTurn {
        fun sixteenths(along: Double) = (along * SIXTEENTHS_A_BLOCK).roundToInt().takeIf { it != 0 }
        return copy(east = sixteenths(blocks.x), up = sixteenths(blocks.y), south = sixteenths(blocks.z))
    }

    /** The way it heads, level, where its yaw was turned: what says which way is right where its track runs straight up. */
    val headingIfTurned: Vec3? get() = yaw?.let {
        val radians = it * Axis.YAW.stepDegrees * RADIANS
        Vec3(-sin(radians), 0.0, cos(radians))
    }

    /** [automatic] with whichever of yaw and pitch were turned put in its place. */
    fun aimed(automatic: Vec3): Vec3 {
        if (yaw == null && pitch == null) return automatic
        val yawRadians = yaw?.let { it * Axis.YAW.stepDegrees * RADIANS } ?: yawOf(automatic)
        val pitchRadians = pitch?.let { it * Axis.PITCH.stepDegrees * RADIANS } ?: pitchOf(automatic)
        return Vec3(-sin(yawRadians) * cos(pitchRadians), sin(pitchRadians), cos(yawRadians) * cos(pitchRadians))
    }

    /** How far its roll was set to the right, in radians: none where it never was. */
    val rollRadians: Double get() = (roll ?: 0) * Axis.ROLL.stepDegrees * RADIANS

    /** Where [axis] stands, in its own steps, as [aim] and [rollStanding], in radians, put it where it was never turned. */
    fun standingOn(axis: Axis, aim: Vec3, rollStanding: Double = rollRadians): Int = when {
        axis == Axis.ROLL -> roll ?: rollOf(rollStanding)
        else -> stepsOn(axis) ?: stepsOf(axis, aim)
    }

    companion object {
        val NONE = AnchorTurn()

        private const val RADIANS = PI / 180
        private const val QUARTER_TURN_DEGREES = 90.0
        private const val STEPS_ROUND = 24

        private fun yawOf(aim: Vec3): Double = atan2(-aim.x, aim.z)

        private fun pitchOf(aim: Vec3): Double = asin(aim.y.coerceIn(-1.0, 1.0))

        private fun stepsOf(axis: Axis, aim: Vec3): Int = when (axis) {
            Axis.YAW -> wrappedYaw((yawOf(aim) / RADIANS / axis.stepDegrees).roundToInt())
            Axis.PITCH -> (pitchOf(aim) / RADIANS / axis.stepDegrees).roundToInt()
            Axis.ROLL, Axis.EAST, Axis.UP, Axis.SOUTH -> 0
        }

        /** The next whole [stride] from [at], up where it [isOnward] and down where it is not. */
        private fun nextStride(at: Int, stride: Int, isOnward: Boolean): Int =
            if (isOnward) (Math.floorDiv(at, stride) + 1) * stride else -(Math.floorDiv(-at, stride) + 1) * stride

        private fun wrappedYaw(steps: Int): Int = Mth.positiveModulo(steps, STEPS_ROUND)

        /** Upside down is kept as reached, half a turn to the right or to the left, since track twists that way to get there. */
        private fun wrappedRoll(steps: Int): Int = when {
            steps > Axis.ROLL.mostSteps -> steps - 2 * Axis.ROLL.mostSteps
            steps < -Axis.ROLL.mostSteps -> steps + 2 * Axis.ROLL.mostSteps
            else -> steps
        }

        /** The steps of roll nearest [radians]. */
        fun rollOf(radians: Double): Int = wrappedRoll((radians / RADIANS / Axis.ROLL.stepDegrees).roundToInt())

        val CODEC: Codec<AnchorTurn> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.optionalFieldOf("yaw").forGetter { Optional.ofNullable(it.yaw) },
                Codec.INT.optionalFieldOf("pitch").forGetter { Optional.ofNullable(it.pitch) },
                Codec.INT.optionalFieldOf("roll").forGetter { Optional.ofNullable(it.roll) },
                Codec.INT.optionalFieldOf("east").forGetter { Optional.ofNullable(it.east) },
                Codec.INT.optionalFieldOf("up").forGetter { Optional.ofNullable(it.up) },
                Codec.INT.optionalFieldOf("south").forGetter { Optional.ofNullable(it.south) },
            ).apply(instance) { yaw, pitch, roll, east, up, south ->
                AnchorTurn(yaw.orElse(null), pitch.orElse(null), roll.orElse(null), east.orElse(null), up.orElse(null), south.orElse(null))
            }
        }
    }
}
