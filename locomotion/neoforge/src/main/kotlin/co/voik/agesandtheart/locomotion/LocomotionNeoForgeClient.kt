package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.culledByItsReach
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
import co.voik.agesandtheart.locomotion.client.StopChoiceScreen
import co.voik.agesandtheart.locomotion.client.RailCarRenderer
import co.voik.agesandtheart.locomotion.client.GravityBallRenderer
import co.voik.agesandtheart.locomotion.client.CrystaliserRenderer
import co.voik.agesandtheart.locomotion.client.TrackAnchorRenderer
import co.voik.agesandtheart.locomotion.client.CarControlsView
import co.voik.agesandtheart.locomotion.client.StandingTextures
import co.voik.agesandtheart.locomotion.client.TrackKeys
import co.voik.agesandtheart.locomotion.client.TrackLayingView
import co.voik.agesandtheart.locomotion.client.BoosterScreen
import co.voik.agesandtheart.locomotion.client.CargoPortScreen
import co.voik.agesandtheart.locomotion.cargo.CargoStationsPayload
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import co.voik.agesandtheart.locomotion.client.ViewInCar
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent
import co.voik.agesandtheart.locomotion.client.DetectorTint
import co.voik.agesandtheart.locomotion.client.TrackBeingLaid
import co.voik.agesandtheart.locomotion.client.WireBeingStrung
import co.voik.agesandtheart.locomotion.client.WrenchHint
import co.voik.agesandtheart.locomotion.client.CarPreviewRenderer
import co.voik.agesandtheart.locomotion.client.CarPreviewState
import net.neoforged.neoforge.client.event.RegisterPictureInPictureRenderersEvent
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent
import net.neoforged.neoforge.client.gui.VanillaGuiLayers

/** The companion's client entrypoint on NeoForge: a second `@Mod` of the same id, loaded only on a client. */
@Mod(value = Locomotion.MOD_ID, dist = [Dist.CLIENT])
class LocomotionNeoForgeClient(eventBus: IEventBus) {
    init {
        eventBus.addListener { event: RegisterColorHandlersEvent.BlockTintSources -> DetectorTint.register { sources, block -> event.register(sources, block) } }
        eventBus.addListener { event: EntityRenderersEvent.RegisterRenderers ->
            event.registerEntityRenderer(LocomotionContent.RAIL_CAR) { RailCarRenderer(it) }
            event.registerEntityRenderer(LocomotionContent.GRAVITY_BALL) { GravityBallRenderer(it) }
            event.registerBlockEntityRenderer(LocomotionContent.TRACK_ANCHOR_ENTITY) { TrackAnchorRenderer(it).culledByItsReach() }
            event.registerBlockEntityRenderer(LocomotionContent.INSTRUMENT_PANEL_ENTITY) { InstrumentPanelRenderer(it) }
            event.registerBlockEntityRenderer(LocomotionContent.GUY_WIRE_HOOK_ENTITY) { GuyWireRenderer(it).culledByItsReach() }
            event.registerBlockEntityRenderer(LocomotionContent.CRYSTALISER_ENTITY) { CrystaliserRenderer(it).culledByItsReach() }
        }
        eventBus.addListener { event: RegisterMenuScreensEvent ->
            event.register(LocomotionContent.CARGO_PORT_MENU) { menu, inventory, title -> CargoPortScreen(menu, inventory, title) }
            event.register(LocomotionContent.BOOSTER_MENU) { menu, inventory, title -> BoosterScreen(menu, inventory, title) }
        }
        eventBus.addListener { event: RegisterClientPayloadHandlersEvent ->
            event.register(LinesHerePayload.TYPE) { payload, _ -> LinesSeen.received(payload) }
            event.register(LayingPayload.TYPE) { payload, _ -> TrackLayingView.received(payload) }
            event.register(OpenAnchorPayload.TYPE) { payload, _ -> AnchorScreen.received(payload) }
            event.register(SceneryPayload.TYPE) { payload, _ -> ScenerySeen.received(payload) }
            event.register(CarDetectedPayload.TYPE) { payload, _ -> CarDetections.received(payload) }
            event.register(EditPanelPayload.TYPE) { payload, _ -> PanelScreen.received(payload) }
            event.register(EditCarPanelPayload.TYPE) { payload, _ -> PanelScreen.receivedForACar(payload) }
            event.register(ChooseStopPayload.TYPE) { payload, _ -> StopChoiceScreen.received(payload) }
            event.register(CargoStationsPayload.TYPE) { payload, _ -> CargoPortScreen.received(payload) }
            event.register(ChoosePriorityPayload.TYPE) { payload, _ -> PriorityScreen.received(payload) }
            event.register(ChooseSpeedLimitPayload.TYPE) { payload, _ -> SpeedLimitScreen.received(payload) }
            event.register(ChooseCompensationPayload.TYPE) { payload, _ -> CompensationScreen.received(payload) }
            event.register(OfferRescuePayload.TYPE) { payload, _ -> CarRescueScreen.received(payload) }
            event.register(CarBodyPiecePayload.TYPE) { payload, _ -> BodiesSeen.received(payload) }
        }
        eventBus.addListener { event: RegisterGuiLayersEvent ->
            event.registerAbove(VanillaGuiLayers.CROSSHAIR, WireBeingStrung.HUD_LAYER, WireBeingStrung::draw)
            event.registerAbove(VanillaGuiLayers.CROSSHAIR, TrackBeingLaid.HUD_LAYER, TrackBeingLaid::draw)
            event.registerAbove(VanillaGuiLayers.CROSSHAIR, WrenchHint.HUD_LAYER, WrenchHint::draw)
        }
        eventBus.addListener { event: RegisterPictureInPictureRenderersEvent ->
            event.register(CarPreviewState::class.java) { CarPreviewRenderer() }
        }
        eventBus.addListener { event: RegisterKeyMappingsEvent ->
            event.registerCategory(TrackKeys.CATEGORY)
            TrackKeys.ALL.forEach(event::register)
        }
        NeoForge.EVENT_BUS.addListener { _: ClientTickEvent.Pre -> CarControlsView.beforeTick(Minecraft.getInstance()) }
        NeoForge.EVENT_BUS.addListener { _: ClientTickEvent.Post ->
            ViewInCar.tick(Minecraft.getInstance())
            CarSounds.tick(Minecraft.getInstance())
            DetachedBlockEntities.tick(Minecraft.getInstance())
            TrackLayingView.tick(Minecraft.getInstance())
            StandingTextures.tick(Minecraft.getInstance())
        }
        NeoForge.EVENT_BUS.addListener { _: ClientPlayerNetworkEvent.LoggingOut ->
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
    }
}
