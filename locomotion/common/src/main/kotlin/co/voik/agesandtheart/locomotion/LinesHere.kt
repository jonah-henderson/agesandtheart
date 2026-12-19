package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.Payloads
import co.voik.agesandtheart.platform.Services
import co.voik.agesandtheart.locomotion.ride.RideClock
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.Level
import java.util.UUID

/** The track and every line in [dimension], sent to whoever is in it as they arrive and whenever either changes. */
data class LinesHerePayload(val dimension: ResourceKey<Level>, val network: TrackNetwork, val lines: List<RailLine>) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<LinesHerePayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<LinesHerePayload> = CustomPacketPayload.Type(Locomotion.id("lines_here"))
        val STREAM_CODEC: StreamCodec<ByteBuf, LinesHerePayload> = StreamCodec.composite(
            ResourceKey.streamCodec(Registries.DIMENSION), LinesHerePayload::dimension,
            ByteBufCodecs.fromCodec(TrackNetwork.CODEC), LinesHerePayload::network,
            ByteBufCodecs.fromCodec(RailLine.CODEC).apply(ByteBufCodecs.list()), LinesHerePayload::lines,
            ::LinesHerePayload,
        )
    }
}

/** Every payload the companion sends, for each loader to register; a clientbound one's handler is client code. */
object LocomotionPayloads {
    val ROUTES: List<Payloads.Route<*>> = listOf(
        Payloads.Clientbound(LinesHerePayload.TYPE, LinesHerePayload.STREAM_CODEC),
        Payloads.Clientbound(LayingPayload.TYPE, LayingPayload.STREAM_CODEC),
        Payloads.Serverbound(TurnAnchorPayload.TYPE, TurnAnchorPayload.STREAM_CODEC, TurnAnchorPayload::handle),
        Payloads.Serverbound(WorkControlPayload.TYPE, WorkControlPayload.STREAM_CODEC, WorkControlPayload::handle),
    )
}

/** Keeps each player told of the track and lines in the level they are in. */
object LinesTold {
    private data class Told(val dimension: ResourceKey<Level>, val trackRevision: Int, val linesRevision: Int)

    private val toldTo = mutableMapOf<UUID, Told>()

    fun tick(server: MinecraftServer) {
        toldTo.keys.removeIf { server.playerList.getPlayer(it) == null }
        for (player in server.playerList.players) {
            val lines = RailLines.of(player.level())
            val tracks = Tracks.of(player.level())
            val now = Told(player.level().dimension(), tracks.revision, lines.revision)
            if (toldTo.put(player.uuid, now) == now) continue
            Services.NETWORK.sendToPlayer(player, LinesHerePayload(now.dimension, tracks.network, lines.all))
        }
    }

    fun forget() = toldTo.clear()
}

/** What a client has been told of the track and lines about it, and the steady time it draws them by. */
object LinesSeen {
    private val seen = mutableMapOf<ResourceKey<Level>, Map<Int, RailLine>>()
    private val networks = mutableMapOf<ResourceKey<Level>, TrackNetwork>()

    /** Each span's track as last measured, kept while the span is laid the same. */
    private val spans = mutableMapOf<ResourceKey<Level>, Map<Link, Track>>()

    var clock = RideClock()
        private set

    fun line(level: Level, id: Int): RailLine? = seen[level.dimension()]?.get(id)

    fun linesIn(level: Level): List<RailLine> = seen[level.dimension()]?.values?.toList().orEmpty()

    fun networkIn(level: Level): TrackNetwork = networks[level.dimension()] ?: TrackNetwork.EMPTY

    /** The spans [anchor] begins in [level], and the track along each. */
    fun spansFrom(level: Level, anchor: BlockPos): List<Pair<Link, Track>> {
        val network = networks[level.dimension()] ?: return emptyList()
        val measured = spans[level.dimension()].orEmpty()
        return network.linksFrom(anchor).mapNotNull { link -> measured[link]?.let { link to it } }
    }

    /** A track already known is kept, since it has been measured. */
    fun received(payload: LinesHerePayload) {
        val known = seen[payload.dimension].orEmpty()
        seen[payload.dimension] = payload.lines.associate { line ->
            val sameTrack = known[line.id]?.track?.takeIf { it.points == line.track.points }
            line.id to if (sameTrack != null) line.copy(track = sameTrack) else line
        }
        networks[payload.dimension] = payload.network
        val knownSpans = spans[payload.dimension].orEmpty()
        spans[payload.dimension] = payload.network.links.associateWith { link ->
            val points = payload.network.pointsOf(link)
            knownSpans[link]?.takeIf { it.points == points } ?: Track(points)
        }
    }

    fun forget() {
        seen.clear()
        networks.clear()
        spans.clear()
        clock = RideClock()
    }
}
