package co.voik.agesandtheart.age.richness

import co.voik.agesandtheart.AgeConfig
import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.AgeTemplate
import co.voik.agesandtheart.age.SpendingSetting
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Claim
import co.voik.agesandtheart.age.aspect.Features
import co.voik.agesandtheart.age.aspect.Options
import co.voik.agesandtheart.age.aspect.Parameter
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.aspect.Rung
import co.voik.agesandtheart.age.aspect.Structures
import co.voik.agesandtheart.age.aspect.Surface
import co.voik.agesandtheart.age.aspect.Terrain
import co.voik.agesandtheart.age.aspect.Underground
import co.voik.agesandtheart.age.word.DerivedTags
import co.voik.agesandtheart.datapack.PerReload
import co.voik.agesandtheart.worldgen.feature.FeatureShape
import net.minecraft.core.Holder
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.tags.TagKey
import net.minecraft.world.level.levelgen.placement.PlacedFeature
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * How much of what is meant to stay scarce a book writes into its Age, in points (design §2 "Extravagance").
 *
 * **Read off the composition and never the world**, since a desk answers for a book before its Age exists. Only what
 * the book adds counts: an Age that leaves the ground and its ores alone comes to nothing. One region of several counts
 * in full, being as good as endless to whoever finds it.
 */
object Richness {

    /** The points at which an Age collapses, whatever else is so. */
    const val COLLAPSES_AT = 1_000

    /** What features place, and which of them the Age grows without being asked — what a composition alone cannot say. */
    interface Placed {
        /** The blocks the placed feature called [feature] lays. */
        fun blocksOf(feature: String): Collection<Identifier>

        /** Every feature the Age's own biomes grow. */
        val grown: Collection<Grown>
    }

    /** A placed feature the Age grows without being asked, and what a book can do to it. */
    data class Grown(val feature: String, val isOre: Boolean, val takesSize: Boolean, val takesThickness: Boolean) {
        companion object {
            /** [feature] as a book can turn it, or null where it is nobody's to name. */
            fun of(feature: Holder<PlacedFeature>, registries: HolderLookup.Provider): Grown? {
                val named = feature.unwrapKey().orElse(null)?.identifier()?.toString() ?: return null
                return Grown(
                    named,
                    isOre = FeatureShape.laysOre(feature),
                    takesSize = FeatureShape.honoursSize(feature, registries),
                    takesThickness = FeatureShape.honoursThickness(feature),
                )
            }
        }
    }

    /** The points [composition] comes to at [seed] on this server, as it is configured now. */
    fun of(server: MinecraftServer, composition: AgeComposition, template: AgeTemplate, seed: Long): Int {
        val table = RichnessTable.of(server)
        val scored = BlockWorths.read(AgeConfig.richnessScores.get(), table)
        val placed = object : Placed {
            override fun blocksOf(feature: String) = blocksPlaced(server, feature)
            override val grown by lazy { grownIn(server, composition, template, seed) }
        }
        return pointsOf(composition, seed, table.uses, BlockWorths(table, scored, ::isTagged), placed)
    }

    /** The same, against the worths and features handed in — offline, and what the checks use. */
    fun pointsOf(composition: AgeComposition, seed: Long, uses: RichnessTable.Uses, worths: BlockWorths, placed: Placed): Int {
        val richest = mutableMapOf<String, Double>()
        for (use in usesIn(composition, seed, uses, placed)) {
            val worth = worths.of(use.block)
            if (worth.score <= NOTHING || use.times <= NOTHING) continue
            val points = worth.score * use.times.coerceAtLeast(uses.least)
            richest.merge(worth.counted, points, ::maxOf)
        }
        return richest.values.sum().coerceAtMost(MOST_POINTS).roundToInt()
    }

    /** One block the book uses, and what its score is multiplied by for how. */
    private data class Use(val block: Identifier, val times: Double)

    /**
     * Every block the book uses. An Age wholly of some block is that block's ground and buildings together, and holds
     * nothing else but what it spares.
     */
    private fun usesIn(composition: AgeComposition, seed: Long, uses: RichnessTable.Uses, placed: Placed): List<Use> {
        val written = usesWritten(composition, seed, uses, placed)
        val wholly = composition.wholly ?: return written
        val spared = blocksNamed(wholly.butFor.toList()).toSet()
        return blocksNamed(wholly.of.toList()).map { Use(it, uses.ground + uses.built) } + written.filter { it.block in spared }
    }

    private fun usesWritten(composition: AgeComposition, seed: Long, uses: RichnessTable.Uses, placed: Placed): List<Use> =
        groundOf(composition).map { Use(it, uses.ground) } +
            builtOf(composition).map { Use(it, uses.built) } +
            composition.optionsFor(Aspect.FEATURES, 0).let { features ->
                claimedIn(features, seed, uses, placed) + boostedIn(features, seed, uses, placed)
            } +
            veinsOf(composition, seed, uses)

    private fun groundOf(composition: AgeComposition): List<Identifier> {
        val rock = (0..<composition.membersIn(Aspect.TERRAIN)).flatMap { member ->
            composition.optionsFor(Aspect.TERRAIN, member).allOf(Terrain.STONE)
        }
        val surface = composition.optionsFor(Aspect.SURFACE, 0).allOf(Surface.MATERIAL)
        // A sea nobody wrote is the world's own.
        val seas = if (composition.seaNamed) composition.seas.map { it.id } else emptyList()
        return blocksNamed(rock + surface) + seas
    }

    private fun builtOf(composition: AgeComposition): List<Identifier> =
        blocksNamed(composition.optionsFor(Aspect.STRUCTURES, 0).allOf(Structures.MATERIAL)) +
            blocksNamed(composition.optionsFor(Aspect.FEATURES, 0).allOf(Features.FOLIAGE))

