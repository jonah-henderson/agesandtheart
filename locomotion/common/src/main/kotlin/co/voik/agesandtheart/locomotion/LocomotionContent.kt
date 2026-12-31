package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.content.AgeCreativeTab
import co.voik.agesandtheart.locomotion.ball.CatchConeBlock
import co.voik.agesandtheart.locomotion.ball.CatchConeItem
import co.voik.agesandtheart.locomotion.ball.CrystaliserBlock
import co.voik.agesandtheart.locomotion.ball.CrystaliserItem
import co.voik.agesandtheart.locomotion.ball.CrystaliserBlockEntity
import co.voik.agesandtheart.locomotion.ball.DismountStationBlock
import co.voik.agesandtheart.locomotion.ball.GravityBall
import co.voik.agesandtheart.locomotion.ball.SwitchBlock
import co.voik.agesandtheart.locomotion.ball.BoosterBlock
import co.voik.agesandtheart.locomotion.ball.BoosterItem
import co.voik.agesandtheart.locomotion.ball.BoosterMenu
import co.voik.agesandtheart.locomotion.ball.DetectorBlock
import co.voik.agesandtheart.locomotion.ball.DetectorBlockEntity
import co.voik.agesandtheart.locomotion.ball.DetectorItem
import co.voik.agesandtheart.locomotion.ball.SpinnerBlock
import co.voik.agesandtheart.locomotion.ball.SpinnerRemoteBlock
import co.voik.agesandtheart.locomotion.ball.SpinnerRemoteBlockEntity
import co.voik.agesandtheart.locomotion.ball.SpinnerRemoteItem
import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.BogeyItem
import co.voik.agesandtheart.locomotion.body.StopPlateBlock
import co.voik.agesandtheart.locomotion.body.WideBogeyBlock
import co.voik.agesandtheart.locomotion.cargo.CargoPortBlock
import co.voik.agesandtheart.locomotion.cargo.CargoPortBlockEntity
import co.voik.agesandtheart.locomotion.cargo.CargoPortMenu
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.track.DoorSide
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.StopSettings
import com.mojang.serialization.Codec
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.core.GlobalPos
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.flag.FeatureFlags
import net.minecraft.world.inventory.MenuType
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.WeatheringCopper
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.level.material.PushReaction

/** Everything the companion registers, for each loader to register in its own way. */
object LocomotionContent {
    private val RAIL_CAR_ID: Identifier = Locomotion.id("rail_car")
    private val TRACK_ANCHOR_ID: Identifier = Locomotion.id("track_anchor")
    private val DOCK_ID: Identifier = Locomotion.id("dock")
    private val HOLDING_DOCK_ID: Identifier = Locomotion.id("holding_dock")
    private val TURNTABLE_ID: Identifier = Locomotion.id("turntable")
    private val SUSPENDED_TURNTABLE_ID: Identifier = Locomotion.id("suspended_turntable")
    private val CALL_BUTTON_ID: Identifier = Locomotion.id("call_button")
    private val PAIRED_DOCK_ID: Identifier = Locomotion.id("paired_dock")
    private val TRACK_WRENCH_ID: Identifier = Locomotion.id("track_wrench")
    private val WRENCH_MODE_ID: Identifier = Locomotion.id("wrench_mode")
    private val TRANSFER_FROM_ID: Identifier = Locomotion.id("transfer_from")
    private val STOP_DOORS_ID: Identifier = Locomotion.id("stop_doors")
    private val INSTRUMENT_PANEL_ID: Identifier = Locomotion.id("instrument_panel")
    private val FLAT_INSTRUMENT_PANEL_ID: Identifier = Locomotion.id("flat_instrument_panel")
    private val PANEL_LAYOUT_ID: Identifier = Locomotion.id("panel_layout")
    private val STOP_PLATE_ID: Identifier = Locomotion.id("stop_plate")
    private val CARGO_PORT_ID: Identifier = Locomotion.id("cargo_port")
    private val GUY_WIRE_HOOK_ID: Identifier = Locomotion.id("guy_wire_hook")
    val IRON_WIRE_ID: Identifier = Locomotion.id("iron_wire")
    val IRON_WIRE_SPOOL_ID: Identifier = Locomotion.id("iron_wire_spool")
    val COPPER_WIRE_ID: Identifier = Locomotion.id("copper_wire")
    val COPPER_WIRE_SPOOL_ID: Identifier = Locomotion.id("copper_wire_spool")
    private val GUY_WIRE_FROM_ID: Identifier = Locomotion.id("guy_wire_from")
    private val RAIL_SUPPORT_ID: Identifier = Locomotion.id("rail_support")
    private val GRAVITY_BALL_ID: Identifier = Locomotion.id("gravity_ball")
    private val CRYSTALISER_ID: Identifier = Locomotion.id("crystaliser")
    private val CRYSTALISER_HARNESS_ID: Identifier = Locomotion.id("crystaliser_harness")
    private val DISMOUNT_STATION_ID: Identifier = Locomotion.id("dismount_station")
    private val CATCH_CONE_ID: Identifier = Locomotion.id("catch_cone")
    private val GRAVITY_TRACK_SWITCH_ID: Identifier = Locomotion.id("gravity_track_switch")
    private val BOOSTER_ID: Identifier = Locomotion.id("booster")
    private val DETECTOR_ID: Identifier = Locomotion.id("gravity_track_detector")
    private val SPINNER_ID: Identifier = Locomotion.id("spider_spinner")
    private val SPINNER_REMOTE_ID: Identifier = Locomotion.id("spinner_remote")
    private val PAIRED_SPINNER_ID: Identifier = Locomotion.id("paired_spinner")

