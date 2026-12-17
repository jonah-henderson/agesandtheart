package co.voik.agesandtheart.optics

import co.voik.agesandtheart.location
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.sounds.SoundEvent
import net.minecraft.util.Mth
import net.minecraft.world.flag.FeatureFlags
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.level.material.PushReaction

/**
 * Astrite's optics (design §7.4): the lens and mirror, the collector gathering sunlight, the emitter focusing it into a
 * laser, the reflector, splitter, merger and receiver a beam runs between, the conduit carrying light between them, and
 * the dispersion lens spreading it over a cone as real light, the capacitor storing it, and the station it is ridden from
 * and to.
 */
object Optics {
    val LENS_ID: Identifier = "astrite_lens".location()
    val MIRROR_ID: Identifier = "astrite_mirror".location()
    val EMITTER_ID: Identifier = "astrite_emitter".location()
    val RECEIVER_ID: Identifier = "astrite_receiver".location()
    val REFLECTOR_ID: Identifier = "astrite_reflector".location()
    val COLLECTOR_ID: Identifier = "astrite_collector".location()
    val CONDUIT_ID: Identifier = "astrite_conduit".location()
    val SPLITTER_ID: Identifier = "astrite_splitter".location()
    val MERGER_ID: Identifier = "astrite_merger".location()
    val VERTICAL_REFLECTOR_ID: Identifier = "vertical_astrite_reflector".location()
    val VERTICAL_SPLITTER_ID: Identifier = "vertical_astrite_splitter".location()
    val VERTICAL_MERGER_ID: Identifier = "vertical_astrite_merger".location()
    val DISPERSION_LENS_ID: Identifier = "astrite_disperser".location()
    val DISPERSED_LIGHT_ID: Identifier = "dispersed_light".location()
    val CAPACITOR_ID: Identifier = "astrite_capacitor".location()
    val STATION_ID: Identifier = "astrite_terminal".location()

    private const val STRENGTH = 3.0f
    private const val CONDUIT_STRENGTH = 0.5f
    private const val MIRROR_STRENGTH = 0.3f

    private const val STATION_LIGHT = 7

    /** How brightly a full capacitor lights what is round it. */
    private const val CAPACITOR_LIGHT = 12

    /** Vanilla's own light block's: never broken by hand, never by a blast. */
    private const val UNBREAKABLE = -1.0f
    private const val UNBLASTABLE = 3600000.8f

    private fun properties(id: Identifier): BlockBehaviour.Properties = BlockBehaviour.Properties.of()
        .setId(ResourceKey.create(Registries.BLOCK, id))
        .mapColor(MapColor.COLOR_PURPLE)
        .strength(STRENGTH)
        .sound(SoundType.AMETHYST)
        .requiresCorrectToolForDrops()

    private fun itemFor(block: Block, id: Identifier): Item =
        BlockItem(block, Item.Properties().setId(ResourceKey.create(Registries.ITEM, id)).useBlockDescriptionPrefix())

    val LENS: Item = Item(Item.Properties().setId(ResourceKey.create(Registries.ITEM, LENS_ID)))

