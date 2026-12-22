package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.Payloads
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import fuzs.forgeconfigapiport.fabric.api.v5.ConfigRegistry
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.fabricmc.fabric.api.event.player.UseItemCallback
import net.minecraft.world.InteractionResult
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.neoforged.fml.config.ModConfig

fun init() {
    LocomotionContent.dataComponents.forEach { (id, type) -> Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id, type) }
    LocomotionContent.blocks.forEach { (id, block) -> Registry.register(BuiltInRegistries.BLOCK, id, block) }
    LocomotionContent.items.forEach { (id, item) -> Registry.register(BuiltInRegistries.ITEM, id, item) }
    LocomotionContent.blockEntities.forEach { (id, type) -> Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id, type) }
    LocomotionContent.entities.forEach { (id, type) -> Registry.register(BuiltInRegistries.ENTITY_TYPE, id, type) }
    LocomotionContent.menus.forEach { (id, type) -> Registry.register(BuiltInRegistries.MENU, id, type) }
    CreativeModeTabEvents.modifyOutputEvent(LocomotionContent.TAB).register { output ->
        LocomotionContent.shownInTheTab.forEach(output::accept)
    }
    LocomotionPayloads.ROUTES.forEach { registerPayload(it) }
    Locomotion.setUp()
    ServerTickEvents.END_SERVER_TICK.register(Locomotion::serverTick)
    UseBlockCallback.EVENT.register { player, _, hand, _ -> HandLooks.used(player, hand) ?: InteractionResult.PASS }
    UseItemCallback.EVENT.register { player, _, hand -> HandLooks.used(player, hand) ?: InteractionResult.PASS }
    PlayerBlockBreakEvents.BEFORE.register { level, player, pos, _, _ -> !CarriedBlocks.brokeTheCarried(level, pos, player) }
    ServerLifecycleEvents.SERVER_STOPPED.register { Locomotion.serverStopped() }
    CommandRegistrationCallback.EVENT.register { dispatcher, _, _ -> LocomotionCommand.register(dispatcher) }
    ConfigRegistry.INSTANCE.register(Locomotion.MOD_ID, ModConfig.Type.CLIENT, LocomotionClientLook.SPEC)
}

/** As Ages and the Art registers its own: a client's payload is handled on the server thread. */
private fun <T : CustomPacketPayload> registerPayload(route: Payloads.Route<T>) {
    when (route) {
        is Payloads.Clientbound -> PayloadTypeRegistry.clientboundPlay().register(route.type, route.codec)
        is Payloads.Serverbound -> {
            PayloadTypeRegistry.serverboundPlay().register(route.type, route.codec)
            ServerPlayNetworking.registerGlobalReceiver(route.type) { payload, context ->
                context.server().execute { route.handle(context.player(), payload) }
            }
        }
    }
}
