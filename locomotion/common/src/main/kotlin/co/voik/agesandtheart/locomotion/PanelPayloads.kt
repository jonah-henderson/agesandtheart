package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.panel.PanelAbilities
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer

/** Opens the editor of the panel at [panel], showing what it carries now. */
data class EditPanelPayload(val panel: BlockPos, val layout: PanelLayout) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<EditPanelPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditPanelPayload> = CustomPacketPayload.Type(Locomotion.id("edit_panel"))
        val STREAM_CODEC: StreamCodec<ByteBuf, EditPanelPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, EditPanelPayload::panel,
            ByteBufCodecs.fromCodec(PanelLayout.CODEC), EditPanelPayload::layout,
            ::EditPanelPayload,
        )
    }
}

/** A player setting what the panel at [panel] carries, from its editor. */
data class SetPanelPayload(val panel: BlockPos, val layout: PanelLayout) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetPanelPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetPanelPayload> = CustomPacketPayload.Type(Locomotion.id("set_panel"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetPanelPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SetPanelPayload::panel,
            ByteBufCodecs.fromCodec(PanelLayout.CODEC), SetPanelPayload::layout,
            ::SetPanelPayload,
        )

        /** How far beyond their reach a player may still be from a panel whose editor they close. */
        private const val REACH_TO_SPARE = 2.0

        /** Only for a panel within the player's reach, where they may work blocks, and only controls that fit and apply to the car it is part of. */
        fun handle(player: ServerPlayer, payload: SetPanelPayload) {
            val level = player.level()
            val mayWorkIt = player.isWithinBlockInteractionRange(payload.panel, REACH_TO_SPARE) && level.mayInteract(player, payload.panel)
            if (!mayWorkIt) return
            val panel = level.getBlockEntity(payload.panel) as? InstrumentPanelBlockEntity ?: return
            val lines = RailLines.of(level)
            val line = lines.lineStandingAround(payload.panel, level)
            panel.carry(payload.layout.tidied(line?.let { lines.abilitiesOf(it, level) } ?: PanelAbilities.ANY_CAR))
            if (line != null) lines.cellStoodAt(line, payload.panel, level)?.let { lines.setPanel(line.id, it, payload.layout) }
        }
    }
}
