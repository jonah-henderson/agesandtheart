package co.voik.agesandtheart.desk

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec

/** How far an empty grammar guide is studied: its points, and how many fill it, which only the server's data says. */
data class GrammarProgress(val studied: Int, val full: Int) {

    val percent: Int get() = (studied * WHOLE / full.coerceAtLeast(1)).coerceIn(0, WHOLE)

    companion object {
        private const val WHOLE = 100

        val CODEC: Codec<GrammarProgress> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("studied").forGetter(GrammarProgress::studied),
                Codec.INT.fieldOf("full").forGetter(GrammarProgress::full),
            ).apply(instance, ::GrammarProgress)
        }

        val STREAM_CODEC: StreamCodec<ByteBuf, GrammarProgress> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GrammarProgress::studied,
            ByteBufCodecs.VAR_INT, GrammarProgress::full,
            ::GrammarProgress,
        )
    }
}
