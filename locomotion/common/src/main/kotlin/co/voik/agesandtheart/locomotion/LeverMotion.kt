package co.voik.agesandtheart.locomotion

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign

/** A lever of a car's panel: how far each way of its middle it goes, in notches, and how fast it moves between them. */
enum class Lever(val lowest: Int, val highest: Int, val notchesATick: Double) {
    /** Stop in the middle, [THROTTLE_NOTCHES] forward and as many back. */
    THROTTLE(-THROTTLE_NOTCHES, THROTTLE_NOTCHES, 1.0 / 5),

    /** Left, straight on and right, numbered as their steering is. */
    STEERING(0, 2, 1.0 / 6),
    ;

    fun clamped(notch: Int): Int = notch.coerceIn(lowest, highest)
}

/**
 * A lever moving from [from] toward the notch [toward] at its [Lever.notchesATick], from the tick [startedAt]. Where it
 * [movesTheCar], the car takes each notch it reaches on the way; otherwise it only shows the car's setting being reached.
 */
data class LeverMotion(val from: Double, val toward: Int, val startedAt: Long, val movesTheCar: Boolean) {

    fun positionAt(lever: Lever, time: Double): Double {
        val travelled = min(abs(toward - from), lever.notchesATick * maxOf(time - startedAt, 0.0))
        return from + sign(toward - from) * travelled
    }

    fun isDoneAt(lever: Lever, time: Double): Boolean = positionAt(lever, time) == toward.toDouble()

    /** The notch furthest along this motion it has reached at [time], or null where it has reached none since it set off. */
    fun notchReachedAt(lever: Lever, time: Double): Int? {
        val position = positionAt(lever, time)
        val isGoingUp = toward >= from
        val nearestBehind = if (isGoingUp) floor(position) else ceil(position)
        val isOnThisMotion = if (isGoingUp) nearestBehind >= from - NEAR_ENOUGH else nearestBehind <= from + NEAR_ENOUGH
        return if (isOnThisMotion) nearestBehind.toInt() else null
    }

    companion object {
        private const val NEAR_ENOUGH = 1e-6

        val CODEC: Codec<LeverMotion> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.DOUBLE.fieldOf("from").forGetter(LeverMotion::from),
                Codec.INT.fieldOf("toward").forGetter(LeverMotion::toward),
                Codec.LONG.fieldOf("started_at").forGetter(LeverMotion::startedAt),
                Codec.BOOL.fieldOf("moves_the_car").forGetter(LeverMotion::movesTheCar),
            ).apply(instance, ::LeverMotion)
        }

        /** Where a lever standing at [notch] unless [motion] moves it is at [time]. */
        fun positionOf(lever: Lever, notch: Int, motion: LeverMotion?, time: Double): Double = motion?.positionAt(lever, time) ?: notch.toDouble()

        /** The notch nearest [position], as a lever let go there settles into. */
        fun nearestNotch(lever: Lever, position: Double): Int = lever.clamped(position.roundToInt())
    }
}