    val EMITTER: AstriteEmitterBlock = AstriteEmitterBlock(properties(EMITTER_ID).noOcclusion())
    val RECEIVER: BeamReceiverBlock = BeamReceiverBlock(properties(RECEIVER_ID).noOcclusion())
    val REFLECTOR: ReflectorBlock = ReflectorBlock(properties(REFLECTOR_ID).noOcclusion(), OpticPlane.HORIZONTAL)
    val VERTICAL_REFLECTOR: ReflectorBlock = ReflectorBlock(properties(VERTICAL_REFLECTOR_ID).noOcclusion(), OpticPlane.VERTICAL)
    val SPLITTER: BeamSplitterBlock = BeamSplitterBlock(properties(SPLITTER_ID).noOcclusion(), OpticPlane.HORIZONTAL)
    val VERTICAL_SPLITTER: BeamSplitterBlock = BeamSplitterBlock(properties(VERTICAL_SPLITTER_ID).noOcclusion(), OpticPlane.VERTICAL)
    val MERGER: BeamMergerBlock = BeamMergerBlock(properties(MERGER_ID).noOcclusion(), OpticPlane.HORIZONTAL)
    val VERTICAL_MERGER: BeamMergerBlock = BeamMergerBlock(properties(VERTICAL_MERGER_ID).noOcclusion(), OpticPlane.VERTICAL)
    val COLLECTOR: SunlightCollectorBlock = SunlightCollectorBlock(properties(COLLECTOR_ID).noOcclusion())
    val MIRROR_BLOCK: AstriteMirrorBlock = AstriteMirrorBlock(properties(MIRROR_ID).strength(MIRROR_STRENGTH).sound(SoundType.GLASS).noOcclusion())
    val DISPERSION_LENS: DispersionLensBlock = DispersionLensBlock(properties(DISPERSION_LENS_ID).noOcclusion())
    val DISPERSED_LIGHT: DispersedLightBlock = DispersedLightBlock(
        BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, DISPERSED_LIGHT_ID))
            .replaceable()
            .noCollision()
            .noOcclusion()
            .noLootTable()
            .strength(UNBREAKABLE, UNBLASTABLE)
            .pushReaction(PushReaction.POPPED)
            .lightLevel { DispersedLightBlock.BRIGHTNESS },
    )
    val CAPACITOR: CapacitorBlock = CapacitorBlock(
        properties(CAPACITOR_ID).noOcclusion().lightLevel { state ->
            Mth.positiveCeilDiv(state.getValue(CapacitorBlock.FILL) * CAPACITOR_LIGHT, CapacitorBlock.FULLEST)
        },
    )
    val CONDUIT: OpticalConduitBlock = OpticalConduitBlock(
        properties(CONDUIT_ID).strength(CONDUIT_STRENGTH).sound(SoundType.GLASS).noOcclusion().isRedstoneConductor { _, _, _ -> false },
    )

    val STATION: LightStationBlock = LightStationBlock(
        properties(STATION_ID).noOcclusion().lightLevel { state -> if (state.getValue(LightStationBlock.LIT)) STATION_LIGHT else 0 },
    )

    val EMITTER_ITEM: Item = itemFor(EMITTER, EMITTER_ID)
    val RECEIVER_ITEM: Item = itemFor(RECEIVER, RECEIVER_ID)
    val REFLECTOR_ITEM: Item = itemFor(REFLECTOR, REFLECTOR_ID)

    /** Kept under its own item name, since it was an item before it could be placed. */
    val MIRROR: Item = BlockItem(MIRROR_BLOCK, Item.Properties().setId(ResourceKey.create(Registries.ITEM, MIRROR_ID)))
    val COLLECTOR_ITEM: Item = itemFor(COLLECTOR, COLLECTOR_ID)
    val SPLITTER_ITEM: Item = itemFor(SPLITTER, SPLITTER_ID)
    val MERGER_ITEM: Item = itemFor(MERGER, MERGER_ID)
    val VERTICAL_REFLECTOR_ITEM: Item = itemFor(VERTICAL_REFLECTOR, VERTICAL_REFLECTOR_ID)
    val VERTICAL_SPLITTER_ITEM: Item = itemFor(VERTICAL_SPLITTER, VERTICAL_SPLITTER_ID)
    val VERTICAL_MERGER_ITEM: Item = itemFor(VERTICAL_MERGER, VERTICAL_MERGER_ID)
    val CONDUIT_ITEM: Item = itemFor(CONDUIT, CONDUIT_ID)
    val DISPERSION_LENS_ITEM: Item = itemFor(DISPERSION_LENS, DISPERSION_LENS_ID)
    val CAPACITOR_ITEM: Item = itemFor(CAPACITOR, CAPACITOR_ID)
    val STATION_ITEM: Item = itemFor(STATION, STATION_ID)

    val EMITTER_MENU: MenuType<AstriteEmitterMenu> = MenuType(
        { containerId, inventory -> AstriteEmitterMenu(containerId, inventory) },
        FeatureFlags.VANILLA_SET,
    )

    val EMITTER_ENTITY: BlockEntityType<AstriteEmitterBlockEntity> =
        BlockEntityType({ pos, state -> AstriteEmitterBlockEntity(pos, state) }, setOf(EMITTER))
    val RECEIVER_ENTITY: BlockEntityType<BeamReceiverBlockEntity> =
        BlockEntityType({ pos, state -> BeamReceiverBlockEntity(pos, state) }, setOf(RECEIVER))
    val COLLECTOR_ENTITY: BlockEntityType<SunlightCollectorBlockEntity> =
        BlockEntityType({ pos, state -> SunlightCollectorBlockEntity(pos, state) }, setOf(COLLECTOR))
    val REFLECTOR_ENTITY: BlockEntityType<ReflectorBlockEntity> =
        BlockEntityType({ pos, state -> ReflectorBlockEntity(pos, state) }, setOf(REFLECTOR, VERTICAL_REFLECTOR))
    val SPLITTER_ENTITY: BlockEntityType<BeamSplitterBlockEntity> =
        BlockEntityType({ pos, state -> BeamSplitterBlockEntity(pos, state) }, setOf(SPLITTER, VERTICAL_SPLITTER))
    val MERGER_ENTITY: BlockEntityType<BeamMergerBlockEntity> =
        BlockEntityType({ pos, state -> BeamMergerBlockEntity(pos, state) }, setOf(MERGER, VERTICAL_MERGER))
    val MIRROR_ENTITY: BlockEntityType<AstriteMirrorBlockEntity> =
        BlockEntityType({ pos, state -> AstriteMirrorBlockEntity(pos, state) }, setOf(MIRROR_BLOCK))
    val DISPERSION_LENS_ENTITY: BlockEntityType<DispersionLensBlockEntity> =
        BlockEntityType({ pos, state -> DispersionLensBlockEntity(pos, state) }, setOf(DISPERSION_LENS))

    val CAPACITOR_ENTITY: BlockEntityType<CapacitorBlockEntity> =
        BlockEntityType({ pos, state -> CapacitorBlockEntity(pos, state) }, setOf(CAPACITOR))

    val STATION_ENTITY: BlockEntityType<LightStationBlockEntity> =
        BlockEntityType({ pos, state -> LightStationBlockEntity(pos, state) }, setOf(STATION))

    val BLOCKS: List<Pair<Identifier, Block>> = listOf(
        EMITTER_ID to EMITTER,
        RECEIVER_ID to RECEIVER,
        REFLECTOR_ID to REFLECTOR,
        COLLECTOR_ID to COLLECTOR,
        CONDUIT_ID to CONDUIT,
        MIRROR_ID to MIRROR_BLOCK,
        SPLITTER_ID to SPLITTER,
        MERGER_ID to MERGER,
        VERTICAL_REFLECTOR_ID to VERTICAL_REFLECTOR,
        VERTICAL_SPLITTER_ID to VERTICAL_SPLITTER,
        VERTICAL_MERGER_ID to VERTICAL_MERGER,
        DISPERSION_LENS_ID to DISPERSION_LENS,
        DISPERSED_LIGHT_ID to DISPERSED_LIGHT,
        CAPACITOR_ID to CAPACITOR,
        STATION_ID to STATION,
    )
    val ITEMS: List<Pair<Identifier, Item>> = listOf(
        LENS_ID to LENS,
        MIRROR_ID to MIRROR,
        EMITTER_ID to EMITTER_ITEM,
        RECEIVER_ID to RECEIVER_ITEM,
        REFLECTOR_ID to REFLECTOR_ITEM,
        COLLECTOR_ID to COLLECTOR_ITEM,
        CONDUIT_ID to CONDUIT_ITEM,
        SPLITTER_ID to SPLITTER_ITEM,
        MERGER_ID to MERGER_ITEM,
        VERTICAL_REFLECTOR_ID to VERTICAL_REFLECTOR_ITEM,
        VERTICAL_SPLITTER_ID to VERTICAL_SPLITTER_ITEM,
        VERTICAL_MERGER_ID to VERTICAL_MERGER_ITEM,
        DISPERSION_LENS_ID to DISPERSION_LENS_ITEM,
        CAPACITOR_ID to CAPACITOR_ITEM,
        STATION_ID to STATION_ITEM,
    )
    private val COLLECTOR_SERVO_SOUND_ID: Identifier = "block.astrite_collector.servo".location()
    private val COLLECTOR_LOCK_SOUND_ID: Identifier = "block.astrite_collector.lock".location()

    /** A collector's servo, driving its neck and leaves out or in, and each leaf locking as it comes fully out. */
    val COLLECTOR_SERVO_SOUND: SoundEvent = SoundEvent.createVariableRangeEvent(COLLECTOR_SERVO_SOUND_ID)
    val COLLECTOR_LOCK_SOUND: SoundEvent = SoundEvent.createVariableRangeEvent(COLLECTOR_LOCK_SOUND_ID)

    val soundEvents: List<Pair<Identifier, SoundEvent>> = listOf(
        COLLECTOR_SERVO_SOUND_ID to COLLECTOR_SERVO_SOUND,
        COLLECTOR_LOCK_SOUND_ID to COLLECTOR_LOCK_SOUND,
    )
    val BLOCK_ENTITIES: List<Pair<Identifier, BlockEntityType<*>>> = listOf(
        EMITTER_ID to EMITTER_ENTITY,
        RECEIVER_ID to RECEIVER_ENTITY,
        COLLECTOR_ID to COLLECTOR_ENTITY,
        MIRROR_ID to MIRROR_ENTITY,
        MERGER_ID to MERGER_ENTITY,
        REFLECTOR_ID to REFLECTOR_ENTITY,
        SPLITTER_ID to SPLITTER_ENTITY,
        DISPERSION_LENS_ID to DISPERSION_LENS_ENTITY,
        CAPACITOR_ID to CAPACITOR_ENTITY,
        STATION_ID to STATION_ENTITY,
    )
}