    private const val CAR_WIDTH = 2.4f
    private const val CAR_HEIGHT = 2.6f

    /** As far as the longest span can be seen from, so a car is seen wherever its track is. */
    private const val CAR_TRACKING_CHUNKS = 32

    private const val BALL_TRACKING_CHUNKS = 10

    /** How often the server tells clients where a ball is, which they do not follow; its roll is told whenever it changes. */
    private const val BALL_UPDATE_INTERVAL = 20

    private const val ANCHOR_STRENGTH = 1.5f
    private const val CRYSTALISER_STRENGTH = 3.5f
    private const val BUTTON_STRENGTH = 0.5f
    private const val PANEL_STRENGTH = 2.0f
    private const val PORT_STRENGTH = 3.5f

    val RAIL_CAR: EntityType<RailCar> = EntityType.Builder
        .of({ type, level -> RailCar(type, level) }, MobCategory.MISC)
        .noLootTable()
        .noSummon()
        .fireImmune()
        .sized(CAR_WIDTH, CAR_HEIGHT)
        .clientTrackingRange(CAR_TRACKING_CHUNKS)
        .noUpdateInterval()
        .build(ResourceKey.create(Registries.ENTITY_TYPE, RAIL_CAR_ID))

    val GRAVITY_BALL: EntityType<GravityBall> = EntityType.Builder
        .of({ type, level -> GravityBall(type, level) }, MobCategory.MISC)
        .noLootTable()
        .fireImmune()
        .sized(Gauge.BALL_DIAMETER.toFloat(), Gauge.BALL_DIAMETER.toFloat())
        .clientTrackingRange(BALL_TRACKING_CHUNKS)
        .updateInterval(BALL_UPDATE_INTERVAL)
        .build(ResourceKey.create(Registries.ENTITY_TYPE, GRAVITY_BALL_ID))

    /** As vanilla's dispenser is: a block of stone and iron, worked by hand or by redstone. */
    private fun crystaliserProperties(id: Identifier): BlockBehaviour.Properties = BlockBehaviour.Properties.of()
        .setId(ResourceKey.create(Registries.BLOCK, id))
        .mapColor(MapColor.STONE)
        .requiresCorrectToolForDrops()
        .strength(CRYSTALISER_STRENGTH)
        .noOcclusion()

