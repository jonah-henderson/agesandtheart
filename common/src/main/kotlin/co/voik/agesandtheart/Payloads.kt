package co.voik.agesandtheart

import co.voik.agesandtheart.content.ArcHoverPayload
import co.voik.agesandtheart.content.BlinkAim
import co.voik.agesandtheart.content.BlinkAimSeen
import co.voik.agesandtheart.content.BlinkPortalOpened
import co.voik.agesandtheart.content.BlinkRequest
import co.voik.agesandtheart.age.consequence.SpinningCompassesPayload
import co.voik.agesandtheart.age.consequence.MotesPayload
import co.voik.agesandtheart.age.consequence.GravityPayload
import co.voik.agesandtheart.age.consequence.TearsPayload
import co.voik.agesandtheart.age.cataclysm.CataclysmPayload
import co.voik.agesandtheart.age.phenomena.BlizzardPayload
import co.voik.agesandtheart.age.phenomena.DelugePayload
import co.voik.agesandtheart.age.phenomena.FogPayload
import co.voik.agesandtheart.age.phenomena.GalePayload
import co.voik.agesandtheart.age.phenomena.MeteorSplashPayload
import co.voik.agesandtheart.age.phenomena.StormSightingsPayload
import co.voik.agesandtheart.age.word.LearnedWordsPayload
import co.voik.agesandtheart.age.word.LexiconPayload
import co.voik.agesandtheart.book.BookStandAskPayload
import co.voik.agesandtheart.book.BookFinderFetchPayload
import co.voik.agesandtheart.book.BookFinderListPayload
import co.voik.agesandtheart.book.LinkEnded
import co.voik.agesandtheart.book.LinkFromAnOpenBook
import co.voik.agesandtheart.book.LinkRequest
import co.voik.agesandtheart.book.Linking
import co.voik.agesandtheart.book.panel.PanelChunkPayload
import co.voik.agesandtheart.book.panel.PanelWeatherPayload
import co.voik.agesandtheart.book.panel.PanelChunksWanted
import co.voik.agesandtheart.book.panel.PanelCloseRequest
import co.voik.agesandtheart.book.panel.PanelDeclined
import co.voik.agesandtheart.book.panel.PanelOfAnEnd
import co.voik.agesandtheart.book.panel.PanelLevelPayload
import co.voik.agesandtheart.book.panel.PanelMapChunkPayload
import co.voik.agesandtheart.book.panel.PanelMapPayload
import co.voik.agesandtheart.book.panel.PanelMapRequest
import co.voik.agesandtheart.book.panel.PanelMapViews
import co.voik.agesandtheart.book.panel.PanelOpenRequest
import co.voik.agesandtheart.book.panel.PanelViews
import co.voik.agesandtheart.desk.ArchiveCommands
import co.voik.agesandtheart.desk.ArchivePricesPayload
import co.voik.agesandtheart.desk.ArchiveStockPayload
import co.voik.agesandtheart.desk.ArchiveSyncPayload
import co.voik.agesandtheart.desk.ArchiveWritePayload
import co.voik.agesandtheart.desk.ArchiveWithdrawPayload
import co.voik.agesandtheart.book.BookbinderRenamePayload
import co.voik.agesandtheart.desk.DeskBindPayload
import co.voik.agesandtheart.desk.DeskCommands
import co.voik.agesandtheart.desk.DeskNoticePayload
import co.voik.agesandtheart.desk.DeskSyncPayload
import co.voik.agesandtheart.desk.TunerProposalPayload
import co.voik.agesandtheart.desk.DeskTemplatePayload
import co.voik.agesandtheart.content.NotebookSelectPayload
import co.voik.agesandtheart.book.BookHeldOpen
import co.voik.agesandtheart.book.LecternBookPayload
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.StreamCodec
import co.voik.agesandtheart.worldgen.fissure.FallResumedPayload
import co.voik.agesandtheart.station.MachineFillPayload
import co.voik.agesandtheart.optics.CarriedShinePayload
import co.voik.agesandtheart.optics.LightStationNamePayload
import co.voik.agesandtheart.optics.LightStationPayload
import co.voik.agesandtheart.optics.LightStationRidePayload
import co.voik.agesandtheart.optics.LightStations
import co.voik.agesandtheart.optics.SeenConduitsPayload
import co.voik.agesandtheart.station.MachineRecipeLists
import co.voik.agesandtheart.station.MachineCatalogPayload
import co.voik.agesandtheart.age.consequence.ChargedCreaturePayload
import co.voik.agesandtheart.age.consequence.TemptationsHerePayload
import co.voik.agesandtheart.station.MachineRecipesPayload
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer

