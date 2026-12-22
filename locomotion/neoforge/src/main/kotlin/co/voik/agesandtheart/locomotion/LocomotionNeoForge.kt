package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.Payloads
import net.minecraft.core.registries.Registries
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.neoforged.bus.api.IEventBus
import net.neoforged.fml.ModContainer
import net.neoforged.fml.common.Mod
import net.neoforged.fml.config.ModConfig
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.level.block.BreakBlockEvent
import net.minecraft.world.level.Level
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import net.neoforged.neoforge.transfer.item.VanillaContainerWrapper
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent
import net.neoforged.neoforge.event.RegisterCommandsEvent
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent
import net.neoforged.neoforge.event.server.ServerStoppedEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import net.neoforged.neoforge.network.registration.PayloadRegistrar
import net.neoforged.neoforge.registries.RegisterEvent

@Mod(Locomotion.MOD_ID)
class LocomotionNeoForge(eventBus: IEventBus, modContainer: ModContainer) {
    init {
        eventBus.addListener { event: RegisterEvent ->
            event.register(Registries.DATA_COMPONENT_TYPE) { helper ->
                LocomotionContent.dataComponents.forEach { (id, type) -> helper.register(id, type) }
            }
            event.register(Registries.BLOCK) { helper -> LocomotionContent.blocks.forEach { (id, block) -> helper.register(id, block) } }
            event.register(Registries.ITEM) { helper -> LocomotionContent.items.forEach { (id, item) -> helper.register(id, item) } }
            event.register(Registries.BLOCK_ENTITY_TYPE) { helper ->
                LocomotionContent.blockEntities.forEach { (id, type) -> helper.register(id, type) }
            }
            event.register(Registries.ENTITY_TYPE) { helper -> LocomotionContent.entities.forEach { (id, type) -> helper.register(id, type) } }
            event.register(Registries.MENU) { helper -> LocomotionContent.menus.forEach { (id, type) -> helper.register(id, type) } }
        }
        // NeoForge wraps only vanilla's own containers for pipes and hoppers of other mods; Fabric wraps any container itself.
        eventBus.addListener { event: RegisterCapabilitiesEvent ->
            event.registerBlockEntity(Capabilities.Item.BLOCK, LocomotionContent.CARGO_PORT_ENTITY) { port, _ -> VanillaContainerWrapper.of(port) }
        }
        eventBus.addListener { event: BuildCreativeModeTabContentsEvent ->
            if (event.tabKey == LocomotionContent.TAB) LocomotionContent.shownInTheTab.forEach(event::accept)
        }
        eventBus.addListener { event: RegisterPayloadHandlersEvent ->
            val registrar = event.registrar(PAYLOAD_VERSION)
            LocomotionPayloads.ROUTES.forEach { registerPayload(registrar, it) }
        }
        Locomotion.setUp()
        NeoForge.EVENT_BUS.addListener { event: ServerTickEvent.Post -> Locomotion.serverTick(event.server) }
        NeoForge.EVENT_BUS.addListener { event: BreakBlockEvent ->
            val level = event.level as? Level ?: return@addListener
            if (CarriedBlocks.brokeTheCarried(level, event.pos, event.player)) event.setCanceled(true)
        }
        NeoForge.EVENT_BUS.addListener { event: PlayerInteractEvent.RightClickBlock ->
            HandLooks.used(event.entity, event.hand)?.let { result ->
                event.isCanceled = true
                event.cancellationResult = result
            }
        }
        NeoForge.EVENT_BUS.addListener { event: PlayerInteractEvent.RightClickItem ->
            HandLooks.used(event.entity, event.hand)?.let { result ->
                event.isCanceled = true
                event.cancellationResult = result
            }
        }
        NeoForge.EVENT_BUS.addListener { _: ServerStoppedEvent -> Locomotion.serverStopped() }
        NeoForge.EVENT_BUS.addListener { event: RegisterCommandsEvent -> LocomotionCommand.register(event.dispatcher) }
        modContainer.registerConfig(ModConfig.Type.CLIENT, LocomotionClientLook.SPEC)
    }

    private fun <T : CustomPacketPayload> registerPayload(registrar: PayloadRegistrar, route: Payloads.Route<T>) {
        when (route) {
            is Payloads.Clientbound -> registrar.playToClient(route.type, route.codec)
            is Payloads.Serverbound -> registrar.playToServer(route.type, route.codec) { payload, context ->
                (context.player() as? ServerPlayer)?.let { route.handle(it, payload) }
            }
        }
    }

    private companion object {
        const val PAYLOAD_VERSION = "1"
    }
}
