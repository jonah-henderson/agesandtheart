package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.TurnBogeyPayload
import co.voik.agesandtheart.locomotion.cargo.CargoStationsPayload
import co.voik.agesandtheart.locomotion.cargo.SetCargoStationPayload
import co.voik.agesandtheart.Payloads
import co.voik.agesandtheart.platform.Services
import co.voik.agesandtheart.locomotion.body.CarBodyPiecePayload
import co.voik.agesandtheart.locomotion.body.WantCarBodyPayload
import co.voik.agesandtheart.locomotion.ride.RideClock
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackPoint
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
            ByteBufCodecs.fromCodecTrusted(TrackNetwork.CODEC), LinesHerePayload::network,
            ByteBufCodecs.fromCodecTrusted(RailLine.CODEC).apply(ByteBufCodecs.list()), LinesHerePayload::lines,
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
        Payloads.Serverbound(SwitchSidePayload.TYPE, SwitchSidePayload.STREAM_CODEC, SwitchSidePayload::handle),
        Payloads.Serverbound(LayingModePayload.TYPE, LayingModePayload.STREAM_CODEC, LayingModePayload::handle),
        Payloads.Serverbound(PlaceHeldPreviewPayload.TYPE, PlaceHeldPreviewPayload.STREAM_CODEC, PlaceHeldPreviewPayload::handle),
        Payloads.Serverbound(SquaringPayload.TYPE, SquaringPayload.STREAM_CODEC, SquaringPayload::handle),
        Payloads.Serverbound(MineSpanPayload.TYPE, MineSpanPayload.STREAM_CODEC, MineSpanPayload::handle),
        Payloads.Serverbound(TurnBogeyPayload.TYPE, TurnBogeyPayload.STREAM_CODEC, TurnBogeyPayload::handle),
        Payloads.Serverbound(WorkPanelPayload.TYPE, WorkPanelPayload.STREAM_CODEC, WorkPanelPayload::handle),
        Payloads.Clientbound(ChooseStopPayload.TYPE, ChooseStopPayload.STREAM_CODEC),
        Payloads.Serverbound(GoToStopPayload.TYPE, GoToStopPayload.STREAM_CODEC, GoToStopPayload::handle),
        Payloads.Clientbound(ChoosePriorityPayload.TYPE, ChoosePriorityPayload.STREAM_CODEC),
        Payloads.Clientbound(ChooseSpeedLimitPayload.TYPE, ChooseSpeedLimitPayload.STREAM_CODEC),
        Payloads.Clientbound(ChooseCompensationPayload.TYPE, ChooseCompensationPayload.STREAM_CODEC),
        Payloads.Serverbound(SetPriorityPayload.TYPE, SetPriorityPayload.STREAM_CODEC, SetPriorityPayload::handle),
        Payloads.Serverbound(SetSpeedLimitPayload.TYPE, SetSpeedLimitPayload.STREAM_CODEC, SetSpeedLimitPayload::handle),
        Payloads.Serverbound(SetCompensationPayload.TYPE, SetCompensationPayload.STREAM_CODEC, SetCompensationPayload::handle),
        Payloads.Clientbound(OfferRescuePayload.TYPE, OfferRescuePayload.STREAM_CODEC),
        Payloads.Serverbound(RescueCarPayload.TYPE, RescueCarPayload.STREAM_CODEC, RescueCarPayload::handle),
        Payloads.Clientbound(OpenAnchorPayload.TYPE, OpenAnchorPayload.STREAM_CODEC),
        Payloads.Serverbound(SetAnchorKindPayload.TYPE, SetAnchorKindPayload.STREAM_CODEC, SetAnchorKindPayload::handle),
        Payloads.Serverbound(SetStopPayload.TYPE, SetStopPayload.STREAM_CODEC, SetStopPayload::handle),
        Payloads.Serverbound(SetOrientationBoundaryPayload.TYPE, SetOrientationBoundaryPayload.STREAM_CODEC, SetOrientationBoundaryPayload::handle),
        Payloads.Serverbound(DetectCarPayload.TYPE, DetectCarPayload.STREAM_CODEC, DetectCarPayload::handle),
        Payloads.Clientbound(CarDetectedPayload.TYPE, CarDetectedPayload.STREAM_CODEC),
        Payloads.Serverbound(MakeCarPayload.TYPE, MakeCarPayload.STREAM_CODEC, MakeCarPayload::handle),
        Payloads.Serverbound(MarkSceneryPayload.TYPE, MarkSceneryPayload.STREAM_CODEC, MarkSceneryPayload::handle),
        Payloads.Serverbound(ClearSceneryPayload.TYPE, ClearSceneryPayload.STREAM_CODEC, ClearSceneryPayload::handle),
        Payloads.Serverbound(WantSceneryPayload.TYPE, WantSceneryPayload.STREAM_CODEC, WantSceneryPayload::handle),
        Payloads.Clientbound(SceneryPayload.TYPE, SceneryPayload.STREAM_CODEC),
        Payloads.Clientbound(EditPanelPayload.TYPE, EditPanelPayload.STREAM_CODEC),
        Payloads.Serverbound(SetPanelPayload.TYPE, SetPanelPayload.STREAM_CODEC, SetPanelPayload::handle),
        Payloads.Clientbound(EditCarPanelPayload.TYPE, EditCarPanelPayload.STREAM_CODEC),
        Payloads.Serverbound(SetCarPanelPayload.TYPE, SetCarPanelPayload.STREAM_CODEC, SetCarPanelPayload::handle),
        Payloads.Serverbound(WantCarBodyPayload.TYPE, WantCarBodyPayload.STREAM_CODEC, WantCarBodyPayload::handle),
        Payloads.Clientbound(CarBodyPiecePayload.TYPE, CarBodyPiecePayload.STREAM_CODEC),
        Payloads.Clientbound(CargoStationsPayload.TYPE, CargoStationsPayload.STREAM_CODEC),
        Payloads.Serverbound(SetCargoStationPayload.TYPE, SetCargoStationPayload.STREAM_CODEC, SetCargoStationPayload::handle),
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

    /** The transfers [anchor] begins in [level], each as a straight way across. */
    fun transfersFrom(level: Level, anchor: BlockPos): List<Track> {
        val network = networks[level.dimension()] ?: return emptyList()
        return network.transfers.filter { it.from.anchor == anchor }.map { transfer ->
            val from = network.pointOf(transfer.from.anchor)
            val to = network.pointOf(transfer.to.anchor)
            val across = to.subtract(from).normalize()
            Track(listOf(TrackPoint(from, across, 0.0), TrackPoint(to, across, 0.0)))
        }
    }

    /** A track already known is kept, since it has been measured. */
    fun received(payload: LinesHerePayload) {
        val known = seen[payload.dimension].orEmpty()
        fun keptMeasured(leg: Leg, before: List<Leg>): Leg {
            val sameTrack = before.firstOrNull { it.track.points == leg.track.points }?.track
            return if (sameTrack != null) leg.copy(track = sameTrack) else leg
        }
        seen[payload.dimension] = payload.lines.associate { line ->
            val before = known[line.id]?.legs.orEmpty()
            line.id to line.copy(legs = line.legs.map { keptMeasured(it, before) })
        }
        networks[payload.dimension]?.let(payload.network::keepingTheTracksOf)
        networks[payload.dimension] = payload.network
        val knownSpans = spans[payload.dimension].orEmpty()
        spans[payload.dimension] = payload.network.links.associateWith { link ->
            val track = payload.network.spanTrackOf(link)
            knownSpans[link]?.takeIf { it.points == track.points } ?: track
        }
    }

    fun forget() {
        seen.clear()
        networks.clear()
        spans.clear()
        clock = RideClock()
    }
}
