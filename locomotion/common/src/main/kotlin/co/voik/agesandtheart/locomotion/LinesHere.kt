package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.Payloads
import co.voik.agesandtheart.platform.Services
import co.voik.agesandtheart.locomotion.ride.RideClock
import io.netty.buffer.ByteBuf
import net.minecraft.core.registries.Registries
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.Level
import java.util.UUID

/** Every line in [dimension], sent to whoever is in it as they arrive and whenever one changes. */
data class LinesHerePayload(val dimension: ResourceKey<Level>, val lines: List<RailLine>) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<LinesHerePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LinesHerePayload> = CustomPacketPayload.Type(Locomotion.id("lines_here"))
        val STREAM_CODEC: StreamCodec<ByteBuf, LinesHerePayload> = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), LinesHerePayload::dimension,
            ByteBufCodecs.fromCodec(RailLine.CODEC).apply(ByteBufCodecs.list()), LinesHerePayload::lines,
            ::LinesHerePayload,
        )
    }
}

/** Every payload the companion sends, for each loader to register; a clientbound one's handler is client code. */
object LocomotionPayloads {
    val ROUTES: List<Payloads.Route<*>> = listOf(Payloads.Clientbound(LinesHerePayload.TYPE, LinesHerePayload.STREAM_CODEC))
}

/** Keeps each player told of the lines in the level they are in. */
object LinesTold {
    private data class Told(val dimension: ResourceKey<Level>, val revision: Int)

    private val toldTo = mutableMapOf<UUID, Told>()

    fun tick(server: MinecraftServer) {
        toldTo.keys.removeIf { server.playerList.getPlayer(it) == null }
        for (player in server.playerList.players) {
            val lines = RailLines.of(player.level())
            val now = Told(player.level().dimension(), lines.revision)
            if (toldTo.put(player.uuid, now) == now) continue
            Services.NETWORK.sendToPlayer(player, LinesHerePayload(now.dimension, lines.all))
        }
    }

    fun forget() = toldTo.clear()
}

/** What a client has been told of the lines about it, and the steady time it draws them by. */
object LinesSeen {
    private val seen = mutableMapOf<ResourceKey<Level>, Map<Int, RailLine>>()

    var clock = RideClock()
        private set

    fun line(level: Level, id: Int): RailLine? = seen[level.dimension()]?.get(id)

    /** A track already known is kept, since it has been measured. */
    fun received(payload: LinesHerePayload) {
        val known = seen[payload.dimension].orEmpty()
        seen[payload.dimension] = payload.lines.associate { line ->
            val sameTrack = known[line.id]?.track?.takeIf { it.anchors == line.track.anchors }
            line.id to if (sameTrack != null) line.copy(track = sameTrack) else line
        }
    }

    fun forget() {
        seen.clear()
        clock = RideClock()
    }
}
