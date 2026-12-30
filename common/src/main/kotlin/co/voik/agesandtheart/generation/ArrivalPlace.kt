package co.voik.agesandtheart.generation

import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.LinkAnchor
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.strikes
import co.voik.agesandtheart.location
import co.voik.agesandtheart.worldgen.biome.AgeBiomeSource
import co.voik.agesandtheart.worldgen.biome.BiomeVolume
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Holder
import net.minecraft.core.QuartPos
import net.minecraft.core.SectionPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.tags.BiomeTags
import net.minecraft.tags.TagKey
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext
import net.minecraft.world.level.levelgen.structure.Structure
import net.minecraft.world.level.levelgen.structure.StructureSet
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

/**
 * What a book's `arrival` promises: that there is one of the place it names, whatever else the Age holds, so `flat
 * landmass only meadow biomes arrival in woodland_mansions` is one mansion in the meadows.
 *
 * A structure is stood once, in the nearest of its own biomes within [LinkingIn.REACH] of the origin that takes it, else
 * on the nearest land to the origin that does. A biome, or one where a creature or feature named belongs, is laid as a
 * patch round the origin where none grows within that reach. Where either goes is worked out the first time anything
 * asks, off the seed alone, so it is the same on every open and an Age reopened with a server costs nothing for it.
 */
