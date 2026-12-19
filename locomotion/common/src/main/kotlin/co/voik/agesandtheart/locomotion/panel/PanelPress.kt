package co.voik.agesandtheart.locomotion.panel

import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec

/** A press on the control whose far left cell is at [column] and [row], on its [button]. */
data class PanelPress(val column: Int, val row: Int, val button: Int) {
    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, PanelPress> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, PanelPress::column,
            ByteBufCodecs.VAR_INT, PanelPress::row,
            ByteBufCodecs.VAR_INT, PanelPress::button,
            ::PanelPress,
        )
    }
}
