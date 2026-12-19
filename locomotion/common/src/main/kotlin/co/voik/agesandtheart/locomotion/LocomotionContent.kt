package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.content.AgeCreativeTab
import co.voik.agesandtheart.locomotion.track.TrackStyle
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.level.material.PushReaction

/** Everything the companion registers, for each loader to register in its own way. */
object LocomotionContent {
    private val RAIL_CAR_ID: Identifier = Locomotion.id("rail_car")
    private val TRACK_ANCHOR_ID: Identifier = Locomotion.id("track_anchor")

    private const val CAR_WIDTH = 2.4f
    private const val CAR_HEIGHT = 2.6f

    /** As far as the longest span can be seen from, so a car is seen wherever its track is. */
    private const val CAR_TRACKING_CHUNKS = 32

    private const val ANCHOR_STRENGTH = 1.5f

    val RAIL_CAR: EntityType<RailCar> = EntityType.Builder
        .of({ type, level -> RailCar(type, level) }, MobCategory.MISC)
        .noLootTable()
        .noSummon()
        .fireImmune()
        .sized(CAR_WIDTH, CAR_HEIGHT)
        .clientTrackingRange(CAR_TRACKING_CHUNKS)
        .noUpdateInterval()
        .build(ResourceKey.create(Registries.ENTITY_TYPE, RAIL_CAR_ID))

    /** Walked through, and never pushed, since the track it holds would not follow. */
    val TRACK_ANCHOR_BLOCK: Block = TrackAnchorBlock(
        BlockBehaviour.Properties.of()
            .setId(ResourceKey.create(Registries.BLOCK, TRACK_ANCHOR_ID))
            .mapColor(MapColor.METAL)
            .strength(ANCHOR_STRENGTH)
            .sound(SoundType.CHAIN)
            .noCollision()
            .noOcclusion()
            .pushReaction(PushReaction.IMMOVEABLE),
    )

    val TRACK_ANCHOR: Item = BlockItem(TRACK_ANCHOR_BLOCK, properties(TRACK_ANCHOR_ID).useBlockDescriptionPrefix())

    val TRACK_ANCHOR_ENTITY: BlockEntityType<TrackAnchorBlockEntity> =
        BlockEntityType({ pos, state -> TrackAnchorBlockEntity(pos, state) }, setOf(TRACK_ANCHOR_BLOCK))

    /** Track of each style, named for it: `two_rails_hanging_track` and so on. */
    val TRACKS: Map<TrackStyle, TrackItem> = TrackStyle.ALL.associateWith { style -> TrackItem(style, properties(trackId(style))) }

    private fun trackId(style: TrackStyle): Identifier = Locomotion.id("${style.key}_track")

    val entities: List<Pair<Identifier, EntityType<*>>> = listOf(RAIL_CAR_ID to RAIL_CAR)

    val blocks: List<Pair<Identifier, Block>> = listOf(TRACK_ANCHOR_ID to TRACK_ANCHOR_BLOCK)

    val blockEntities: List<Pair<Identifier, BlockEntityType<*>>> = listOf(TRACK_ANCHOR_ID to TRACK_ANCHOR_ENTITY)

    val items: List<Pair<Identifier, Item>> =
        listOf(TRACK_ANCHOR_ID to TRACK_ANCHOR) + TRACKS.map { (style, item) -> trackId(style) to item }

    /** Ages and the Art's creative tab, where the companion's items are shown. */
    val TAB: ResourceKey<CreativeModeTab> = ResourceKey.create(Registries.CREATIVE_MODE_TAB, AgeCreativeTab.ID)

    val shownInTheTab: List<Item> = listOf(TRACK_ANCHOR) + TRACKS.values

    private fun properties(id: Identifier): Item.Properties = Item.Properties().setId(ResourceKey.create(Registries.ITEM, id))
}
