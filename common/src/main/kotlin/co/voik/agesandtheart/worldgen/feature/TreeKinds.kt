package co.voik.agesandtheart.worldgen.feature

import net.minecraft.core.Holder
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.feature.TreeFeature
import net.minecraft.world.level.levelgen.feature.stateproviders.BlockStateProvider
import net.minecraft.world.level.levelgen.feature.stateproviders.SimpleStateProvider
import net.minecraft.world.level.levelgen.feature.trunkplacers.DarkOakTrunkPlacer
import net.minecraft.world.level.levelgen.feature.trunkplacers.GiantTrunkPlacer
import net.minecraft.world.level.levelgen.placement.PlacedFeature

/**
 * A kind of tree, told by its log: what a book says of one kind (`fallen oak`, `bare birch`) reaches every tree of that
 * log wherever it stands, since a biome grows its trees inside a forest's mixed choice rather than as the lone feature
 * the kind's word names.
 */
object TreeKinds {

    /** The log [tree] grows its trunk of, or null where its trunk is drawn from several. */
    fun logOf(tree: TreeFeature): Block? = blockOf(tree.trunkProvider())

    /** The logs of the trees [feature] grows, wherever they sit among what it chooses between. */
    fun logsOf(feature: Holder<PlacedFeature>): Set<Block> = feature.value().getFeatures()
        .map { it.value() }
        .toList()
        .filterIsInstance<TreeFeature>()
        .mapNotNull(::logOf)
        .toSet()

    /** The leaves of the trees [feature] grows, wherever they sit among what it chooses between. */
    fun leavesOf(feature: Holder<PlacedFeature>): Set<Block> = feature.value().getFeatures()
        .map { it.value() }
        .toList()
        .filterIsInstance<TreeFeature>()
        .mapNotNull { blockOf(it.foliageProvider()) }
        .toSet()

    /** The leaves vanilla draws with a tint, so a colour can reach them; the rest are coloured in their textures. */
    val TINTED_LEAVES: Set<Block> = setOf(
        Blocks.OAK_LEAVES, Blocks.JUNGLE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES, Blocks.MANGROVE_LEAVES,
        Blocks.SPRUCE_LEAVES, Blocks.BIRCH_LEAVES,
    )

    /** Whether [tree] stands on a trunk two blocks wide, as the giant spruce, pine and jungle trees and the dark and pale oaks do. */
    fun isGiant(tree: TreeFeature): Boolean = tree.trunkPlacer().let { it is GiantTrunkPlacer || it is DarkOakTrunkPlacer }

    fun blockOf(provider: Holder<BlockStateProvider>): Block? = (provider.value() as? SimpleStateProvider)?.state()?.block
}

/** What tells one kind of tree from another: its log, its leaves, null where they are of several blocks, and whether it is a giant. */
data class TreeKind(val log: Block, val leaves: Block?, val isGiant: Boolean) {
    companion object {
        /** The kind [tree] is, or null where its trunk is drawn from several logs. */
        fun of(tree: TreeFeature): TreeKind? =
            TreeKinds.logOf(tree)?.let { TreeKind(it, TreeKinds.blockOf(tree.foliageProvider()), TreeKinds.isGiant(tree)) }

        /** The kind [feature] is where it is a tree by itself, choosing among none. */
        fun ofLone(feature: Holder<PlacedFeature>): TreeKind? = (feature.value().feature().value() as? TreeFeature)?.let(::of)
    }
}
