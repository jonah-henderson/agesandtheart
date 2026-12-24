package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import java.util.Optional

/**
 * Where a player is laying track from, if anywhere, how the anchor they would place next is turned, and whether the next span
 * leaves by the other side from the free one: sent as any changes.
 */
data class LayingPayload(val from: Optional<BlockPos>, val nextTurn: AnchorTurn, val leavesByTheOtherSide: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<LayingPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LayingPayload> = CustomPacketPayload.Type(Locomotion.id("laying"))
        val STREAM_CODEC: StreamCodec<ByteBuf, LayingPayload> = StreamCodec.composite(
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), LayingPayload::from,
            ByteBufCodecs.fromCodec(AnchorTurn.CODEC), LayingPayload::nextTurn,
            ByteBufCodecs.BOOL, LayingPayload::leavesByTheOtherSide,
            ::LayingPayload,
        )
    }
}

/** Whether a player holds the key that squares the anchors they lay to the world: sent as it changes. */
data class SquaringPayload(val isHeld: Boolean) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SquaringPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SquaringPayload> = CustomPacketPayload.Type(Locomotion.id("squaring"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SquaringPayload> = ByteBufCodecs.BOOL.map(::SquaringPayload, SquaringPayload::isHeld)

        fun handle(player: ServerPlayer, payload: SquaringPayload) = TrackLaying.setSquaring(player, payload.isHeld)
    }
}

/** A player laying track switching the side of its anchor their next span leaves by. */
data object SwitchSidePayload : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SwitchSidePayload> = TYPE

    val TYPE: CustomPacketPayload.Type<SwitchSidePayload> = CustomPacketPayload.Type(Locomotion.id("switch_side"))
    val STREAM_CODEC: StreamCodec<ByteBuf, SwitchSidePayload> = StreamCodec.unit(SwitchSidePayload)

    /** Only from a player holding track. */
    fun handle(player: ServerPlayer, payload: SwitchSidePayload) {
        if (TrackItem.gaugeHeldBy(player) != null) TrackLaying.switchSide(player)
    }
}

/** A player choosing how their clicks lay track. */
data class LayingModePayload(val mode: LayingMode) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<LayingModePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LayingModePayload> = CustomPacketPayload.Type(Locomotion.id("laying_mode"))
        val STREAM_CODEC: StreamCodec<ByteBuf, LayingModePayload> = LayingMode.STREAM_CODEC.map(::LayingModePayload, LayingModePayload::mode)

        fun handle(player: ServerPlayer, payload: LayingModePayload) = TrackLaying.setMode(player, payload.mode)
    }
}

/** A player turning [anchor] to [turn], or with no anchor, turning the one they would place next. */
data class TurnAnchorPayload(val anchor: Optional<BlockPos>, val turn: AnchorTurn) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<TurnAnchorPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<TurnAnchorPayload> = CustomPacketPayload.Type(Locomotion.id("turn_anchor"))
        val STREAM_CODEC: StreamCodec<ByteBuf, TurnAnchorPayload> = StreamCodec.composite(
            ByteBufCodecs.optional(BlockPos.STREAM_CODEC), TurnAnchorPayload::anchor,
            ByteBufCodecs.fromCodec(AnchorTurn.CODEC), TurnAnchorPayload::turn,
            ::TurnAnchorPayload,
        )

        /** Only from a player holding track who may build there, and only an anchor within their reach. */
        fun handle(player: ServerPlayer, payload: TurnAnchorPayload) {
            if (TrackItem.gaugeHeldBy(player) == null) return
            val anchor = payload.anchor.orElse(null) ?: return TrackLaying.turnNext(player, payload.turn)
            val level = player.level()
            val mayTurnIt = player.isWithinBlockInteractionRange(anchor, REACH_ALLOWANCE) &&
                TrackItem.isAnAnchor(level, anchor) &&
                player.abilities.mayBuild &&
                level.mayInteract(player, anchor)
            if (mayTurnIt) Tracks.of(level).turn(anchor, payload.turn, level)
        }

        /** How far past their reach a player's turn is still taken, for the movement between their seeing and the server's. */
        private const val REACH_ALLOWANCE = 1.0
    }
}
