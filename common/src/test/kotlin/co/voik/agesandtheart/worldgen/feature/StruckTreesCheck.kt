package co.voik.agesandtheart.worldgen.feature

import co.voik.agesandtheart.MinecraftRegistries
import co.voik.agesandtheart.NEEDS_REGISTRIES
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.Holder
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.levelgen.feature.FallenTreeFeature
import net.minecraft.world.level.levelgen.feature.TreeFeature
import net.minecraft.world.level.levelgen.feature.WeightedRandomSelectorFeature
import net.minecraft.world.level.levelgen.placement.PlacedFeature

/** `no oak trees`: a struck kind of tree taken out of every forest that chooses among it. */
@Tags(NEEDS_REGISTRIES)
class StruckTreesCheck : FunSpec({

    fun placed(id: String): Holder<PlacedFeature> = MinecraftRegistries.worldgen.lookupOrThrow(Registries.PLACED_FEATURE)
        .getOrThrow(ResourceKey.create(Registries.PLACED_FEATURE, Identifier.withDefaultNamespace(id)))

    fun striking(vararg ids: String) = StruckTrees(ids.map(Identifier::withDefaultNamespace).toSet(), MinecraftRegistries.worldgen)

    fun grownBy(feature: Holder<PlacedFeature>) = feature.value().getFeatures().map { it.value() }.toList()
    fun kindsIn(feature: Holder<PlacedFeature>): Set<TreeKind> =
        grownBy(feature).filterIsInstance<TreeFeature>().mapNotNull(TreeKind::of).toSet()

    fun logsFallenIn(feature: Holder<PlacedFeature>): Set<Block> =
        grownBy(feature).filterIsInstance<FallenTreeFeature>().mapNotNull { TreeKinds.blockOf(it.trunkProvider()) }.toSet()

    test("no oak trees: a mixed forest keeps its birches, which fill it, and loses its fallen oaks; plains are left with nothing") {
        val noOaks = striking("oak")
        val forest = checkNotNull(noOaks.leftOf(placed("trees_birch_and_oak_leaf_litter"))) { "the birches went with the oaks" }
        check(kindsIn(forest).map { it.log } == listOf(Blocks.BIRCH_LOG)) { "the forest grows ${kindsIn(forest)}" }
        check(logsFallenIn(forest) == setOf(Blocks.BIRCH_LOG)) { "fallen in it: ${logsFallenIn(forest)}" }
        check(forest.value().feature().value() is WeightedRandomSelectorFeature) { "the birches come no oftener for the oaks gone" }
        check(forest.value().placement() == placed("trees_birch_and_oak_leaf_litter").value().placement()) { "the forest moved" }
        check(noOaks.leftOf(placed("trees_plains")) == null) { "the plains still grow something" }
        check(noOaks.leftOf(placed("rooted_azalea_tree")) === placed("rooted_azalea_tree")) { "an azalea went with the oaks" }
    }

    test("what grows none of the struck trees is itself, and a forest made over is made over once") {
        val noOaks = striking("oak")
        check(noOaks.leftOf(placed("trees_birch")) === placed("trees_birch")) { "a birch forest was made over" }
        check(noOaks.leftOf(placed("trees_jungle")) === noOaks.leftOf(placed("trees_jungle"))) { "one forest was made over twice" }
    }

    test("a kind goes by its log and its leaves: jungle bushes with the jungle trees, red poplars without the orange") {
        val jungle = checkNotNull(striking("jungle_tree").leftOf(placed("trees_jungle")))
        check(kindsIn(jungle).map { it.log } == listOf(Blocks.OAK_LOG)) { "the jungle grows ${kindsIn(jungle)}" }
        val poplars = checkNotNull(striking("red_poplar").leftOf(placed("trees_dappled_forest")))
        val leaves = kindsIn(poplars).map { it.leaves }.toSet()
        check(leaves == setOf(Blocks.ORANGE_POPLAR_LEAVES, Blocks.YELLOW_POPLAR_LEAVES, Blocks.SPRUCE_LEAVES)) { "the forest wears $leaves" }
        check(Blocks.POPLAR_LOG in logsFallenIn(poplars)) { "every fallen poplar went with the red ones" }
    }

    test("giants go without the small trees of their log, and with them") {
        val taiga = placed("trees_old_growth_spruce_taiga")
        val noGiants = checkNotNull(striking("mega_spruce_checked").leftOf(taiga))
        check(kindsIn(noGiants).isNotEmpty() && kindsIn(noGiants).none(TreeKind::isGiant)) { "the taiga grows ${kindsIn(noGiants)}" }
        check(striking("spruce").leftOf(taiga) == null) { "a giant spruce outlived the spruces" }
    }

    test("a dark forest without a tree left keeps its huge mushrooms, no thicker than they were") {
        val bare = checkNotNull(striking("oak", "birch_checked", "dark_oak_checked").leftOf(placed("dark_forest_vegetation")))
        check(kindsIn(bare).isEmpty() && logsFallenIn(bare).isEmpty()) { "the dark forest grows ${kindsIn(bare)}, fallen ${logsFallenIn(bare)}" }
        check(bare.value().feature().value() !is WeightedRandomSelectorFeature) { "the mushrooms fill the forest" }
    }
})
