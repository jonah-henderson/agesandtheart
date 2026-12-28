package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player

/** Opens the screen for helping line [lineId]'s car where it is stuck, or taking it apart. */
data class OfferRescuePayload(val lineId: Int) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<OfferRescuePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<OfferRescuePayload> = CustomPacketPayload.Type(Locomotion.id("offer_rescue"))
        val STREAM_CODEC: StreamCodec<ByteBuf, OfferRescuePayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, OfferRescuePayload::lineId,
            ::OfferRescuePayload,
        )

        /** Offers [player], sneaking, the screen for the car standing as blocks about [position]; passed where there is none. */
        fun offerAt(player: Player, position: BlockPos): InteractionResult {
            if (!player.isSecondaryUseActive) return InteractionResult.PASS
            val serverPlayer = player as? ServerPlayer ?: return InteractionResult.SUCCESS
            val level = serverPlayer.level()
            val line = RailLines.of(level).lineStandingAround(position, level) ?: return InteractionResult.PASS
            offer(serverPlayer, line.id)
            return InteractionResult.SUCCESS
        }

        /** Offers [player] the screen for line [lineId]'s car. */
        fun offer(player: ServerPlayer, lineId: Int) {
            Services.NETWORK.sendToPlayer(player, OfferRescuePayload(lineId))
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
            if (!level.mayInteract(player, BlockPos.containing(carIsAt))) return
            val told = when {
                !lines.isWithin(RESCUED_WITHIN, player.position(), line, level) -> "car_too_far"
                payload.isDeconstructing -> null.also { lines.deconstruct(line.id, level) }
                else -> lines.unstuck(line.id, level)
            }
            told?.let { player.sendOverlayMessage(CallButtonBlock.message(it)) }
        }

        /** How near the car a player must be to help it, in blocks. */
        private const val RESCUED_WITHIN = 10.0
    }
}