    private fun blocksNamed(named: List<String>): List<Identifier> =
        named.filter { it != Parameter.UNCHANGED }.mapNotNull(Identifier::tryParse)

    /** What the book had placed that was not there: things made of a block, and things that hold one. */
    private fun claimedIn(features: Options, seed: Long, uses: RichnessTable.Uses, placed: Placed): List<Use> =
        wantedOf(features).flatMap { claim ->
            val amount = claim.density * timesTheSize(claim.size ?: features.steer(Features.SIZE, seed, member = claim.value))
            val madeOf = blocksNamed(claim.substances)
            when {
                madeOf.isNotEmpty() -> madeOf.map { Use(it, uses.built * amount) }
                claim.onlyWhereItGrows && !isBroughtIn(claim, placed) -> emptyList()
                else -> placed.blocksOf(claim.value).map { Use(it, uses.named * amount) }
            }
        }

    private fun wantedOf(features: Options): List<Claim> {
        val claims = features.claimsOn(Features.PLACES)
        val struck = claims.filter { it.polarity == Polarity.EXCEPT }.map { it.value }.toSet()
        return claims.filter { it.polarity != Polarity.EXCEPT && it.value !in struck }
    }

    /** Whether the book named the thing outright and the Age would not have grown it. */
    private fun isBroughtIn(claim: Claim, placed: Placed): Boolean =
        claim.introducedIfAbsent && placed.grown.none { it.feature == claim.value }

    /**
     * What the Age grows anyway, as far as the book made each commoner or bigger, whether it was said of the thing, of
     * every ore or of the whole Age. What was named outright counts as named.
     */
    private fun boostedIn(features: Options, seed: Long, uses: RichnessTable.Uses, placed: Placed): List<Use> {
        val claims = wantedOf(features).filter { it.onlyWhereItGrows && it.substances.isEmpty() }.associateBy { it.value }
        val nothingWasTurned = listOf(Features.SIZE, Features.ORE_SIZE, Features.THICKNESS).none { it.name in features.chosen }
        if (claims.isEmpty() && nothingWasTurned) return emptyList()
        return placed.grown.flatMap { grown ->
            val claim = claims[grown.feature]
            val sizes = listOfNotNull(
                (claim?.size ?: features.steer(Features.SIZE, seed, member = grown.feature)).takeIf { grown.takesSize },
                features.steer(Features.ORE_SIZE, seed, member = grown.feature).takeIf { grown.isOre },
                features.steer(Features.THICKNESS, seed, member = grown.feature).takeIf { grown.takesThickness },
            )
            val times = (claim?.density ?: Rung.ORDINARY) * timesTheSize(sizes.maxOrNull())
            val worth = if (claim?.introducedIfAbsent == true) uses.named else uses.boosted
            if (times > Rung.ORDINARY) placed.blocksOf(grown.feature).map { Use(it, worth * times) } else emptyList()
        }
    }

    /** How many times as much of a thing there is at [size] on the size axis: four at its biggest. */
    private fun timesTheSize(size: Double?): Double = AT_ITS_BIGGEST.pow(size ?: NOTHING)

    /** Vanilla's large veins, copper and iron, as far as the book asked for more of them. */
    private fun veinsOf(composition: AgeComposition, seed: Long, uses: RichnessTable.Uses): List<Use> {
        val asked = composition.optionsFor(Aspect.UNDERGROUND, 0).steer(Underground.VEINS, seed) ?: return emptyList()
        return VEIN_ORES.map { Use(it, uses.named * asked) }
    }

    private fun isTagged(block: Identifier, tag: Identifier): Boolean {
        val holder = BuiltInRegistries.BLOCK.get(block).orElse(null) ?: return false
        return holder.`is`(TagKey.create(Registries.BLOCK, tag))
    }

    /** Held per datapack load, since a feature is read by writing it out. */
    private val alreadyRead = PerReload { ConcurrentHashMap<String, List<Identifier>>() }

    private fun blocksPlaced(server: MinecraftServer, feature: String): List<Identifier> =
        alreadyRead.of(server).computeIfAbsent(feature) { named ->
            val id = Identifier.tryParse(named) ?: return@computeIfAbsent emptyList()
            val registries = server.registryAccess()
            registries.lookupOrThrow(Registries.PLACED_FEATURE).get(ResourceKey.create(Registries.PLACED_FEATURE, id))
                .map { DerivedTags.blocksPlacedBy(it.value(), registries) }
                .orElse(emptyList())
        }

    private data class Read(val composition: AgeComposition, val template: AgeTemplate, val seed: Long)

    /** Held per datapack load: an instrument at a desk asks several times a second. */
    private val grownAlready = PerReload { ConcurrentHashMap<Read, List<Grown>>() }

    private fun grownIn(server: MinecraftServer, composition: AgeComposition, template: AgeTemplate, seed: Long): List<Grown> =
        grownAlready.of(server).computeIfAbsent(Read(composition, template, seed)) {
            SpendingSetting.biomesOf(server, composition, template, seed)
                .flatMap { biome -> biome.value().generationSettings.features().flatMap { it.toList() } }
                .distinct()
                .mapNotNull { Grown.of(it, server.registryAccess()) }
        }

    private val VEIN_ORES = listOf("iron_ore", "copper_ore").map(Identifier::withDefaultNamespace)

    private const val AT_ITS_BIGGEST = 4.0
    private const val NOTHING = 0.0

    /** Far past anything a score is compared with, so that no configuration overflows one. */
    private const val MOST_POINTS = 1_000_000_000.0
}
