package co.voik.agesandtheart.age.word

import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec

/** What a page of a word is priced at before any paper's saving: the ink it demands, and how many units of cost it is. */
data class WordPrice(val ink: InkTier, val units: Int) {
    companion object {
        /** What a word the server never priced is taken to cost: the least any does. */
        val LEAST = WordPrice(InkTier.DEFAULT, 1)

        val STREAM_CODEC: StreamCodec<ByteBuf, WordPrice> = StreamCodec.composite(
            ByteBufCodecs.idMapper({ InkTier.entries[it] }, InkTier::ordinal), WordPrice::ink,
            ByteBufCodecs.VAR_INT, WordPrice::units,
            ::WordPrice,
        )
    }
}
