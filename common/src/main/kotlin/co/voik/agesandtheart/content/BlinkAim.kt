package co.voik.agesandtheart.content

import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer

/**
 * "I am aiming a blink", said every [BEAT] ticks by a client while it is so, and passed on to whoever can see the
 * player ([BlinkAimSeen]).
 *
 * Said over and over rather than once at each end, so nobody is left showing an aim whose end they never heard of.
 */
data object BlinkAim : CustomPacketPayload {

    const val BEAT = 4

    val TYPE: CustomPacketPayload.Type<BlinkAim> = CustomPacketPayload.Type("blink_aim".location())

    val STREAM_CODEC: StreamCodec<ByteBuf, BlinkAim> = StreamCodec.unit(this)

    override fun type(): CustomPacketPayload.Type<BlinkAim> = TYPE

    fun handle(player: ServerPlayer, @Suppress("UNUSED_PARAMETER") aim: BlinkAim) {
        if (!PhasmiumBlink.canBlink(player)) return
        val seen = BlinkAimSeen(player.id)
        player.level().chunkSource.chunkMap.getPlayers(player.chunkPosition(), false)
            .filter { it !== player }
            .forEach { Services.NETWORK.sendToPlayer(it, seen) }
    }
}

/** That the player with the entity id [player] is aiming a blink, true for a beat and a little over. */
data class BlinkAimSeen(val player: Int) : CustomPacketPayload {

    override fun type(): CustomPacketPayload.Type<BlinkAimSeen> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<BlinkAimSeen> = CustomPacketPayload.Type("blink_aim_seen".location())

        val STREAM_CODEC: StreamCodec<ByteBuf, BlinkAimSeen> =
            ByteBufCodecs.VAR_INT.map(::BlinkAimSeen, BlinkAimSeen::player)
    }
}
