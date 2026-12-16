package co.voik.agesandtheart.client

import net.minecraft.client.KeyMapping
import co.voik.agesandtheart.age.cataclysm.Ejecta
import co.voik.agesandtheart.age.phenomena.Meteor
import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.book.Bookbinder
import co.voik.agesandtheart.book.BookFinders
import co.voik.agesandtheart.book.BookWheels
import co.voik.agesandtheart.client.mirror.AstriteMirrorRenderer
import co.voik.agesandtheart.book.Bookstands
import co.voik.agesandtheart.book.BookLifts
import co.voik.agesandtheart.client.ui.ClientColumnedTooltip
import co.voik.agesandtheart.client.ui.ColumnedTooltip
import co.voik.agesandtheart.content.NotebookTooltip
import co.voik.agesandtheart.location
import com.mojang.serialization.MapCodec
import net.minecraft.client.renderer.special.SpecialModelRenderer
import net.minecraft.resources.Identifier
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent
import net.minecraft.world.inventory.tooltip.TooltipComponent
import co.voik.agesandtheart.station.Compounder
import co.voik.agesandtheart.station.DryingRack
import co.voik.agesandtheart.desk.Transcriber
import co.voik.agesandtheart.desk.FrequencyTuner
import co.voik.agesandtheart.content.PalmWood
import net.minecraft.client.model.geom.ModelLayers
import net.minecraft.client.renderer.entity.BoatRenderer
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.ContainerScreen
import net.minecraft.client.gui.screens.inventory.MenuAccess
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import co.voik.agesandtheart.optics.Optics
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.NoopRenderer
import net.minecraft.client.renderer.entity.ThrownItemRenderer
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.entity.BlockEntityTypes

/**
 * The renderers and screens the client registers, listed once: each loader's client entrypoint loops over
 * these from its own registration event.
 *
 * Each entry keeps its pair's types together, since a loader's registration call is generic over them.
 */
object ClientRegistrations {
    class RendererForEntity<T : Entity>(val type: EntityType<out T>, val provider: EntityRendererProvider<T>)

    class RendererForBlockEntity<T : BlockEntity, S : BlockEntityRenderState>(
        val type: BlockEntityType<out T>,
        val provider: BlockEntityRendererProvider<T, S>,
    )

    /**
     * A plain function rather than vanilla's `MenuScreens.ScreenConstructor`, which is private in vanilla
     * and only widened on the loaders' side; each loader converts it.
     */
    class ScreenForMenu<M : AbstractContainerMenu, U>(
        val menu: MenuType<out M>,
        val screen: (M, Inventory, Component) -> U,
    ) where U : Screen, U : MenuAccess<M>

    /** A tooltip component of ours and what draws it, kept together for the same reason. */
    class TooltipFor<T : TooltipComponent>(val type: Class<T>, val draws: (T) -> ClientTooltipComponent) {
        /** What draws [component], where it is one of [type]. */
        fun drawing(component: TooltipComponent): ClientTooltipComponent? =
            if (type.isInstance(component)) draws(type.cast(component)) else null
    }

    /** The item models drawn in code, by the `type` an item model's `minecraft:special` names. */
    val SPECIAL_ITEM_RENDERERS: List<Pair<Identifier, MapCodec<out SpecialModelRenderer.Unbaked<*>>>> = listOf(
        "age_book".location() to AgeBookItemRenderer.Unbaked.MAP_CODEC,
        "toolbox_contents".location() to ToolboxItemRenderer.Unbaked.MAP_CODEC,
    )

    val KEY_MAPPINGS: List<KeyMapping> = listOf(BlinkAiming.KEY)

    val TOOLTIPS: List<TooltipFor<*>> = listOf(
        TooltipFor(NotebookTooltip::class.java, ::ClientNotebookTooltip),
        TooltipFor(ColumnedTooltip::class.java, ::ClientColumnedTooltip),
    )

    val ENTITY_RENDERERS: List<RendererForEntity<*>> = listOf(
        RendererForEntity(AgeContent.HADALFISH, ::HadalfishRenderer),
        RendererForEntity(AgeContent.FLASH_BOMB_ENTITY) { ThrownItemRenderer(it) },
        RendererForEntity(AgeContent.BOOK_ENTITY, ::BookEntityRenderer),
        RendererForEntity(AgeContent.SAND_COLUMN, ::SandColumnRenderer),
        RendererForEntity(AgeContent.TORNADO, ::TornadoRenderer),
        RendererForEntity(AgeContent.VOLCANIC_BOMB) { MoltenLumpRenderer(it, MoltenLumpRenderer.WHOLE_LUMP) },
        RendererForEntity(AgeContent.LAVA_DROPLET) { MoltenLumpRenderer(it, MoltenLumpRenderer.GOBBET) },
        RendererForEntity(AgeContent.METEOR) {
            MoltenLumpRenderer<Meteor>(
                it,
                MoltenLumpRenderer.METEOR,
                Meteor.ROCK,
                burnOf = { meteor -> MeteorLights.of(meteor.colour, meteor.cyclePeriod, meteor.level().gameTime).rock },
                heatFor = { meteor, bySpeed -> meteor.reentryGlow(bySpeed) },
                posing = MeteorPoses::pose,
            )
        },
        RendererForEntity(AgeContent.EJECTA) {
            MoltenLumpRenderer<Ejecta>(
                it,
                MoltenLumpRenderer.EJECTA,
                burnOf = { MoltenLumpRenderer.EJECTA_BURNS },
                streakStretch = MoltenLumpRenderer.EJECTA_STREAK,
                isShown = { fragment -> !fragment.isHeld },
                bloomStretch = MoltenLumpRenderer.EJECTA_BLOOM,
            )
        },
        RendererForEntity(AgeContent.DRIFTING_ORE) { DriftingOreRenderer(it) },
        // Vanilla's lightning, turned to point at what was bitten — see [ArcBoltRenderer].
        RendererForEntity(AgeContent.ARC_BOLT) { ArcBoltRenderer(it) },
        RendererForEntity(AgeContent.LIGHT_PULSE, ::LightPulseRenderer),
        RendererForEntity(AgeContent.ASTRITE_GOLEM, ::AstriteGolemRenderer),
        RendererForEntity(AgeContent.SCARAB, ::ScarabRenderer),
        // The storm is a clock standing in the sky and is drawn by the sky, not as an entity.
        RendererForEntity(AgeContent.METEOR_STORM) { NoopRenderer(it) },
        RendererForEntity(AgeContent.CAVE_IN) { NoopRenderer(it) },
        RendererForEntity(AgeContent.CRUMBLING_COLUMN) { NoopRenderer(it) },
        // Birch's boats until the asset pass: a boat's texture follows its model layer, which no tint reaches.
        RendererForEntity(PalmWood.BOAT) { BoatRenderer(it, ModelLayers.BIRCH_BOAT) },
        RendererForEntity(PalmWood.CHEST_BOAT) { BoatRenderer(it, ModelLayers.BIRCH_CHEST_BOAT) },
    )

