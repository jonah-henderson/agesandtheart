package co.voik.agesandtheart.content

import co.voik.agesandtheart.location
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.world.phys.Vec3

/**
 * That a blink's portals have begun to open, both facing [yaw]: at once on [player], an entity id, who goes into it
 * from about [from], and [PhasmiumBlink.EXIT_FOLLOWS_BY_TICKS] later over [feet], where they come out as it begins.
 */
data class BlinkPortalOpened(val player: Int, val from: Vec3, val feet: Vec3, val yaw: Float) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<BlinkPortalOpened> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<BlinkPortalOpened> = CustomPacketPayload.Type("blink_portal".location())

        val STREAM_CODEC: StreamCodec<ByteBuf, BlinkPortalOpened> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, BlinkPortalOpened::player,
            Vec3.STREAM_CODEC, BlinkPortalOpened::from,
            Vec3.STREAM_CODEC, BlinkPortalOpened::feet,
            ByteBufCodecs.FLOAT, BlinkPortalOpened::yaw,
            ::BlinkPortalOpened,
        )
    }
}