    val CRYSTALISER_BLOCK: Block = CrystaliserBlock(crystaliserProperties(CRYSTALISER_ID), hasAHarness = false)
    val CRYSTALISER_HARNESS_BLOCK: Block = CrystaliserBlock(crystaliserProperties(CRYSTALISER_HARNESS_ID), hasAHarness = true)

    val CRYSTALISER: Item = CrystaliserItem(CRYSTALISER_BLOCK, properties(CRYSTALISER_ID).useBlockDescriptionPrefix())
    val CRYSTALISER_HARNESS: Item = CrystaliserItem(CRYSTALISER_HARNESS_BLOCK, properties(CRYSTALISER_HARNESS_ID).useBlockDescriptionPrefix())

    val CRYSTALISER_ENTITY: BlockEntityType<CrystaliserBlockEntity> =
        BlockEntityType({ pos, state -> CrystaliserBlockEntity(pos, state) }, setOf(CRYSTALISER_BLOCK, CRYSTALISER_HARNESS_BLOCK))

    /**
     * Walked through, and never pushed, since the track it holds would not follow; shaped as the car's block it carries, where
     * it carries one.
     */
    private fun anchorProperties(id: Identifier): BlockBehaviour.Properties = BlockBehaviour.Properties.of()
        .setId(ResourceKey.create(Registries.BLOCK, id))
        .mapColor(MapColor.METAL)
        .strength(ANCHOR_STRENGTH)
        .sound(SoundType.CHAIN)
        .noCollision()
        .noOcclusion()
        .dynamicShape()
        .pushReaction(PushReaction.IMMOVEABLE)

    val TRACK_ANCHOR_BLOCK: Block = SettableAnchorBlock(anchorProperties(TRACK_ANCHOR_ID))
    private val OLD_DOCK_BLOCK: Block = OldStopBlock(anchorProperties(DOCK_ID), AnchorKind.DOCK)
    private val OLD_HOLDING_DOCK_BLOCK: Block = OldStopBlock(anchorProperties(HOLDING_DOCK_ID), AnchorKind.HOLDING_DOCK)
    val DISMOUNT_STATION_BLOCK: Block = DismountStationBlock(anchorProperties(DISMOUNT_STATION_ID))
    val CATCH_CONE_BLOCK: Block = CatchConeBlock(anchorProperties(CATCH_CONE_ID))
    val GRAVITY_TRACK_SWITCH_BLOCK: Block = SwitchBlock(anchorProperties(GRAVITY_TRACK_SWITCH_ID))
    val SPINNER_BLOCK: Block = SpinnerBlock(anchorProperties(SPINNER_ID))
    val BOOSTER_BLOCK: BoosterBlock = BoosterBlock(crystaliserProperties(BOOSTER_ID))
    val DETECTOR_BLOCK: DetectorBlock = DetectorBlock(crystaliserProperties(DETECTOR_ID))
    val TURNTABLE_BLOCK: Block = TurntableBlock(anchorProperties(TURNTABLE_ID), isSuspended = false)
    val SUSPENDED_TURNTABLE_BLOCK: Block = TurntableBlock(anchorProperties(SUSPENDED_TURNTABLE_ID), isSuspended = true)

