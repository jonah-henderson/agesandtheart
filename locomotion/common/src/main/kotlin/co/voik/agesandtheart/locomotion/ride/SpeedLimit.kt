package co.voik.agesandtheart.locomotion.ride

import com.mojang.serialization.Codec
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import java.util.Optional
import kotlin.math.roundToInt

/** The most a car may go, in half blocks a second, from [SLOWEST] to [FASTEST]: never exceeded, downhill included. */
data class SpeedLimit(val halfBlocksPerSecond: Int) {
    val blocksPerSecond: Double get() = halfBlocksPerSecond / HALVES

    val blocksPerTick: Double get() = blocksPerSecond / TICKS_A_SECOND

    companion object {
        const val SLOWEST = 1
        const val FASTEST = 40
        private const val HALVES = 2.0
        private const val TICKS_A_SECOND = 20.0

        /** The limit nearest [blocksPerSecond], where that is a whole number of halves within those a limit may be. */
        fun of(blocksPerSecond: Double): SpeedLimit? {
            val halves = blocksPerSecond * HALVES
            val isAWholeHalf = kotlin.math.abs(halves - halves.roundToInt()) < 1.0e-6
            return halves.roundToInt().takeIf { isAWholeHalf && it in SLOWEST..FASTEST }?.let(::SpeedLimit)
        }

        val CODEC: Codec<SpeedLimit> = Codec.intRange(SLOWEST, FASTEST).xmap(::SpeedLimit, SpeedLimit::halfBlocksPerSecond)

        private val STREAM_CODEC: StreamCodec<ByteBuf, SpeedLimit> =
            ByteBufCodecs.VAR_INT.map({ halves -> SpeedLimit(halves.coerceIn(SLOWEST, FASTEST)) }, SpeedLimit::halfBlocksPerSecond)

        /** A limit, or none. */
        val OPTIONAL_STREAM_CODEC: StreamCodec<ByteBuf, Optional<SpeedLimit>> = ByteBufCodecs.optional(STREAM_CODEC)
    }
}