/**
 * Every payload the mod sends, in the order each loader registers them, with the server's handler for each
 * one a client sends.
 *
 * A clientbound payload's handler is client code, so it is listed in `client/ClientPayloads` instead, where a
 * dedicated server never loads it. A change to a codec or to what a handler means needs NeoForge's
 * `PAYLOAD_VERSION` bumped.
 */
object Payloads {
    /** One payload's type and codec, and which way it travels. */
    sealed class Route<T : CustomPacketPayload>(
        val type: CustomPacketPayload.Type<T>,
        val codec: StreamCodec<in RegistryFriendlyByteBuf, T>,
    )

    /** Sent by the server, and received by a client's handler in `ClientPayloads`. */
    class Clientbound<T : CustomPacketPayload>(
        type: CustomPacketPayload.Type<T>,
        codec: StreamCodec<in RegistryFriendlyByteBuf, T>,
    ) : Route<T>(type, codec)

    /** Sent by a client, and handled on the server thread by [handle]. */
    class Serverbound<T : CustomPacketPayload>(
        type: CustomPacketPayload.Type<T>,
        codec: StreamCodec<in RegistryFriendlyByteBuf, T>,
        val handle: (ServerPlayer, T) -> Unit,
    ) : Route<T>(type, codec)

    val ROUTES: List<Route<*>> = listOf(
        Clientbound(LexiconPayload.TYPE, LexiconPayload.STREAM_CODEC),
        Clientbound(BlizzardPayload.TYPE, BlizzardPayload.STREAM_CODEC),
        Clientbound(DelugePayload.TYPE, DelugePayload.STREAM_CODEC),
        Clientbound(FogPayload.TYPE, FogPayload.STREAM_CODEC),
        Clientbound(GalePayload.TYPE, GalePayload.STREAM_CODEC),
        Clientbound(MotesPayload.TYPE, MotesPayload.STREAM_CODEC),
        Clientbound(MeteorSplashPayload.TYPE, MeteorSplashPayload.STREAM_CODEC),
        Clientbound(StormSightingsPayload.TYPE, StormSightingsPayload.STREAM_CODEC),
        Clientbound(TearsPayload.TYPE, TearsPayload.STREAM_CODEC),
        Clientbound(CataclysmPayload.TYPE, CataclysmPayload.STREAM_CODEC),
        Clientbound(GravityPayload.TYPE, GravityPayload.STREAM_CODEC),
        Clientbound(SpinningCompassesPayload.TYPE, SpinningCompassesPayload.STREAM_CODEC),
        Clientbound(LearnedWordsPayload.TYPE, LearnedWordsPayload.STREAM_CODEC),
        Clientbound(DeskSyncPayload.TYPE, DeskSyncPayload.STREAM_CODEC),
        Clientbound(DeskNoticePayload.TYPE, DeskNoticePayload.STREAM_CODEC),
        Clientbound(TunerProposalPayload.TYPE, TunerProposalPayload.STREAM_CODEC),
        // A fall through a tear that a disconnection interrupted, taken up again.
        Clientbound(FallResumedPayload.TYPE, FallResumedPayload.STREAM_CODEC),
        // The desk's instructions, re-checked server-side whatever the screen believed.
        Serverbound(DeskTemplatePayload.TYPE, DeskTemplatePayload.STREAM_CODEC, DeskCommands::template),
        Serverbound(DeskBindPayload.TYPE, DeskBindPayload.STREAM_CODEC, DeskCommands::bind),
        // A book's name, typed at a bookbinder.
        Serverbound(BookbinderRenamePayload.TYPE, BookbinderRenamePayload.STREAM_CODEC, BookbinderRenamePayload::handle),
        // The page a notebook is scrolled to, as vanilla's bundle tells its own.
        Serverbound(NotebookSelectPayload.TYPE, NotebookSelectPayload.STREAM_CODEC, NotebookSelectPayload::handle),
        Serverbound(LecternBookPayload.TYPE, LecternBookPayload.STREAM_CODEC, LecternBookPayload::handle),
        // A book finder's wall of books and a choice from it, and what a reader asks of a book open on a stand of ours.
        Clientbound(BookFinderListPayload.TYPE, BookFinderListPayload.STREAM_CODEC),
        Serverbound(BookFinderFetchPayload.TYPE, BookFinderFetchPayload.STREAM_CODEC, BookFinderFetchPayload::handle),
        Serverbound(BookStandAskPayload.TYPE, BookStandAskPayload.STREAM_CODEC, BookStandAskPayload::handle),
        Serverbound(BookHeldOpen.TYPE, BookHeldOpen.STREAM_CODEC, BookHeldOpen::handle),
        Clientbound(ArchiveSyncPayload.TYPE, ArchiveSyncPayload.STREAM_CODEC),
        Clientbound(ArchivePricesPayload.TYPE, ArchivePricesPayload.STREAM_CODEC),
        Clientbound(ArchiveStockPayload.TYPE, ArchiveStockPayload.STREAM_CODEC),
        Serverbound(ArchiveWritePayload.TYPE, ArchiveWritePayload.STREAM_CODEC, ArchiveCommands::write),
        Serverbound(ArchiveWithdrawPayload.TYPE, ArchiveWithdrawPayload.STREAM_CODEC, ArchiveCommands::withdraw),
        Serverbound(LinkRequest.TYPE, LinkRequest.STREAM_CODEC, Linking::handle),
        Serverbound(BlinkRequest.TYPE, BlinkRequest.STREAM_CODEC, BlinkRequest::handle),
        Serverbound(BlinkAim.TYPE, BlinkAim.STREAM_CODEC, BlinkAim::handle),
        Clientbound(BlinkAimSeen.TYPE, BlinkAimSeen.STREAM_CODEC),
        Clientbound(BlinkPortalOpened.TYPE, BlinkPortalOpened.STREAM_CODEC),
        Serverbound(LinkFromAnOpenBook.TYPE, LinkFromAnOpenBook.STREAM_CODEC, LinkFromAnOpenBook::handle),
        Clientbound(LinkEnded.TYPE, LinkEnded.STREAM_CODEC),
        // A machine's recipe list, and a click on one of its lines.
        Clientbound(MachineRecipesPayload.TYPE, MachineRecipesPayload.STREAM_CODEC),
        Clientbound(MachineCatalogPayload.TYPE, MachineCatalogPayload.STREAM_CODEC),
        Clientbound(TemptationsHerePayload.TYPE, TemptationsHerePayload.STREAM_CODEC),
        Clientbound(ChargedCreaturePayload.TYPE, ChargedCreaturePayload.STREAM_CODEC),
        Clientbound(ArcHoverPayload.TYPE, ArcHoverPayload.STREAM_CODEC),
        Clientbound(CarriedShinePayload.TYPE, CarriedShinePayload.STREAM_CODEC),
        Clientbound(SeenConduitsPayload.TYPE, SeenConduitsPayload.STREAM_CODEC),
        // A light station's screen, the name typed on it, and the station chosen from it.
        Clientbound(LightStationPayload.TYPE, LightStationPayload.STREAM_CODEC),
        Serverbound(LightStationNamePayload.TYPE, LightStationNamePayload.STREAM_CODEC, LightStations::rename),
        Serverbound(LightStationRidePayload.TYPE, LightStationRidePayload.STREAM_CODEC, LightStations::ride),
        Serverbound(MachineFillPayload.TYPE, MachineFillPayload.STREAM_CODEC, MachineRecipeLists::fill),
        // The linking panel (design 7.8.1). The chunk payload is the only one in the mod keyed to a registry
        // buffer, carrying vanilla's own chunk and light data straight through.
        Clientbound(PanelLevelPayload.TYPE, PanelLevelPayload.STREAM_CODEC),
        Clientbound(PanelChunkPayload.TYPE, PanelChunkPayload.STREAM_CODEC),
        Clientbound(PanelWeatherPayload.TYPE, PanelWeatherPayload.STREAM_CODEC),
        Clientbound(PanelMapPayload.TYPE, PanelMapPayload.STREAM_CODEC),
        Clientbound(PanelMapChunkPayload.TYPE, PanelMapChunkPayload.STREAM_CODEC),
        Clientbound(PanelDeclined.TYPE, PanelDeclined.STREAM_CODEC),
        Clientbound(PanelOfAnEnd.TYPE, PanelOfAnEnd.STREAM_CODEC),
        Serverbound(PanelOpenRequest.TYPE, PanelOpenRequest.STREAM_CODEC) { player, request ->
            PanelViews.open(player.level().server, player, request.book)
        },
        Serverbound(PanelCloseRequest.TYPE, PanelCloseRequest.STREAM_CODEC) { player, _ ->
            PanelViews.close(player.level().server, player)
        },
        Serverbound(PanelChunksWanted.TYPE, PanelChunksWanted.STREAM_CODEC) { player, wanted ->
            PanelViews.resend(player.level().server, player, wanted.positions)
        },
        Serverbound(PanelMapRequest.TYPE, PanelMapRequest.STREAM_CODEC) { player, request ->
            PanelMapViews.request(player.level().server, player, request)
        },
    )
}