class ArrivalPlace private constructor(
    private val server: MinecraftServer,
    private val anchor: LinkAnchor,
    /** The set the structure promised is of, or null where a biome is. */
    val structures: Holder<StructureSet>?,
    /** The biome laid where none is near, or null where a structure is promised. */
    val patch: Patch?,
) {
    /** The structure's one chunk, once settled. */
    val placement = OnePlace()

    /** Hands over the Age's own ground, for the place to be worked out on. Told by the generator as its level opens. */
    fun standsIn(generator: AgeChunkGenerator, randomState: RandomState, seed: Long, height: LevelHeightAccessor) {
        if (structures != null) placement.workedOut = lazy { Ground(generator, randomState, height).placeFor(structures.value(), seed) }
        patch?.middle = lazy { middleOf(patch, Ground(generator, randomState, height), generator) }
    }

    /** Where [patch] is laid, on the surface, or null where what it stands for grows near of itself. */
    private fun middleOf(patch: Patch, ground: Ground, generator: AgeChunkGenerator): BlockPos? {
        val growsNear = ground.nearest(LinkingIn.biomeWanted(generator, anchor)).any()
        if (growsNear) return null
        val at = ground.nearestLand(patch.isOfTheSea).firstOrNull() ?: BlockPos.ZERO
        return at.atY(ground.surfaceAt(at.x, at.z))
    }

    /** The Age's ground and biomes as its generator has them, before any of it is a chunk. */
    private inner class Ground(
        private val generator: AgeChunkGenerator,
        private val randomState: RandomState,
        private val height: LevelHeightAccessor,
    ) {
        private val biomes = generator.biomeSource.createCachingResolver(randomState)

        fun surfaceAt(x: Int, z: Int): Int = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, height, randomState)

        private fun isLand(x: Int, z: Int): Boolean =
            generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, height, randomState) >= surfaceAt(x, z) &&
                surfaceAt(x, z) > height.minY

        /** The columns within reach holding a biome [wanted] at any height, nearest first. */
        fun nearest(wanted: (Holder<Biome>) -> Boolean): Sequence<BlockPos> {
            val source = generator.biomeSource
            val possible = source.possibleBiomes().filter { wanted(it) && (source as? AgeBiomeSource)?.growsOfItself(it) != false }.toSet()
            if (possible.isEmpty()) return emptySequence()
            // Only a biome under the ground is anywhere but at the surface, so any other is looked for at one height.
            val isUnderground = possible.any { it.`is`(UNDER_THE_GROUND) }
            val heights = if (isUnderground) height.minY + 1..height.maxY step BIOME_STEP_UP else generator.seaLevel..generator.seaLevel
            return outward(LinkingIn.REACH, BIOME_STEP).filter { at ->
                heights.any { y -> biomes.getNoiseBiome(QuartPos.fromBlock(at.x), QuartPos.fromBlock(y), QuartPos.fromBlock(at.z)) in possible }
            }
        }

        /** The columns near the origin that are land, or that are sea where [isSea], nearest first. */
        fun nearestLand(isSea: Boolean = false): Sequence<BlockPos> = outward(LAND_REACH, LAND_STEP).filter { isLand(it.x, it.z) != isSea }

        /** The chunk one of [set] is stood in: at home, else on land, else wherever it can be built. */
        fun placeFor(set: StructureSet, seed: Long): ChunkPos {
            val kinds = set.structures().map { it.structure().value() }
            val atHome = nearest { biome -> kinds.any { it.biomes().contains(biome) } }.take(HOMES_TRIED)
            val candidates = atHome + nearestLand().take(LAND_TRIED) + outward(LAND_REACH, LAND_STEP).take(LAND_TRIED)
            return candidates.map(ChunkPos::containing).distinct().firstOrNull { chunk -> kinds.any { canStand(it, chunk, seed) } }
                ?: ChunkPos.containing(BlockPos.ZERO)
        }

        private fun canStand(structure: Structure, chunk: ChunkPos, seed: Long): Boolean {
            val sampler = randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED)
            val context = Structure.GenerationContext(
                server.registryAccess(), generator, generator.biomeSource, sampler, randomState, server.structureTemplateManager, seed, chunk, height,
            ) { true }
            return StructurePlaces.looking(generator, structure) { structure.findValidGenerationPoint(context) }.isPresent
        }

        private fun outward(reach: Int, step: Int): Sequence<BlockPos> =
            BlockPos.spiralAround(BlockPos.ZERO, reach / step, Direction.EAST, Direction.SOUTH).asSequence()
                .map { BlockPos(it.x * step, 0, it.z * step) }
    }

    /** A grid of one: whichever chunk is asked about, the structure is offered [at] alone. */
    class OnePlace : RandomSpreadStructurePlacement(1, 0, RandomSpreadType.LINEAR, PLACE_SALT) {
        @Volatile
        internal var workedOut: Lazy<ChunkPos> = lazyOf(ChunkPos.containing(BlockPos.ZERO))
        val at: ChunkPos get() = workedOut.value

        override fun getPotentialStructureChunk(seed: Long, sourceX: Int, sourceZ: Int): ChunkPos = at
    }

    /** A biome laid round its [middle], its edge uneven, or nowhere where that is null: down from the sky, or under the ground for a cave biome. */
    class Patch(override val biome: Holder<Biome>, seed: Long) : BiomeVolume {
        @Volatile
        internal var middle: Lazy<BlockPos?> = lazyOf(null)

        /** Whether this thread is working [middle] out, which looks through the Age's biomes as they are without it. */
        private val isBeingWorkedOut = ThreadLocal.withInitial { false }

        private fun middleOnceKnown(): BlockPos? {
            val known = middle
            if (known.isInitialized()) return known.value
            if (isBeingWorkedOut.get()) return null
            isBeingWorkedOut.set(true)
            try {
                return known.value
            } finally {
                isBeingWorkedOut.remove()
            }
        }

        val isOfTheSea: Boolean = biome.`is`(BiomeTags.IS_OCEAN)
        private val isUnderground = biome.`is`(UNDER_THE_GROUND)
        private val random = Random(seed)
        private val turns = List(LOBES.size) { random.nextDouble(2 * PI) }

        override fun biomeAt(blockX: Int, blockY: Int, blockZ: Int): Holder<Biome>? {
            val middle = middleOnceKnown() ?: return null
            val isItsHeight = if (isUnderground) blockY < middle.y - CAVES_BELOW else blockY > middle.y - SURFACE_REACHES_DOWN
            if (!isItsHeight) return null
            val dx = (blockX - middle.x).toDouble()
            val dz = (blockZ - middle.z).toDouble()
            val around = atan2(dz, dx)
            val edge = PATCH_RADIUS * (1.0 + LOBES.indices.sumOf { UNEVENNESS * sin(LOBES[it] * around + turns[it]) })
            return biome.takeIf { hypot(dx, dz) < edge }
        }
    }

    companion object {
        /** Biomes laid under some other biome's ground: the lush caves, the deep dark. */
        private val UNDER_THE_GROUND: TagKey<Biome> = TagKey.create(Registries.BIOME, "under_the_ground".location())
        private val HAS_NO_WORD: TagKey<Biome> = TagKey.create(Registries.BIOME, "does_not_have_a_word".location())

        /** What [composition]'s arrival promises, or null where it names nothing that can be put there, or strikes what it names. */
        fun of(server: MinecraftServer, composition: AgeComposition, seed: Long): ArrivalPlace? {
            val anchor = composition.linkIn ?: return null
            if (anchor.members.isEmpty() || composition.strikes(anchor)) return null
            val random = Random(seed)
            if (anchor.aspect == Aspect.STRUCTURES) {
                val registered = server.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
                val set = anchor.members.sorted().mapNotNull(Identifier::tryParse)
                    .mapNotNull { registered.get(ResourceKey.create(Registries.STRUCTURE_SET, it)).orElse(null) }
                    .randomOrNull(random) ?: return null
                return ArrivalPlace(server, anchor, set, null)
            }
            val wanted = LinkingIn.biomeWantedOfItself(anchor) ?: return null
            val homes = server.registryAccess().lookupOrThrow(Registries.BIOME).listElements().toList()
                .filter { !it.`is`(HAS_NO_WORD) && wanted(it) }
            val ordinary = homes.filter { it.`is`(BiomeTags.IS_OVERWORLD) }.ifEmpty { homes }
            val biome = ordinary.randomOrNull(random) ?: return null
            return ArrivalPlace(server, anchor, null, Patch(biome, seed))
        }

        private const val PLACE_SALT = 0xA221

        /** Vanilla's own `/locate biome` steps. */
        private const val BIOME_STEP = 32
        private const val BIOME_STEP_UP = 64

        /** How far from the origin land is looked for, and how many places of each kind a structure is tried in. */
        private const val LAND_REACH = 1024
        private const val LAND_STEP = 32
        private const val HOMES_TRIED = 24
        private const val LAND_TRIED = 64

        private const val PATCH_RADIUS = 110.0
        private const val UNEVENNESS = 0.12
        private val LOBES = listOf(2.0, 3.0, 5.0)

        /** How far under the surface a patch's biome reaches, and how far under it a cave biome's begins. */
        private const val SURFACE_REACHES_DOWN = 40
        private const val CAVES_BELOW = 12
    }
}