    val RAIL_SUPPORT_BLOCK: RailSupportBlock = RailSupportBlock(
        BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, RAIL_SUPPORT_ID))
            .mapColor(MapColor.METAL)
            .strength(ANCHOR_STRENGTH)
            .sound(SoundType.CHAIN)
            .noOcclusion()
            .pushReaction(PushReaction.POPPED),
    )

    val TRACK_ANCHOR: Item = BlockItem(TRACK_ANCHOR_BLOCK, properties(TRACK_ANCHOR_ID).useBlockDescriptionPrefix())
    val RAIL_SUPPORT: Item = RailSupportItem(RAIL_SUPPORT_BLOCK, properties(RAIL_SUPPORT_ID).useBlockDescriptionPrefix())
    val DISMOUNT_STATION: Item = BlockItem(DISMOUNT_STATION_BLOCK, properties(DISMOUNT_STATION_ID).useBlockDescriptionPrefix())
    val CATCH_CONE: Item = CatchConeItem(CATCH_CONE_BLOCK, properties(CATCH_CONE_ID).useBlockDescriptionPrefix())
    val GRAVITY_TRACK_SWITCH: Item = BlockItem(GRAVITY_TRACK_SWITCH_BLOCK, properties(GRAVITY_TRACK_SWITCH_ID).useBlockDescriptionPrefix())
    val BOOSTER: Item = BoosterItem(BOOSTER_BLOCK, properties(BOOSTER_ID).useBlockDescriptionPrefix())
    val DETECTOR: Item = DetectorItem(DETECTOR_BLOCK, properties(DETECTOR_ID).useBlockDescriptionPrefix())
    val SPINNER: Item = BlockItem(SPINNER_BLOCK, properties(SPINNER_ID).useBlockDescriptionPrefix())
    val SPINNER_REMOTE_BLOCK: Block = SpinnerRemoteBlock(crystaliserProperties(SPINNER_REMOTE_ID))
    val SPINNER_REMOTE: Item = SpinnerRemoteItem(SPINNER_REMOTE_BLOCK, properties(SPINNER_REMOTE_ID).useBlockDescriptionPrefix())
    val SPINNER_REMOTE_ENTITY: BlockEntityType<SpinnerRemoteBlockEntity> = BlockEntityType({ pos, state -> SpinnerRemoteBlockEntity(pos, state) }, setOf(SPINNER_REMOTE_BLOCK))
    val BOOSTER_MENU: MenuType<BoosterMenu> = MenuType({ containerId, _ -> BoosterMenu(containerId) }, FeatureFlags.VANILLA_SET)
    val DETECTOR_ENTITY: BlockEntityType<DetectorBlockEntity> = BlockEntityType({ pos, state -> DetectorBlockEntity(pos, state) }, setOf(DETECTOR_BLOCK))

    /** What a turntable is placed with, over the anchor ending a straight span: not a block placed anywhere else. */
    val TURNTABLE: Item = Item(properties(TURNTABLE_ID))

    /** The same, for a turntable carried from above, for hanging cars. */
    val SUSPENDED_TURNTABLE: Item = Item(properties(SUSPENDED_TURNTABLE_ID))


    val TRACK_ANCHOR_ENTITY: BlockEntityType<TrackAnchorBlockEntity> =
        BlockEntityType({ pos, state -> TrackAnchorBlockEntity(pos, state) }, setOf(TRACK_ANCHOR_BLOCK, OLD_DOCK_BLOCK, OLD_HOLDING_DOCK_BLOCK, TURNTABLE_BLOCK, SUSPENDED_TURNTABLE_BLOCK, DISMOUNT_STATION_BLOCK, CATCH_CONE_BLOCK, GRAVITY_TRACK_SWITCH_BLOCK, SPINNER_BLOCK))

    /** The dock a call button was paired with, on the item and so on the button placed from it. */
    val PAIRED_DOCK: DataComponentType<GlobalPos> = DataComponentType.builder<GlobalPos>()
        .persistent(GlobalPos.CODEC)
        .networkSynchronized(GlobalPos.STREAM_CODEC)
        .build()

    /** The spinner a remote was paired with, on the item and so on the remote placed from it. */
    val PAIRED_SPINNER: DataComponentType<GlobalPos> = DataComponentType.builder<GlobalPos>()
        .persistent(GlobalPos.CODEC)
        .networkSynchronized(GlobalPos.STREAM_CODEC)
        .build()

    /** Which of a car's doors open at the dock placed from the item, where not all of them. */
    val STOP_DOORS: DataComponentType<Set<DoorSide>> = DataComponentType.builder<Set<DoorSide>>()
        .persistent(StopSettings.DOORS_CODEC)
        .networkSynchronized(ByteBufCodecs.fromCodec(StopSettings.DOORS_CODEC))
        .build()

    /** As vanilla's buttons are: walked through, quickly broken, and knocked off by a piston. */
    val CALL_BUTTON_BLOCK: Block = CallButtonBlock(
        BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, CALL_BUTTON_ID))
            .noCollision()
            .strength(BUTTON_STRENGTH)
            .pushReaction(PushReaction.POPPED),
    )

    val CALL_BUTTON: Item = CallButtonItem(CALL_BUTTON_BLOCK, properties(CALL_BUTTON_ID).useBlockDescriptionPrefix())

    val CALL_BUTTON_ENTITY: BlockEntityType<CallButtonBlockEntity> =
        BlockEntityType({ pos, state -> CallButtonBlockEntity(pos, state) }, setOf(CALL_BUTTON_BLOCK))

    private fun panelProperties(id: Identifier): BlockBehaviour.Properties = BlockBehaviour.Properties.of()
        .setId(ResourceKey.create(Registries.BLOCK, id))
        .mapColor(MapColor.METAL)
        .strength(PANEL_STRENGTH)
        .sound(SoundType.METAL)
        .noOcclusion()

    val INSTRUMENT_PANEL_BLOCK: Block = InstrumentPanelBlock(panelProperties(INSTRUMENT_PANEL_ID))

    val INSTRUMENT_PANEL: Item = BlockItem(INSTRUMENT_PANEL_BLOCK, properties(INSTRUMENT_PANEL_ID).useBlockDescriptionPrefix())

    val FLAT_INSTRUMENT_PANEL_BLOCK: Block = FlatInstrumentPanelBlock(panelProperties(FLAT_INSTRUMENT_PANEL_ID))

    val FLAT_INSTRUMENT_PANEL: Item = BlockItem(FLAT_INSTRUMENT_PANEL_BLOCK, properties(FLAT_INSTRUMENT_PANEL_ID).useBlockDescriptionPrefix())

    val INSTRUMENT_PANEL_ENTITY: BlockEntityType<InstrumentPanelBlockEntity> =
        BlockEntityType({ pos, state -> InstrumentPanelBlockEntity(pos, state) }, setOf(INSTRUMENT_PANEL_BLOCK, FLAT_INSTRUMENT_PANEL_BLOCK))

    /** As vanilla's weighted pressure plates are, to stand on. */
    val STOP_PLATE_BLOCK: Block = StopPlateBlock(
        BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, STOP_PLATE_ID))
            .mapColor(MapColor.METAL)
            .strength(BUTTON_STRENGTH)
            .sound(SoundType.METAL)
            .noCollision()
            .pushReaction(PushReaction.POPPED),
    )

    val STOP_PLATE: Item = BlockItem(STOP_PLATE_BLOCK, properties(STOP_PLATE_ID).useBlockDescriptionPrefix())

    /** As vanilla's dropper is: a block of stone and iron, carried on a car as any other. */
    val CARGO_PORT_BLOCK: Block = CargoPortBlock(
        BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, CARGO_PORT_ID))
            .mapColor(MapColor.STONE)
            .requiresCorrectToolForDrops()
            .strength(PORT_STRENGTH),
    )

    val CARGO_PORT: Item = BlockItem(CARGO_PORT_BLOCK, properties(CARGO_PORT_ID).useBlockDescriptionPrefix())

    val CARGO_PORT_ENTITY: BlockEntityType<CargoPortBlockEntity> =
        BlockEntityType({ pos, state -> CargoPortBlockEntity(pos, state) }, setOf(CARGO_PORT_BLOCK))

    val CARGO_PORT_MENU: MenuType<CargoPortMenu> = MenuType({ containerId, inventory -> CargoPortMenu(containerId, inventory) }, FeatureFlags.VANILLA_SET)

    /** The controls a broken panel carried, on its item and so on the panel placed from it. */
    val PANEL_LAYOUT: DataComponentType<PanelLayout> = DataComponentType.builder<PanelLayout>()
        .persistent(PanelLayout.CODEC)
        .networkSynchronized(ByteBufCodecs.fromCodec(PanelLayout.CODEC))
        .build()

    private fun bogeyProperties(id: Identifier): BlockBehaviour.Properties = BlockBehaviour.Properties.of()
        .setId(ResourceKey.create(Registries.BLOCK, id))
        .mapColor(MapColor.METAL)
        .strength(PANEL_STRENGTH)
        .sound(SoundType.METAL)
        .noOcclusion()
        .pushReaction(PushReaction.IMMOVEABLE)

    private fun bogeyId(gauge: Gauge): Identifier = Locomotion.id("${gauge.serializedName}_bogey")

    /** A bogey's block for each gauge cars ride, named for it: `narrow_bogey` and so on; wide's two blocks side by side. All are the one [BOGEY] item. */
    val BOGEY_BLOCKS: Map<Gauge, BogeyBlock> = Gauge.CAR_GAUGES.associateWith { gauge ->
        if (gauge == Gauge.WIDE) WideBogeyBlock(bogeyProperties(bogeyId(gauge))) else BogeyBlock(gauge, bogeyProperties(bogeyId(gauge)))
    }

    private val BOGEY_ID: Identifier = Locomotion.id("bogey")

    /** The one bogey, which takes the gauge of the track it is put on, and placed anywhere else looks like the narrow one. */
    val BOGEY: Item = BogeyItem(BOGEY_BLOCKS.getValue(Gauge.NARROW), properties(BOGEY_ID))

    /** The plain bogey for [gauge], where cars ride it. */
    fun bogeyFor(gauge: Gauge): BogeyBlock? = BOGEY_BLOCKS[gauge]

    /** Track of each gauge, named for it: `standard_track` and so on. */
    val TRACKS: Map<Gauge, TrackItem> = Gauge.entries.associateWith { gauge -> TrackItem(gauge, properties(trackId(gauge))) }

    val TRACK_WRENCH: Item = TrackWrenchItem(properties(TRACK_WRENCH_ID).stacksTo(1))

    /** The mode a track wrench once had, which nothing reads: a wrench saved with one could not be loaded were it unknown. */
    private val OLD_WRENCH_MODE: DataComponentType<String> = DataComponentType.builder<String>()
        .persistent(Codec.STRING)
        .networkSynchronized(ByteBufCodecs.STRING_UTF8)
        .build()

    /** The anchor a track wrench began a transfer at, until it is laid. */
    val TRANSFER_FROM: DataComponentType<GlobalPos> = DataComponentType.builder<GlobalPos>()
        .persistent(GlobalPos.CODEC)
        .networkSynchronized(GlobalPos.STREAM_CODEC)
        .build()

    /** `iron_guy_wire_hook`, `copper_guy_wire_hook`, `waxed_exposed_copper_guy_wire_hook` and so on. */
    private fun hookId(metal: HookMetal): Identifier {
        val waxed = if (metal.isWaxed) "waxed_" else ""
        val weathered = when (metal.weather) {
            null -> "iron"
            WeatheringCopper.WeatherState.UNAFFECTED -> "copper"
            else -> "${metal.weather.serializedName}_copper"
        }
        return Locomotion.id("$waxed${weathered}_guy_wire_hook")
    }

    /** As a chain is to the ear, and as a button is to the hand: walked through, quickly broken, and knocked off by a piston. */
    private fun hookBlock(metal: HookMetal): Block {
        val properties = BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, hookId(metal)))
            .mapColor(if (metal.isCopper) MapColor.COLOR_ORANGE else MapColor.METAL)
            .noCollision()
            .noOcclusion()
            .strength(BUTTON_STRENGTH)
            .sound(if (metal.isCopper) SoundType.COPPER else SoundType.CHAIN)
            .pushReaction(PushReaction.POPPED)
        val weather = metal.weather
        return if (weather != null && !metal.isWaxed) WeatheringGuyWireHookBlock(properties, weather) else GuyWireHookBlock(properties, metal)
    }

    /** Every hook, iron first, then copper by age, then waxed copper by age. */
    val GUY_WIRE_HOOKS: Map<HookMetal, Block> = (listOf(HookMetal.IRON) + HookMetal.COPPER).associateWith(::hookBlock)

    val GUY_WIRE_HOOK_ENTITY: BlockEntityType<GuyWireHookBlockEntity> =
        BlockEntityType({ pos, state -> GuyWireHookBlockEntity(pos, state) }, GUY_WIRE_HOOKS.values.toSet())

    private val GUY_WIRE_HOOK_ITEMS: Map<HookMetal, Item> =
        GUY_WIRE_HOOKS.mapValues { (metal, block) -> GuyWireHookItem(block, properties(hookId(metal)).useBlockDescriptionPrefix()) }

    val IRON_WIRE: Item = Item(properties(IRON_WIRE_ID))
    val IRON_WIRE_SPOOL: Item = GuyWireSpoolItem(properties(IRON_WIRE_SPOOL_ID))
    val COPPER_WIRE: Item = Item(properties(COPPER_WIRE_ID))
    val COPPER_WIRE_SPOOL: Item = GuyWireSpoolItem(properties(COPPER_WIRE_SPOOL_ID))

    /** The hook a guy wire in hand was first used to put up, until the wire is strung from it. */
    val GUY_WIRE_FROM: DataComponentType<GlobalPos> = DataComponentType.builder<GlobalPos>()
        .persistent(GlobalPos.CODEC)
        .networkSynchronized(GlobalPos.STREAM_CODEC)
        .build()

    private fun trackId(gauge: Gauge): Identifier = Locomotion.id("${gauge.serializedName}_track")

    val entities: List<Pair<Identifier, EntityType<*>>> = listOf(RAIL_CAR_ID to RAIL_CAR, GRAVITY_BALL_ID to GRAVITY_BALL)

    val blocks: List<Pair<Identifier, Block>> =
        listOf(
            TRACK_ANCHOR_ID to TRACK_ANCHOR_BLOCK,
            DOCK_ID to OLD_DOCK_BLOCK,
            HOLDING_DOCK_ID to OLD_HOLDING_DOCK_BLOCK,
            TURNTABLE_ID to TURNTABLE_BLOCK,
            SUSPENDED_TURNTABLE_ID to SUSPENDED_TURNTABLE_BLOCK,
            CALL_BUTTON_ID to CALL_BUTTON_BLOCK,
            INSTRUMENT_PANEL_ID to INSTRUMENT_PANEL_BLOCK,
            FLAT_INSTRUMENT_PANEL_ID to FLAT_INSTRUMENT_PANEL_BLOCK,
            STOP_PLATE_ID to STOP_PLATE_BLOCK,
            CARGO_PORT_ID to CARGO_PORT_BLOCK,
            RAIL_SUPPORT_ID to RAIL_SUPPORT_BLOCK,
            CRYSTALISER_ID to CRYSTALISER_BLOCK,
            CRYSTALISER_HARNESS_ID to CRYSTALISER_HARNESS_BLOCK,
            DISMOUNT_STATION_ID to DISMOUNT_STATION_BLOCK,
            CATCH_CONE_ID to CATCH_CONE_BLOCK,
            GRAVITY_TRACK_SWITCH_ID to GRAVITY_TRACK_SWITCH_BLOCK,
            BOOSTER_ID to BOOSTER_BLOCK,
            DETECTOR_ID to DETECTOR_BLOCK,
            SPINNER_ID to SPINNER_BLOCK,
            SPINNER_REMOTE_ID to SPINNER_REMOTE_BLOCK,
        ) + BOGEY_BLOCKS.map { (gauge, block) -> bogeyId(gauge) to block } + GUY_WIRE_HOOKS.map { (metal, block) -> hookId(metal) to block }

    val blockEntities: List<Pair<Identifier, BlockEntityType<*>>> =
        listOf(TRACK_ANCHOR_ID to TRACK_ANCHOR_ENTITY, CALL_BUTTON_ID to CALL_BUTTON_ENTITY, INSTRUMENT_PANEL_ID to INSTRUMENT_PANEL_ENTITY, CARGO_PORT_ID to CARGO_PORT_ENTITY, GUY_WIRE_HOOK_ID to GUY_WIRE_HOOK_ENTITY, CRYSTALISER_ID to CRYSTALISER_ENTITY, DETECTOR_ID to DETECTOR_ENTITY, SPINNER_REMOTE_ID to SPINNER_REMOTE_ENTITY)

    val menus: List<Pair<Identifier, MenuType<*>>> = listOf(CARGO_PORT_ID to CARGO_PORT_MENU, BOOSTER_ID to BOOSTER_MENU)

    val dataComponents: List<Pair<Identifier, DataComponentType<*>>> = listOf(PAIRED_DOCK_ID to PAIRED_DOCK, PAIRED_SPINNER_ID to PAIRED_SPINNER, STOP_DOORS_ID to STOP_DOORS, PANEL_LAYOUT_ID to PANEL_LAYOUT, GUY_WIRE_FROM_ID to GUY_WIRE_FROM, WRENCH_MODE_ID to OLD_WRENCH_MODE, TRANSFER_FROM_ID to TRANSFER_FROM)

    val items: List<Pair<Identifier, Item>> =
        listOf(TRACK_ANCHOR_ID to TRACK_ANCHOR, TRACK_WRENCH_ID to TRACK_WRENCH, TURNTABLE_ID to TURNTABLE, SUSPENDED_TURNTABLE_ID to SUSPENDED_TURNTABLE, CALL_BUTTON_ID to CALL_BUTTON, INSTRUMENT_PANEL_ID to INSTRUMENT_PANEL, FLAT_INSTRUMENT_PANEL_ID to FLAT_INSTRUMENT_PANEL, STOP_PLATE_ID to STOP_PLATE, CARGO_PORT_ID to CARGO_PORT, IRON_WIRE_ID to IRON_WIRE, IRON_WIRE_SPOOL_ID to IRON_WIRE_SPOOL, COPPER_WIRE_ID to COPPER_WIRE, COPPER_WIRE_SPOOL_ID to COPPER_WIRE_SPOOL, RAIL_SUPPORT_ID to RAIL_SUPPORT, CRYSTALISER_ID to CRYSTALISER, CRYSTALISER_HARNESS_ID to CRYSTALISER_HARNESS, DISMOUNT_STATION_ID to DISMOUNT_STATION, CATCH_CONE_ID to CATCH_CONE, GRAVITY_TRACK_SWITCH_ID to GRAVITY_TRACK_SWITCH, BOOSTER_ID to BOOSTER, DETECTOR_ID to DETECTOR, SPINNER_ID to SPINNER, SPINNER_REMOTE_ID to SPINNER_REMOTE) +
            TRACKS.map { (gauge, item) -> trackId(gauge) to item } + (BOGEY_ID to BOGEY) +
            GUY_WIRE_HOOK_ITEMS.map { (metal, item) -> hookId(metal) to item }

    /** Ages and the Art's creative tab, where the companion's items are shown. */
    val TAB: ResourceKey<CreativeModeTab> = ResourceKey.create(Registries.CREATIVE_MODE_TAB, AgeCreativeTab.ID)

    val shownInTheTab: List<Item> = listOf(TRACK_ANCHOR, TRACK_WRENCH, TURNTABLE, SUSPENDED_TURNTABLE, CALL_BUTTON) + TRACKS.values + INSTRUMENT_PANEL + FLAT_INSTRUMENT_PANEL + BOGEY + STOP_PLATE + CARGO_PORT + GUY_WIRE_HOOK_ITEMS.values +
        IRON_WIRE + IRON_WIRE_SPOOL + COPPER_WIRE + COPPER_WIRE_SPOOL + RAIL_SUPPORT + CRYSTALISER + CRYSTALISER_HARNESS + DISMOUNT_STATION + CATCH_CONE + GRAVITY_TRACK_SWITCH + BOOSTER + DETECTOR + SPINNER + SPINNER_REMOTE

    private fun properties(id: Identifier): Item.Properties = Item.Properties().setId(ResourceKey.create(Registries.ITEM, id))
}
