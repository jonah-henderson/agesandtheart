package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.client.whenServerLeft
import co.voik.agesandtheart.locomotion.ball.LastFlightSeen
import co.voik.agesandtheart.locomotion.body.CarBodyPiecePayload
import co.voik.agesandtheart.locomotion.client.AnchorScreen
import co.voik.agesandtheart.locomotion.client.BodiesSeen
import co.voik.agesandtheart.locomotion.client.CarDetections
import co.voik.agesandtheart.locomotion.client.CarHints
import co.voik.agesandtheart.locomotion.client.CarSounds
import co.voik.agesandtheart.locomotion.client.DetachedBlockEntities
import co.voik.agesandtheart.locomotion.client.DecksSeen
import co.voik.agesandtheart.locomotion.client.StandingSeen
import co.voik.agesandtheart.locomotion.client.TrackObstructions
import co.voik.agesandtheart.locomotion.client.RailCarRenderer
import co.voik.agesandtheart.locomotion.client.GravityBallRenderer
import co.voik.agesandtheart.locomotion.client.CrystaliserRenderer
import co.voik.agesandtheart.locomotion.client.TrackAnchorRenderer
import co.voik.agesandtheart.locomotion.client.CarControlsView
import co.voik.agesandtheart.locomotion.client.ScenerySeen
import co.voik.agesandtheart.locomotion.client.InstrumentPanelRenderer
import co.voik.agesandtheart.locomotion.client.GuyWireRenderer
import co.voik.agesandtheart.locomotion.client.WireColours
import co.voik.agesandtheart.locomotion.client.BlockTextures
import co.voik.agesandtheart.locomotion.client.PanelScreen
import co.voik.agesandtheart.locomotion.client.CarRescueScreen
import co.voik.agesandtheart.locomotion.client.PriorityScreen
import co.voik.agesandtheart.locomotion.client.SpeedLimitScreen
import co.voik.agesandtheart.locomotion.client.CompensationScreen
import co.voik.agesandtheart.locomotion.client.StandingTextures
import co.voik.agesandtheart.locomotion.client.StopChoiceScreen
import co.voik.agesandtheart.locomotion.client.TrackKeys
import co.voik.agesandtheart.locomotion.client.TrackLayingView
import co.voik.agesandtheart.locomotion.client.BoosterScreen
import co.voik.agesandtheart.locomotion.client.CargoPortScreen
import co.voik.agesandtheart.locomotion.cargo.CargoStationsPayload
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import co.voik.agesandtheart.locomotion.client.ViewInCar
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry
import co.voik.agesandtheart.locomotion.client.DetectorTint
import net.minecraft.client.gui.screens.MenuScreens
import co.voik.agesandtheart.locomotion.client.TrackBeingLaid
import co.voik.agesandtheart.locomotion.client.WireBeingStrung
import co.voik.agesandtheart.locomotion.client.WrenchHint
import co.voik.agesandtheart.locomotion.client.CarPreviewRenderer
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements

fun initClient() {
    // Fabric's own registry rather than vanilla's, which is private and widened only by a widener this project leaves
    // to the loader.
    @Suppress("DEPRECATION")
    EntityRendererRegistry.register(LocomotionContent.RAIL_CAR) { RailCarRenderer(it) }
    @Suppress("DEPRECATION")
    EntityRendererRegistry.register(LocomotionContent.GRAVITY_BALL) { GravityBallRenderer(it) }
    BlockEntityRendererRegistry.register(LocomotionContent.TRACK_ANCHOR_ENTITY) { TrackAnchorRenderer(it) }
    BlockEntityRendererRegistry.register(LocomotionContent.INSTRUMENT_PANEL_ENTITY) { InstrumentPanelRenderer(it) }
    BlockEntityRendererRegistry.register(LocomotionContent.GUY_WIRE_HOOK_ENTITY) { GuyWireRenderer(it) }
    BlockEntityRendererRegistry.register(LocomotionContent.CRYSTALISER_ENTITY) { CrystaliserRenderer(it) }
    DetectorTint.register { sources, block -> BlockColorRegistry.register(sources, block) }
    MenuScreens.register(LocomotionContent.CARGO_PORT_MENU) { menu, inventory, title -> CargoPortScreen(menu, inventory, title) }
    MenuScreens.register(LocomotionContent.BOOSTER_MENU) { menu, inventory, title -> BoosterScreen(menu, inventory, title) }
    HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, WireBeingStrung.HUD_LAYER, WireBeingStrung::draw)
    HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, TrackBeingLaid.HUD_LAYER, TrackBeingLaid::draw)
    HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, WrenchHint.HUD_LAYER, WrenchHint::draw)
    PictureInPictureRendererRegistry.register { CarPreviewRenderer() }
    ClientTickEvents.END_CLIENT_TICK.register(ViewInCar::tick)
    ClientTickEvents.END_CLIENT_TICK.register(CarSounds::tick)
    ClientTickEvents.END_CLIENT_TICK.register(DetachedBlockEntities::tick)
    ClientTickEvents.END_CLIENT_TICK.register(TrackLayingView::tick)
    ClientTickEvents.END_CLIENT_TICK.register(StandingTextures::tick)
    ClientTickEvents.START_CLIENT_TICK.register(CarControlsView::beforeTick)
    ClientPlayNetworking.registerGlobalReceiver(LinesHerePayload.TYPE) { payload, _ -> LinesSeen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(LayingPayload.TYPE) { payload, _ -> TrackLayingView.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(OpenAnchorPayload.TYPE) { payload, _ -> AnchorScreen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(SceneryPayload.TYPE) { payload, _ -> ScenerySeen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(CarDetectedPayload.TYPE) { payload, _ -> CarDetections.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(EditPanelPayload.TYPE) { payload, _ -> PanelScreen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(EditCarPanelPayload.TYPE) { payload, _ -> PanelScreen.receivedForACar(payload) }
    ClientPlayNetworking.registerGlobalReceiver(ChooseStopPayload.TYPE) { payload, _ -> StopChoiceScreen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(CargoStationsPayload.TYPE) { payload, _ -> CargoPortScreen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(ChoosePriorityPayload.TYPE) { payload, _ -> PriorityScreen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(ChooseSpeedLimitPayload.TYPE) { payload, _ -> SpeedLimitScreen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(ChooseCompensationPayload.TYPE) { payload, _ -> CompensationScreen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(OfferRescuePayload.TYPE) { payload, _ -> CarRescueScreen.received(payload) }
    ClientPlayNetworking.registerGlobalReceiver(CarBodyPiecePayload.TYPE) { payload, _ -> BodiesSeen.received(payload) }
    whenServerLeft {
        LinesSeen.forget()
        LastFlightSeen.forget()
        BodiesSeen.forget()
        StandingSeen.forget()
        TrackLayingView.forget()
        CarHints.forget()
        TrackObstructions.forget()
        CarDetections.forget()
        ScenerySeen.forget()
        DecksSeen.forget()
        CarSounds.forget()
        WireColours.forget()
        BlockTextures.forget()
        MovingCarCollision.forget(onTheClient = true)
    }
    // Vanilla's own registration, which Fabric sorts its categories from; NeoForge registers the same category by event.
    KeyMapping.Category.register(TrackKeys.CATEGORY.id())
    TrackKeys.ALL.forEach(KeyMappingHelper::registerKeyMapping)
}