    val BLOCK_ENTITY_RENDERERS: List<RendererForBlockEntity<*, *>> = listOf(
        // The fissure's shaft, a block entity drawn by shader rather than by a baked model.
        // In vanilla's place, for the books of ours a lectern can hold; vanilla's own it still draws as before.
        RendererForBlockEntity(BlockEntityTypes.LECTERN) { LecternBookRenderer(it) },
        RendererForBlockEntity(Bookbinder.ENTITY) { BookbinderRenderer(it) },
        RendererForBlockEntity(BookWheels.ENTITY) { BookWheelRenderer(it) },
        RendererForBlockEntity(BookLifts.SHELF_ENTITY) { BookLiftShelfRenderer(it) },
        RendererForBlockEntity(BookFinders.ENTITY) { BookFinderRenderer(it) },
        RendererForBlockEntity(Bookstands.ENTITY) { BookstandRenderer(it) },
        RendererForBlockEntity(DryingRack.ENTITY) { DryingRackRenderer(it) },
        RendererForBlockEntity(AgeContent.TOOLBOX_ENTITY) { ToolboxRenderer(it) },
        RendererForBlockEntity(Optics.EMITTER_ENTITY) { BeamRenderer() },
        RendererForBlockEntity(Optics.COLLECTOR_ENTITY) { SunlightCollectorRenderer(it) },
        RendererForBlockEntity(Optics.RECEIVER_ENTITY) { CarriedLightRenderer() },
        RendererForBlockEntity(Optics.CAPACITOR_ENTITY) { CarriedLightRenderer() },
        RendererForBlockEntity(Optics.MIRROR_ENTITY) { AstriteMirrorRenderer() },
        RendererForBlockEntity(Optics.MERGER_ENTITY) { FocuserRenderer(it) },
        RendererForBlockEntity(Optics.REFLECTOR_ENTITY) { OpticMirrorRenderer(it) },
        RendererForBlockEntity(Optics.SPLITTER_ENTITY) { FocuserRenderer(it) },
        RendererForBlockEntity(Optics.DISPERSION_LENS_ENTITY) { DispersionLensRenderer(it) },
    )

    val MENU_SCREENS: List<ScreenForMenu<*, *>> = listOf(
        ScreenForMenu(AgeContent.WRITERS_DESK_MENU, ::WritersDeskScreen),
        ScreenForMenu(AgeContent.INK_CASE_MENU, ::InkCaseScreen),
        ScreenForMenu(AgeContent.SUPPLY_BIN_MENU, ::SupplyBinScreen),
        ScreenForMenu(AgeContent.GRAMMAR_STUDY_MENU, ::GrammarStudyScreen),
        ScreenForMenu(AgeContent.GRAMMAR_GUIDE_MENU, ::GrammarGuideScreen),
        // Its own screen rather than a line on the desk's -- an implement that does something is the thing
        // you go and look at (Jonah, 2026-09-07).
        ScreenForMenu(AgeContent.SEISMOGRAPH_MENU, ::SeismographScreen),
        ScreenForMenu(AgeContent.CRYSTAL_VIEWER_MENU, ::CrystalViewerScreen),
        ScreenForMenu(Transcriber.MENU, ::TranscriberScreen),
        ScreenForMenu(FrequencyTuner.MENU, ::FrequencyTunerScreen),
        ScreenForMenu(AgeContent.GEOLOGISTS_TOOLS_MENU, ::GeologistsToolsScreen),
        ScreenForMenu(AgeContent.ARCHIVE_MENU, ::ArchiveScreen),
        ScreenForMenu(AgeContent.STATION_MENU, ::StationScreen),
        ScreenForMenu(Compounder.MENU, ::CompounderScreen),
        ScreenForMenu(Bookbinder.MENU, ::BookbinderScreen),
        ScreenForMenu(Optics.EMITTER_MENU, ::AstriteEmitterScreen),
        ScreenForMenu(BookLifts.MENU, ::BookLiftScreen),
        // Vanilla's own container screen: a toolbox is a chest's grid with a fence on what may go in it, and
        // the fence lives in the menu rather than in the drawing.
        ScreenForMenu(AgeContent.TOOLBOX_MENU, ::ContainerScreen),
    )
}
