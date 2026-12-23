package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer

/**
 * Opens the screen for helping line [lineId]'s car where it is stuck: [isStuck] where it stands at rest at no dock, and
 * [hasADockFree] where it has somewhere to be sent back to; where it has not, it can only be taken apart.
 */
data class OfferRescuePayload(val lineId: Int, val isStuck: Boolean, val hasADockFree: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<OfferRescuePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<OfferRescuePayload> = CustomPacketPayload.Type(Locomotion.id("offer_rescue"))
        val STREAM_CODEC: StreamCodec<ByteBuf, OfferRescuePayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, OfferRescuePayload::lineId,
            ByteBufCodecs.BOOL, OfferRescuePayload::isStuck,
            ByteBufCodecs.BOOL, OfferRescuePayload::hasADockFree,
            ::OfferRescuePayload,
        )

        /** Offers [player] the screen for line [lineId]'s car, as it stands now. */
        fun offer(player: ServerPlayer, lineId: Int) {
            val level = player.level()
            val lines = RailLines.of(level)
            val line = lines[lineId] ?: return
            val isStuck = line.isAtRest(level.gameTime.toDouble()) && lines.dockStoodAt(line, level) == null
            Services.NETWORK.sendToPlayer(player, OfferRescuePayload(lineId, isStuck, isStuck && lines.hasADockFree(line, level)))
        }
    }
}

/** A player getting line [lineId]'s car unstuck from its screen, or where [isDeconstructing], taking it apart. */
data class RescueCarPayload(val lineId: Int, val isDeconstructing: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<RescueCarPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<RescueCarPayload> = CustomPacketPayload.Type(Locomotion.id("rescue_car"))
        val STREAM_CODEC: StreamCodec<ByteBuf, RescueCarPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, RescueCarPayload::lineId,
            ByteBufCodecs.BOOL, RescueCarPayload::isDeconstructing,
            ::RescueCarPayload,
        )

        /** Only from someone near the car, where they may work blocks; told what came of it. */
        fun handle(player: ServerPlayer, payload: RescueCarPayload) {
            val level = player.level()
            val lines = RailLines.of(level)
            val line = lines[payload.lineId] ?: return
            val carIsAt = line.poseAt(level.gameTime.toDouble()).placeFromFloor()
            val isNear = player.position().distanceToSqr(carIsAt) < RESCUED_WITHIN * RESCUED_WITHIN
            if (!isNear || !level.mayInteract(player, BlockPos.containing(carIsAt))) return
            val rescued = if (payload.isDeconstructing) lines.deconstruct(line.id, level) else lines.unstuck(line.id, level)
            rescued.key?.let { player.sendOverlayMessage(CallButtonBlock.message(it)) }
        }

        /** How near the car a player must be to help it, in blocks. */
        private const val RESCUED_WITHIN = 10.0
    }
}
