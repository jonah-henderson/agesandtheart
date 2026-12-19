package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.client.RailCarRenderer
import co.voik.agesandtheart.locomotion.client.TrackAnchorRenderer
import co.voik.agesandtheart.locomotion.client.ViewInCar
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.EntityRenderersEvent
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent
import net.neoforged.neoforge.common.NeoForge

/** The companion's client entrypoint on NeoForge: a second `@Mod` of the same id, loaded only on a client. */
@Mod(value = Locomotion.MOD_ID, dist = [Dist.CLIENT])
class LocomotionNeoForgeClient(eventBus: IEventBus) {
    init {
        eventBus.addListener { event: EntityRenderersEvent.RegisterRenderers ->
            event.registerEntityRenderer(LocomotionContent.RAIL_CAR) { RailCarRenderer(it) }
            event.registerBlockEntityRenderer(LocomotionContent.TRACK_ANCHOR_ENTITY) { TrackAnchorRenderer(it) }
        }
        eventBus.addListener { event: RegisterClientPayloadHandlersEvent ->
            event.register(LinesHerePayload.TYPE) { payload, _ -> LinesSeen.received(payload) }
        }
        NeoForge.EVENT_BUS.addListener { _: ClientTickEvent.Post -> ViewInCar.tick(Minecraft.getInstance()) }
        NeoForge.EVENT_BUS.addListener { _: ClientPlayerNetworkEvent.LoggingOut -> LinesSeen.forget() }
    }
}
