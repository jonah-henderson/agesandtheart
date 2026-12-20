package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.StopSettings
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer

/** Opens the screen of the dock at [dock], showing what it says of itself now. */
data class EditStopPayload(val dock: BlockPos, val stop: StopSettings) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<EditStopPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditStopPayload> = CustomPacketPayload.Type(Locomotion.id("edit_stop"))
        val STREAM_CODEC: StreamCodec<ByteBuf, EditStopPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, EditStopPayload::dock,
            ByteBufCodecs.fromCodec(StopSettings.CODEC), EditStopPayload::stop,
            ::EditStopPayload,
        )
    }
}

/** A player setting what the dock at [dock] says of itself, from its screen. */
data class SetStopPayload(val dock: BlockPos, val stop: StopSettings) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetStopPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetStopPayload> = CustomPacketPayload.Type(Locomotion.id("set_stop"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetStopPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SetStopPayload::dock,
            ByteBufCodecs.fromCodec(StopSettings.CODEC), SetStopPayload::stop,
            ::SetStopPayload,
        )

        /** How far beyond their reach a player may still be from a dock whose screen they close. */
        private const val REACH_TO_SPARE = 2.0

        /** Only for a dock within the player's reach, where they may work blocks. */
        fun handle(player: ServerPlayer, payload: SetStopPayload) {
            val level = player.level()
            val isADock = DockBlock.exitSideOf(level.getBlockState(payload.dock)) != null
            val mayWorkIt = player.isWithinBlockInteractionRange(payload.dock, REACH_TO_SPARE) && level.mayInteract(player, payload.dock)
            if (isADock && mayWorkIt) Docks.setStop(level, payload.dock, payload.stop)
        }
    }
}

/** A player making what is built in the box of the dock at [dock] a car, from its screen. */
data class MakeCarPayload(val dock: BlockPos) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<MakeCarPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<MakeCarPayload> = CustomPacketPayload.Type(Locomotion.id("make_car"))
        val STREAM_CODEC: StreamCodec<ByteBuf, MakeCarPayload> = BlockPos.STREAM_CODEC.map(::MakeCarPayload, MakeCarPayload::dock)

        private const val REACH_TO_SPARE = 2.0

        /** Only at a dock within the player's reach, where they may work blocks; they are told how it went. */
        fun handle(player: ServerPlayer, payload: MakeCarPayload) {
            val level = player.level()
            val isADock = DockBlock.exitSideOf(level.getBlockState(payload.dock)) != null
            val mayWorkIt = player.isWithinBlockInteractionRange(payload.dock, REACH_TO_SPARE) && level.mayInteract(player, payload.dock)
            if (!isADock || !mayWorkIt) return
            val refusal = MakingACar.at(payload.dock, level)
            val message = refusal?.let { CallButtonBlock.message("cannot_make.${it.reason}", *it.about) } ?: CallButtonBlock.message("car_made")
            player.sendOverlayMessage(message)
        }
    }
}

/** Opens the screen of the anchor at [anchor], which shows a car on a line through it standing there. */
data class ShowCarPayload(val anchor: BlockPos) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<ShowCarPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<ShowCarPayload> = CustomPacketPayload.Type(Locomotion.id("show_car"))
        val STREAM_CODEC: StreamCodec<ByteBuf, ShowCarPayload> = BlockPos.STREAM_CODEC.map(::ShowCarPayload, ShowCarPayload::anchor)
    }
}
