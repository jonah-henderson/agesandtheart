package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.client.RailCarRenderer
import co.voik.agesandtheart.locomotion.client.TrackAnchorRenderer
import co.voik.agesandtheart.locomotion.client.ViewInCar
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.BlockEntityRendererRegistry
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry

fun initClient() {
    // Fabric's own registry rather than vanilla's, which is private and widened only by a widener this project leaves
    // to the loader.
    @Suppress("DEPRECATION")
    EntityRendererRegistry.register(LocomotionContent.RAIL_CAR) { RailCarRenderer(it) }
    BlockEntityRendererRegistry.register(LocomotionContent.TRACK_ANCHOR_ENTITY) { TrackAnchorRenderer(it) }
    ClientTickEvents.END_CLIENT_TICK.register(ViewInCar::tick)
    ClientPlayNetworking.registerGlobalReceiver(LinesHerePayload.TYPE) { payload, _ -> LinesSeen.received(payload) }
    ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> LinesSeen.forget() }
}
