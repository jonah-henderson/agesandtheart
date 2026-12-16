package co.voik.agesandtheart.content

import co.voik.agesandtheart.Constants
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier

/** That the player with the entity id [player] began or stopped hovering on arc crystal boots ([ArcHover]). */
data class ArcHoverPayload(val player: Int, val hovering: Boolean) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<ArcHoverPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<ArcHoverPayload> = CustomPacketPayload.Type(
            Identifier.fromNamespaceAndPath(Constants.MOD_ID, "arc_hover"),
        )

        val STREAM_CODEC: StreamCodec<ByteBuf, ArcHoverPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ArcHoverPayload::player,
            ByteBufCodecs.BOOL, ArcHoverPayload::hovering,
            ::ArcHoverPayload,
        )
    }
}
