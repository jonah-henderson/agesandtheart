package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.Locomotion
import io.netty.buffer.ByteBuf
import net.minecraft.core.Direction
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import java.util.Optional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Which side of the track each player has chosen for the car of the bogeys they place, on either side, until they hold one afresh. */
object BogeyTurns {
    /** The side chosen on level track, and on track running up. */
    data class Turns(val onLevelTrack: Direction? = null, val onUprightTrack: Direction? = null) {
        fun on(along: Direction.Axis): Direction? = if (along.isVertical) onUprightTrack else onLevelTrack

        fun with(side: Direction): Turns = if (side.axis.isVertical) copy(onLevelTrack = side) else copy(onUprightTrack = side)
    }

    private val NONE = Turns()
    private val chosen = ConcurrentHashMap<UUID, Turns>()

    fun of(player: Player): Turns = chosen[player.uuid] ?: NONE

    /** [side] chosen by [player], or with none, all they chose forgotten. */
    fun choose(player: Player, side: Direction?) {
        if (side == null) chosen.remove(player.uuid) else chosen[player.uuid] = of(player).with(side)
    }

    fun holdsABogey(player: Player): Boolean = InteractionHand.entries.any { player.getItemInHand(it).item is BogeyItem }
}

/** A player choosing the [side] of the track the cars of the bogeys they place are on; or with none, holding a bogey afresh. */
data class TurnBogeyPayload(val side: Optional<Direction>) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<TurnBogeyPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<TurnBogeyPayload> = CustomPacketPayload.Type(Locomotion.id("turn_bogey"))
        val STREAM_CODEC: StreamCodec<ByteBuf, TurnBogeyPayload> =
            ByteBufCodecs.optional(Direction.STREAM_CODEC).map(::TurnBogeyPayload, TurnBogeyPayload::side)

        fun handle(player: ServerPlayer, payload: TurnBogeyPayload) = BogeyTurns.choose(player, payload.side.orElse(null))
    }
}
