package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.ArcHoverPayload
import co.voik.agesandtheart.content.BlinkAimSeen
import co.voik.agesandtheart.content.BlinkPortalOpened
import co.voik.agesandtheart.age.consequence.SpinningCompasses
import co.voik.agesandtheart.age.consequence.SpinningCompassesPayload
import co.voik.agesandtheart.age.consequence.MotesPayload
import co.voik.agesandtheart.age.consequence.GravityPayload
import co.voik.agesandtheart.age.consequence.StrangeGravity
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
import co.voik.agesandtheart.book.BookFinderListPayload
import co.voik.agesandtheart.book.LinkEnded
import co.voik.agesandtheart.book.panel.PanelChunkPayload
import co.voik.agesandtheart.book.panel.PanelWeatherPayload
import co.voik.agesandtheart.book.panel.PanelDeclined
import co.voik.agesandtheart.book.panel.PanelOfAnEnd
import co.voik.agesandtheart.book.panel.PanelLevelPayload
import co.voik.agesandtheart.book.panel.PanelMapChunkPayload
import co.voik.agesandtheart.book.panel.PanelMapPayload
import co.voik.agesandtheart.client.panel.BookMaps
import co.voik.agesandtheart.client.panel.LinkingPanel
import co.voik.agesandtheart.desk.ArchivePricesPayload
import co.voik.agesandtheart.desk.ArchiveStockPayload
import co.voik.agesandtheart.desk.ArchiveSyncPayload
import co.voik.agesandtheart.desk.DeskNoticePayload
import co.voik.agesandtheart.desk.DeskSyncPayload
import co.voik.agesandtheart.desk.TunerProposalPayload
import co.voik.agesandtheart.optics.CarriedShinePayload
import co.voik.agesandtheart.station.ListsItsRecipes
import co.voik.agesandtheart.station.MachineCatalogPayload
import co.voik.agesandtheart.age.consequence.ChargedCreaturePayload
import co.voik.agesandtheart.age.consequence.TemptationsHere
import co.voik.agesandtheart.age.consequence.TemptationsHerePayload
import co.voik.agesandtheart.optics.LightStationPayload
import co.voik.agesandtheart.optics.SeenConduitsPayload
import co.voik.agesandtheart.station.MachineRecipesPayload
import co.voik.agesandtheart.worldgen.fissure.FallResumedPayload
import net.minecraft.client.Minecraft
import net.minecraft.network.protocol.common.custom.CustomPacketPayload

/**
 * What the client does with each payload the server sends — one receiver for every `Payloads.Clientbound`
 * route, which `PayloadsCheck` holds. Each loader's client entrypoint registers these, and every one runs on
 * the client thread.
 */
object ClientPayloads {
    class Receiver<T : CustomPacketPayload>(val type: CustomPacketPayload.Type<T>, val receive: (T) -> Unit)

    val RECEIVERS: List<Receiver<*>> = listOf(
        Receiver(LexiconPayload.TYPE) { KnownWords.remember(it) },
        Receiver(BlizzardPayload.TYPE) { Storms.remember(it) },
        Receiver(DelugePayload.TYPE) { Downpours.remember(it) },
        Receiver(FogPayload.TYPE) { Fogs.remember(it) },
        Receiver(GalePayload.TYPE) { Gales.remember(it) },
        Receiver(MotesPayload.TYPE) { StrangeMotes.remember(it) },
        Receiver(MeteorSplashPayload.TYPE) { MeteorSplashes.splash(it) },
        Receiver(StormSightingsPayload.TYPE) { MeteorSky.remember(it) },
        Receiver(TearsPayload.TYPE) { TornSky.remember(it) },
        Receiver(CataclysmPayload.TYPE) { Impacts.remember(it) },
        Receiver(GravityPayload.TYPE) { StrangeGravity.remember(it) },
        Receiver(SpinningCompassesPayload.TYPE) { SpinningCompasses.remember(it) },
        Receiver(LearnedWordsPayload.TYPE) { KnownWords.remember(it) },
        Receiver(DeskSyncPayload.TYPE) { DeskModel.remember(it) },
        Receiver(DeskNoticePayload.TYPE) { DeskModel.remember(it) },
        Receiver(TunerProposalPayload.TYPE) { FrequencyTunerScreen.remember(it) },
        Receiver(ArchiveSyncPayload.TYPE) { ArchiveScreen.remember(it) },
        Receiver(BookFinderListPayload.TYPE) { BookFinderOpener.list(it) },
        Receiver(LightStationPayload.TYPE) { LightStationOpener.open(it) },
        Receiver(ArchivePricesPayload.TYPE) { ArchiveScreen.remember(it) },
        Receiver(ArchiveStockPayload.TYPE) { ArchiveScreen.remember(it) },
        // The drop carries on from where it left off: where they are and how fast they were going came
        // back with them, and this is the flag that says the ground is still not holding them.
        Receiver(FallResumedPayload.TYPE) { Minecraft.getInstance().player?.noPhysics = true },
        Receiver(PanelLevelPayload.TYPE) { LinkingPanel.accept(it) },
        Receiver(PanelChunkPayload.TYPE) { LinkingPanel.accept(it) },
        Receiver(PanelWeatherPayload.TYPE) { LinkingPanel.accept(it) },
        Receiver(PanelMapPayload.TYPE) { BookMaps.accept(it) },
        Receiver(PanelMapChunkPayload.TYPE) { BookMaps.accept(it) },
        Receiver(PanelDeclined.TYPE) { LinkingPanel.declined() },
        Receiver(PanelOfAnEnd.TYPE) { LinkingPanel.ended() },
        Receiver(LinkEnded.TYPE) { LinkTransit.ended() },
        Receiver(MachineCatalogPayload.TYPE) { KnownMachineRecipes.remember(it) },
        Receiver(TemptationsHerePayload.TYPE) { TemptationsHere.heard(it) },
        Receiver(ChargedCreaturePayload.TYPE) { ChargedCreaturesSeen.heard(it) },
        Receiver(ArcHoverPayload.TYPE) { ArcHoverLooks.heard(it) },
        Receiver(CarriedShinePayload.TYPE) { CarriedShines.heard(it) },
        Receiver(SeenConduitsPayload.TYPE) { LightInConduits.heard(it) },
        Receiver(BlinkAimSeen.TYPE) { BlinkMotes.heard(it) },
        Receiver(BlinkPortalOpened.TYPE) { BlinkPortals.opened(it) },
        Receiver(MachineRecipesPayload.TYPE) { payload ->
            val menu = Minecraft.getInstance().player?.containerMenu
            if (menu is ListsItsRecipes && menu.containerId == payload.containerId) menu.listed = payload.recipes
        },
    )
}
