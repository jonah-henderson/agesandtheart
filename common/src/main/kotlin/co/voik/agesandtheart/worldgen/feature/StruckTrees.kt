package co.voik.agesandtheart.worldgen.feature

import net.minecraft.core.Holder
import net.minecraft.core.HolderLookup
import net.minecraft.core.HolderSet
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.util.random.Weighted
import net.minecraft.util.random.WeightedList
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.levelgen.feature.FallenTreeFeature
import net.minecraft.world.level.levelgen.feature.Feature
import net.minecraft.world.level.levelgen.feature.RandomBooleanSelectorFeature
import net.minecraft.world.level.levelgen.feature.RandomSelectorFeature
import net.minecraft.world.level.levelgen.feature.SequenceFeature
import net.minecraft.world.level.levelgen.feature.SimpleRandomSelectorFeature
import net.minecraft.world.level.levelgen.feature.TreeFeature
import net.minecraft.world.level.levelgen.feature.WeightedPlacedFeature
import net.minecraft.world.level.levelgen.feature.WeightedRandomSelectorFeature
import net.minecraft.world.level.levelgen.placement.CountPlacement
import net.minecraft.world.level.levelgen.placement.PlacedFeature
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * The trees a book struck out — `no oak trees`, `no red trees` — taken out of every forest that chooses among them, since
 * a biome grows its trees inside a mixed choice and never as the lone feature a kind's word names. [struck] is every
 * placed feature the book struck; those that are one kind of tree each strike that kind ([takes]).
 *
 * **What is left fills the forest**: an oak and birch forest without its oaks is a birch forest as thick. Where no tree is
 * left, what stood among them, huge mushrooms or bamboo, comes only as often as it did.
 */
class StruckTrees(struck: Set<Identifier>, registries: HolderLookup.Provider) {

    private val features = registries.lookupOrThrow(Registries.PLACED_FEATURE)

    private val struckKinds: Set<TreeKind> = struck
        .mapNotNull { features.get(ResourceKey.create(Registries.PLACED_FEATURE, it)).orElse(null) }
        .mapNotNull(TreeKind::ofLone)
        .toSet()

    /** Every kind of tree some placed feature is alone. */
    private val everyKind: Set<TreeKind> by lazy { features.listElements().toList().mapNotNull(TreeKind::ofLone).toSet() }

    // Decoration finds a feature by identity, so each is made over once for every biome that lists it.
    private val leftOf = ConcurrentHashMap<Holder<PlacedFeature>, Optional<Holder<PlacedFeature>>>()

    /** [feature] without the struck trees: itself where it grew none, or null where nothing is left of it. */
    fun leftOf(feature: Holder<PlacedFeature>): Holder<PlacedFeature>? {
        if (struckKinds.isEmpty()) return feature
        return leftOf.computeIfAbsent(feature) { Optional.ofNullable(without(it)) }.orElse(null)
    }

    private fun isStruck(kind: TreeKind): Boolean = struckKinds.any { it.takes(kind) }

    /**
     * Whether striking this kind takes [other]: one of the same log and the same leaves, or in leaves borrowed from another
     * log's trees, as a jungle bush wears an oak's, where a red poplar leaves the orange ones standing. Striking a giant
     * leaves the small trees of its log, and striking those takes the giants too.
     */
    private fun TreeKind.takes(other: TreeKind): Boolean {
        val wearsItsOwnOrBorrowed = other.leaves == leaves || everyKind.any { it.leaves == other.leaves && it.log != other.log }
        return log == other.log && wearsItsOwnOrBorrowed && (other.isGiant || !isGiant)
    }

    private fun without(feature: Holder<PlacedFeature>): Holder<PlacedFeature>? {
        val placed = feature.value()
        val held = placed.feature().value()
        val left = when (held) {
            is TreeFeature -> held.takeUnless { TreeKind.of(it)?.let(::isStruck) == true }
            else -> chooserWithout(held)
        }
        return when {
            left == null -> null
            left === held -> feature
            else -> Holder.direct(PlacedFeature(Holder.direct(left), placed.placement()))
        }
    }

    /** [chooser] choosing among what is left, itself where all of it is, or null where nothing is. */
    // RandomSelectorFeature is deprecated and vanilla's own features are still built of it.
    @Suppress("DEPRECATION")
    private fun chooserWithout(chooser: Feature): Feature? {
        val chosen = FeatureShape.chosenBetween(chooser)
        val standingLeft = chosen.map(::without)
        // A fallen tree goes with the last standing tree of its log in the forest it lies in.
        val logsGone = chosen.flatMap(TreeKinds::logsOf).toSet() - standingLeft.filterNotNull().flatMap(TreeKinds::logsOf).toSet()
        val left = standingLeft.map { it?.takeUnless { feature -> fallenLogOf(feature) in logsGone } }
        if (left.indices.all { left[it] === chosen[it] }) return chooser
        if (left.all { it == null }) return null
        val aTreeIsLeft = left.filterNotNull().any(FeatureShape::growsTrees)
        // Nothing stands where a struck tree did, unless another tree is there to take its place.
        val standing = left.map { it ?: NOTHING.takeUnless { aTreeIsLeft } }
        return when (chooser) {
            is RandomSelectorFeature -> selectorOf(chooser, standing)
            is RandomBooleanSelectorFeature -> RandomBooleanSelectorFeature(standing.firstNotNullOf { it }, standing.reversed().firstNotNullOf { it })
            is SimpleRandomSelectorFeature -> SimpleRandomSelectorFeature(HolderSet.direct(standing.filterNotNull()))
            is WeightedRandomSelectorFeature -> weightedOf(standing, chooser.features().unwrap().map { it.weight() })
            is SequenceFeature -> SequenceFeature(HolderSet.direct(left.filterNotNull()))
            else -> chooser
        }
    }

    private fun fallenLogOf(feature: Holder<PlacedFeature>): Block? =
        (feature.value().feature().value() as? FallenTreeFeature)?.let { TreeKinds.blockOf(it.trunkProvider()) }

    /**
     * [chooser] of what is [standing], its entries in order and then its default. Each entry is tried in turn, so one gone
     * leaves its chance to those after it; the default gone, the rest come in the shares they had.
     */
    @Suppress("DEPRECATION")
    private fun selectorOf(chooser: RandomSelectorFeature, standing: List<Holder<PlacedFeature>?>): Feature {
        val entries = chooser.features()
        val default = standing.last()
        if (default != null) {
            val kept = entries.zip(standing).mapNotNull { (entry, feature) -> feature?.let { WeightedPlacedFeature(it, entry.chance()) } }
            return RandomSelectorFeature(kept, default)
        }
        var untaken = 1.0
        val shares = entries.map { entry -> (untaken * entry.chance()).also { untaken -= it } }
        return weightedOf(standing.dropLast(1), shares.map { (it * SHARES_IN_A_WHOLE).roundToInt().coerceAtLeast(1) })
    }

    private fun weightedOf(standing: List<Holder<PlacedFeature>?>, weights: List<Int>): Feature =
        WeightedRandomSelectorFeature(WeightedList.of(standing.zip(weights).mapNotNull { (feature, weight) -> feature?.let { Weighted(it, weight) } }))

    private companion object {
        /** How finely a chance is told as a weight: finer than the rarest of vanilla's, a fallen birch one time in 400. */
        const val SHARES_IN_A_WHOLE = 100_000

        /** A feature that never places anything, standing where a struck tree did. */
        val NOTHING: Holder<PlacedFeature> = Holder.direct(
            PlacedFeature(Holder.direct(SequenceFeature(HolderSet.empty())), listOf(CountPlacement.of(0))),
        )
    }
}
