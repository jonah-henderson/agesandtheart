package co.voik.agesandtheart.content

import co.voik.agesandtheart.Constants
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3

/** "Blink me here", from a client that aimed a blink and let go of the key; checked again by [PhasmiumBlink.blink]. */
data class BlinkRequest(val feet: Vec3) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<BlinkRequest> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<BlinkRequest> = CustomPacketPayload.Type(
            Identifier.fromNamespaceAndPath(Constants.MOD_ID, "blink"),
        )

        val STREAM_CODEC: StreamCodec<ByteBuf, BlinkRequest> = Vec3.STREAM_CODEC.map(::BlinkRequest, BlinkRequest::feet)

        fun handle(player: ServerPlayer, request: BlinkRequest) = PhasmiumBlink.blink(player, request.feet)
    }
}
