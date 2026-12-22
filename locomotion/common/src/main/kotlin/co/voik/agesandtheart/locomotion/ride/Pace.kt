package co.voik.agesandtheart.locomotion.ride

import com.mojang.serialization.Codec
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec

/**
 * The character of a ride, from its [compensation]: nothing is a perfectly smooth ride, every change of speed long and eased;
 * one is a rough one, creeping before it pulls away, its changes of speed sudden, leaning out on bends and shaking. Each
 * part of a ride reads it as suits that part.
 *
 * On the level a car creeps off at [creepSpeed], holds that for [creepTicks], pulls to [topSpeed] over [pullTicks] and runs
 * at it until it is time to stop, over [stopTicks]. Its motor answers a slope slowly, taking about [regainsSpeedIn] ticks to
 * win back speed a slope has given it or taken away, so it runs faster downhill and slower uphill.
 */
data class Pace(val compensation: Double) {
    private fun between(smooth: Double, rough: Double): Double = smooth + (rough - smooth) * compensation

    val creepSpeed: Double get() = CREEP_SPEED
    val topSpeed: Double get() = TOP_SPEED
    val regainsSpeedIn: Double get() = REGAINS_SPEED_IN
    val setOffTicks: Double get() = between(30.0, 20.0)
    val creepTicks: Double get() = between(0.0, 25.0)
    val pullTicks: Double get() = between(80.0, 35.0)
    val stopTicks: Double get() = between(80.0, 24.0)

    /** How sudden a change of speed is: none eased throughout, one at a steady rate begun and ended at once. */
    val suddenness: Double get() = compensation

    /** How far a car that does not swing leans out on a bend, as a share of the most it may. */
    val leansOutBy: Double get() = compensation

    /** How hard it shakes as it goes, as a share of the most it may. */
    val shakesBy: Double get() = compensation * compensation

    companion object {
        private const val CREEP_SPEED = 0.12
        private const val TOP_SPEED = 1.1
        private const val REGAINS_SPEED_IN = 40.0

        val SMOOTH = Pace(0.0)
        val ROUGH = Pace(1.0)

        /** How finely it is set, as a share. */
        const val STEP = 0.05

        fun of(compensation: Double): Pace = Pace((Math.round(compensation.coerceIn(0.0, 1.0) / STEP) * STEP))

        /**
         * The two paces a car once had, before compensation was a scale: both smooth, as a car is made, since the old rough
         * pace was only the faster.
         */
        private val BEFORE_A_SCALE = mapOf("gentle" to SMOOTH, "rough" to SMOOTH)

        private val AS_A_SCALE: Codec<Pace> = Codec.DOUBLE.xmap(::of, Pace::compensation)
        private val AS_ONE_OF_TWO: Codec<Pace> = Codec.STRING.xmap({ BEFORE_A_SCALE[it] ?: SMOOTH }, { if (it.compensation < 0.5) "gentle" else "rough" })

        val CODEC: Codec<Pace> = Codec.withAlternative(AS_A_SCALE, AS_ONE_OF_TWO)

        val STREAM_CODEC: StreamCodec<ByteBuf, Pace> = ByteBufCodecs.DOUBLE.map(::of, Pace::compensation)
    }
}
