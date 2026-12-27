package co.voik.agesandtheart.worldgen.feature

import co.voik.agesandtheart.location
import net.minecraft.core.Direction
import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.tags.TagKey
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.blockpredicates.BlockPredicate
import net.minecraft.world.level.levelgen.blockpredicates.WouldSurvivePredicate
import net.minecraft.world.level.levelgen.feature.TreeFeature
import net.minecraft.world.level.levelgen.placement.BiomeFilter
import net.minecraft.world.level.levelgen.placement.BlockPredicateFilter
import net.minecraft.world.level.levelgen.placement.HeightmapPlacement
import net.minecraft.world.level.levelgen.placement.InSquarePlacement
import net.minecraft.world.level.levelgen.placement.PlacedFeature
import net.minecraft.world.level.levelgen.placement.PlacementModifier
import net.minecraft.world.level.levelgen.placement.SurfaceWaterDepthFilter

/**
 * Trees a book put where vanilla grows none: `acacia in desert`, `trees everywhere`.
 *
 * **Vanilla's own kinds of tree say nothing of where they stand.** `minecraft:acacia` is what a forest chooses among,
 * and only the forest scatters it; asked for alone it is tried once, at the corner of the chunk under the bedrock. So
 * one said alone is scattered over the ground here as vanilla's forests are. And each asks whether its sapling would
 * live where it stands, which refuses every tree in sand, so one a book put somewhere takes root in bare ground too.
 */
object PutTrees {

    private val ROOTS_IN: TagKey<Block> = TagKey.create(Registries.BLOCK, "put_trees_root_in".location())

    /** Whether [feature] is a kind of tree with nothing of its own to say where in a chunk it stands. */
    fun isLone(feature: Holder<PlacedFeature>): Boolean =
        FeatureShape.growsTrees(feature) && feature.value().placement().all { it is BlockPredicateFilter }

    /** [feature] scattered over the ground as a forest's trees are, once a chunk, or itself where it is not [isLone]. */
    fun scattered(feature: Holder<PlacedFeature>): Holder<PlacedFeature> {
        if (!isLone(feature)) return feature
        val placed = feature.value()
        val overTheGround = listOf<PlacementModifier>(
            InSquarePlacement.spread(),
            SurfaceWaterDepthFilter.forMaxDepth(0),
            HeightmapPlacement.onHeightmap(Heightmap.Types.OCEAN_FLOOR),
            BiomeFilter.biome(),
        )
        return Holder.direct(PlacedFeature(placed.feature(), overTheGround + placed.placement()))
    }

    /** [feature] with every tree it grows rooting in bare ground as well as where its sapling would. */
    fun rooted(feature: Holder<PlacedFeature>): Holder<PlacedFeature> {
        if (!FeatureShape.growsTrees(feature)) return feature
        val placed = feature.value()
        val held = placed.feature().value()
        val chosen = if (held is TreeFeature) placed.feature() else FallenTrees.chooserOf(held, ::rooted)?.let { Holder.direct(it) } ?: placed.feature()
        return Holder.direct(PlacedFeature(chosen, placed.placement().map(::rootingAnywhere)))
    }

    private fun rootingAnywhere(modifier: PlacementModifier): PlacementModifier {
        val asked = (modifier as? BlockPredicateFilter)?.predicate as? WouldSurvivePredicate ?: return modifier
        val inBareGround = BlockPredicate.allOf(BlockPredicate.replaceable(), BlockPredicate.noFluid(), BlockPredicate.matchesTag(Direction.DOWN, ROOTS_IN))
        return BlockPredicateFilter.forPredicate(BlockPredicate.anyOf(asked, inBareGround))
    }
}
