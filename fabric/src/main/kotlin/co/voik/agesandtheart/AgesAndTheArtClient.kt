package co.voik.agesandtheart

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback
import co.voik.agesandtheart.client.AgeFluidLooks
import co.voik.agesandtheart.client.ClientPayloads
import co.voik.agesandtheart.client.ClientRegistrations
import co.voik.agesandtheart.client.ClientSetup
import net.fabricmc.fabric.api.client.rendering.v1.BlockColorRegistry
import co.voik.agesandtheart.client.AgeLooks
import co.voik.agesandtheart.client.AgeTints
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import co.voik.agesandtheart.content.AgeFluids
import co.voik.agesandtheart.platform.FabricDeepWaterFluids
import co.voik.agesandtheart.platform.FabricInkFluids
import net.fabricmc.fabric.api.client.render.fluid.v1.FluidRenderingRegistry
import net.minecraft.client.renderer.blockentity.BlockEntityRenderers
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.gui.screens.MenuScreens
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.MenuAccess
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking
import net.minecraft.client.renderer.entity.EntityRenderers
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.world.entity.Entity
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.client.renderer.special.SpecialModelRenderers
import net.minecraft.world.level.block.entity.BlockEntity
import fuzs.forgeconfigapiport.fabric.api.v5.client.ConfigScreenFactoryRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import co.voik.agesandtheart.client.BlinkView
import co.voik.agesandtheart.client.DazzledView
import co.voik.agesandtheart.client.settings.ClothPresence
import co.voik.agesandtheart.client.settings.ClothSettings
import net.neoforged.neoforge.client.gui.ConfigurationScreen
import co.voik.agesandtheart.create.PonderIndexButtons
import co.voik.agesandtheart.platform.Services

/** Fabric client entrypoint. */
fun initClient() {
    Constants.LOG.info("Ages client init")

    // The settings screen, offered to Mod Menu as NeoForge's Mods page offers it on that loader (`ConfigScreen`): Cloth
    // Config's where it is installed, and the one the port carries where it is not. The port hands Mod Menu only the
    // screens registered here.
    ConfigScreenFactoryRegistry.INSTANCE.register(Constants.MOD_ID) { modId, parent ->
        if (ClothPresence.isLoaded()) ClothSettings.screen(parent) else ConfigurationScreen(modId, parent)
    }

    // The Art's skies, clouds and air, handed to the library that owns those seams.
    AgeLooks.register()
    // A flash bomb's dazzle: its fog, and the white and afterimage over everything else on the screen.
    DazzledView.install()
    HudElementRegistry.addLast(DazzledView.HUD_LAYER, DazzledView::draw)
    // And a blink being aimed, under everything else there.
    HudElementRegistry.addFirst(BlinkView.HUD_LAYER, BlinkView::draw)

    for ((tier, identity) in AgeFluids.INKS) {
        FluidRenderingRegistry.register(FabricInkFluids.still(tier), FabricInkFluids.flowing(tier), AgeFluidLooks.ink(identity))
    }
    FluidRenderingRegistry.register(FabricDeepWaterFluids.still, FabricDeepWaterFluids.flowing, AgeFluidLooks.deepWater())
    ClientRegistrations.ENTITY_RENDERERS.forEach { registerEntityRenderer(it) }
    ClientRegistrations.BLOCK_ENTITY_RENDERERS.forEach { registerBlockEntityRenderer(it) }
    ClientRegistrations.MENU_SCREENS.forEach { registerScreen(it) }
    ClientRegistrations.KEY_MAPPINGS.forEach(KeyMappingHelper::registerKeyMapping)
    // Fabric API has no registry of its own for these; its transitive access wideners open vanilla's.
    ClientRegistrations.SPECIAL_ITEM_RENDERERS.forEach { (id, codec) -> SpecialModelRenderers.ID_MAPPER.put(id, codec) }
    ClientTooltipComponentCallback.EVENT.register { component ->
        ClientRegistrations.TOOLTIPS.firstNotNullOfOrNull { it.drawing(component) }
    }
    AgeTints.register { sources, block -> BlockColorRegistry.register(sources, block) }
    ClientPayloads.RECEIVERS.forEach { registerReceiver(it) }
    // The answer to the server's `BuildMatch` question.
    ClientConfigurationNetworking.registerGlobalReceiver(ServerBuildPayload.TYPE) { _, context ->
        context.responseSender().sendPacket(ClientBuildPayload(BuildMatch.OURS))
    }
    ClientTickEvents.END_CLIENT_TICK.register(ClientSetup::clientTick)
    ClientChunkEvents.CHUNK_LOAD.register { level, chunk -> ClientSetup.chunkLoaded(level, chunk) }
    ClientChunkEvents.CHUNK_UNLOAD.register { level, chunk -> ClientSetup.chunkUnloaded(level, chunk.pos) }
    ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> ClientSetup.disconnected() }
    ScreenEvents.AFTER_INIT.register { _, screen, _, _ -> ClientSetup.screenInitialised(screen) }

    // A way into Create's Ponder Index from the title and pause screens, which Create Fly lacks. Named only inside the test, since
    // its classes cannot load where Create is not installed.
    if (Services.PLATFORM.isModLoaded("create")) {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ -> PonderIndexButtons.screenInitialised(screen) }
    }
}

private fun <T : Entity> registerEntityRenderer(entry: ClientRegistrations.RendererForEntity<T>) {
    // Fabric API's `EntityRendererRegistry` is retired in favour of vanilla's own registry, which its
    // transitive access wideners open up — so there is nothing left for the helper to help with.
    EntityRenderers.register(entry.type, entry.provider)
}

private fun <T : BlockEntity, S : BlockEntityRenderState> registerBlockEntityRenderer(
    entry: ClientRegistrations.RendererForBlockEntity<T, S>,
) {
    BlockEntityRenderers.register(entry.type, entry.provider)
}

private fun <M : AbstractContainerMenu, U> registerScreen(entry: ClientRegistrations.ScreenForMenu<M, U>)
    where U : Screen, U : MenuAccess<M> {
    MenuScreens.register(entry.menu) { menu, inventory, title -> entry.screen(menu, inventory, title) }
}

/** The receiver runs on the client thread, where Fabric delivers a play payload. */
private fun <T : CustomPacketPayload> registerReceiver(receiver: ClientPayloads.Receiver<T>) {
    ClientPlayNetworking.registerGlobalReceiver(receiver.type) { payload, _ -> receiver.receive(payload) }
}
