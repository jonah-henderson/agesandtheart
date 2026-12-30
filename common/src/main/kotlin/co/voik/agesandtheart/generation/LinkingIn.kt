package co.voik.agesandtheart.generation

import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.age.LinkAnchor
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.worldgen.AgeRock
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Holder
import net.minecraft.core.HolderSet
import net.minecraft.core.QuartPos
import net.minecraft.core.SectionPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.attribute.EnvironmentAttributes
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeGenerationSettings
import net.minecraft.world.level.biome.MobSpawnSettings
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.level.levelgen.structure.Structure
import net.minecraft.world.level.levelgen.structure.StructurePiece
import net.minecraft.world.level.levelgen.structure.StructureStart

/**
 * Where `arrival in <place>` arrives: the anchor nearest the origin within [REACH], found off the generator, never off
 * generated ground — a biome, a structure, the sea, or a biome where a feature or a creature can appear — and the
 * spot to stand there: on the surface, or in the open below it where what was named lies underground.
 */
object LinkingIn {

    /** Where a link arrives for [anchor], the block the visitor's feet are in, or null where none is within [REACH]. */
    fun arrivalAt(level: ServerLevel, recipe: AgeRecipe, anchor: LinkAnchor): BlockPos? {
        fun onTheSurface(found: BlockPos?) = found?.let { Ages.footingIn(level, it.x, it.z) }
        fun orBeside(found: BlockPos?, isPartOfIt: (Int, Int) -> Boolean): BlockPos? =
            if (found == null || !anchor.isNear) found else onTheSurface(besideFrom(found, isPartOfIt)) ?: found
        return when (anchor.aspect) {
            Aspect.TERRAIN -> onTheSurface(nearestTerritory(level, recipe, anchor.members))?.let { found ->
                orBeside(found) { x, z -> isTerritoryOf(level, recipe, anchor.members, x, z) }
            }
            Aspect.BIOMES, Aspect.FEATURES, Aspect.SPAWNS -> {
                val wanted = biomeWanted(level.chunkSource.generator, anchor)
                val biomes = level.chunkSource.generator.biomeSource.createCachingResolver(level.chunkSource.randomState())
                val found = inBiome(level, wanted = wanted)
                orBeside(found) { x, z ->
                    // No lower than where it was found, or the floor of a pit in the middle of it reads as outside it.
                    val surface = maxOf(Ages.footingIn(level, x, z).y, found?.y ?: level.seaLevel)
                    wanted(biomes.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(surface), QuartPos.fromBlock(z)))
                }
            }
            Aspect.STRUCTURES -> {
                val stood = stoodFor(level)
                when {
                    stood == null -> onTheSurface(nearestStructure(level, anchor.members))
                    anchor.isNear -> beside(level, stood.boundingBox)
                    else -> middleOf(level, stood)
                }
            }
            Aspect.SEA, Aspect.WATERS -> orBeside(onTheSurface(nearestSea(level))) { x, z -> isOpenSea(level, x, z) }
            else -> null
        }
    }

    /** The piece of the structure a link arrives inside at [at], or null where it arrives in the open. */
    fun insideAt(level: ServerLevel, anchor: LinkAnchor, at: BlockPos): BoundingBox? {
        if (anchor.aspect != Aspect.STRUCTURES || anchor.isNear) return null
        return stoodFor(level)?.pieces?.map(StructurePiece::getBoundingBox)?.firstOrNull { it.isInside(at) }
    }

    /** The structure the Age stood for its book's `arrival`, or null where it stood none. */
    private fun stoodFor(level: ServerLevel): StructureStart? {
        val place = (level.chunkSource.generator as? AgeChunkGenerator)?.arrivalPlace ?: return null
        val kinds = place.structures?.value()?.structures()?.map { it.structure().value() } ?: return null
        val at = place.placement.at
        val chunk = level.getChunk(at.x, at.z, ChunkStatus.STRUCTURE_STARTS, true) ?: return null
        return kinds.firstNotNullOfOrNull { kind -> chunk.getStartForStructure(kind)?.takeIf(StructureStart::isValid) }
    }

    /**
     * In the middle of [start]'s first piece: on its floor where it lies under the ground or was raised off it, and
     * otherwise level with the ground, since some pieces are given a height only as they are built.
     */
    private fun middleOf(level: ServerLevel, start: StructureStart): BlockPos {
        val piece = start.pieces.first().boundingBox
        val ground = Ages.footingIn(level, piece.center.x, piece.center.z)
        val isRaised = (level.chunkSource.generator as? AgeChunkGenerator)?.raisesOffTheGround(start.structure) == true
        val isUnderTheGround = piece.maxY() < ground.y
        return if (isUnderTheGround || isRaised) ground.atY(piece.minY() + 1) else ground
    }

    /** On land a short walk outside [box], on whichever side has some, looking level with its foot first. */
    private fun beside(level: ServerLevel, box: BoundingBox): BlockPos {
        val across = box.xSpan / 2 + A_SHORT_WALK
        val along = box.zSpan / 2 + A_SHORT_WALK
        val sides = listOf(0 to 1, 1 to 0, 0 to -1, -1 to 0, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
            .map { (dx, dz) -> (box.center.x + dx * across) to (box.center.z + dz * along) }
        val (x, z) = sides.firstOrNull { (x, z) -> !isSea(level, x, z) } ?: sides.first()
        return Ages.footingIn(level, x, z)
    }

    /** The nearest column to [from] that is no part of what is there, or null where all within [EDGE_REACH] is. */
    private fun besideFrom(from: BlockPos, isPartOfIt: (Int, Int) -> Boolean): BlockPos? =
        BlockPos.spiralAround(BlockPos.ZERO, EDGE_REACH / EDGE_STEP, Direction.EAST, Direction.SOUTH).asSequence()
            .map { BlockPos(from.x + it.x * EDGE_STEP, 0, from.z + it.z * EDGE_STEP) }
            .firstOrNull { !isPartOfIt(it.x, it.z) }

    /** Whether a biome is what [anchor] names, or holds the creature or feature it names as [generator]'s Age has them. */
    fun biomeWanted(generator: ChunkGenerator, anchor: LinkAnchor): (Holder<Biome>) -> Boolean = when (anchor.aspect) {
        Aspect.FEATURES -> { biome -> growsAnyOf(generator.generationSettingsGetter.apply(biome), anchor.members) }
        else -> biomeWantedOfItself(anchor) ?: { false }
    }

    /** The same of a biome as its pack wrote it, or null where [anchor] names nothing a biome holds. */
    fun biomeWantedOfItself(anchor: LinkAnchor): ((Holder<Biome>) -> Boolean)? = when (anchor.aspect) {
        Aspect.BIOMES -> { biome -> anchor.isAnyOf(biome) }
        Aspect.FEATURES -> { biome -> growsAnyOf(biome.value().generationSettings, anchor.members) }
        Aspect.SPAWNS -> { biome -> spawnsAnyOf(biome, anchor.members) }
        else -> null
    }

    /**
     * Into the nearest biome [wanted] holds to [from], within [reach]: on the surface where the surface is it, and
     * otherwise in the open below, near the height it was found at — a cave biome is under ground some other biome
     * covers.
     */
    internal fun inBiome(
        level: ServerLevel,
        from: BlockPos = BlockPos(0, level.seaLevel, 0),
        reach: Int = REACH,
        wanted: (Holder<Biome>) -> Boolean,
    ): BlockPos? {
        val found = nearestBiome(level, from, reach, wanted) ?: return null
        val surface = Ages.footingIn(level, found.x, found.z)
        val biomes = level.chunkSource.generator.biomeSource.createUncachedResolver(level.chunkSource.randomState())
        fun isWantedAt(x: Int, y: Int, z: Int) =
            wanted(biomes.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)))
        return if (isWantedAt(found.x, surface.y, found.z)) surface else openBelow(level, found, ::isWantedAt) ?: surface
    }

    /**
     * Standing room under ground near [found] in the biome wanted: air with headroom over something that holds a
     * visitor up, in the nearest ring of columns round it that has any, nearest the height it was found at first.
     * Null where the rock is solid round it.
     */
    private fun openBelow(level: ServerLevel, found: BlockPos, isWantedAt: (Int, Int, Int) -> Boolean): BlockPos? {
        val generator = level.chunkSource.generator
        val randomState = level.chunkSource.randomState()
        val heights = (0..CAVE_REACH).flatMap { away -> listOf(found.y - away, found.y + away) }.distinct()
            .filter { it > level.minY && it + 1 < level.maxY }
        fun standingIn(x: Int, z: Int): Int? {
            val column = generator.getBaseColumn(x, z, level, randomState)
            fun isOpen(y: Int) = column.getBlock(y).isAir
            @Suppress("DEPRECATION") // `isSolid` is what a mob stands on, and is the reading `ScarabColony` makes too.
            fun holdsYouUp(y: Int) = column.getBlock(y).isSolid
            return heights.firstOrNull { y -> isOpen(y) && isOpen(y + 1) && holdsYouUp(y - 1) && isWantedAt(x, y, z) }
        }
        for (ring in 0..BESIDE / BESIDE_STEP) {
            val away = ring * BESIDE_STEP
            for (along in -away..away step BESIDE_STEP) {
                val onTheRing = if (away == 0) {
                    listOf(0 to 0)
                } else {
                    listOf(along to -away, along to away, -away to along, away to along).distinct()
                }
                for ((dx, dz) in onTheRing) {
                    val standing = standingIn(found.x + dx, found.z + dz) ?: continue
                    return BlockPos(found.x + dx, standing, found.z + dz)
                }
            }
        }
        return null
    }

    private fun LinkAnchor.isAnyOf(biome: Holder<Biome>): Boolean =
        members.isEmpty() || biome.unwrapKey().map { it.identifier().toString() in members }.orElse(false)

    private fun nearestBiome(level: ServerLevel, from: BlockPos, reach: Int, wanted: (Holder<Biome>) -> Boolean): BlockPos? =
        level.chunkSource.generator.biomeSource.findClosestBiome3d(
            from, reach, BIOME_STEP, BIOME_STEP_UP, wanted, level.chunkSource.randomState(), level,
        )?.first

    /** Whether any of [features] is among what a biome [grows]. */
    private fun growsAnyOf(grows: BiomeGenerationSettings, features: Set<String>): Boolean =
        grows.features().any { step ->
            step.any { placed -> placed.unwrapKey().map { it.identifier().toString() in features }.orElse(false) }
        }

    /** Whether [biome] offers any of [creatures] in any spawn pass. */
    private fun spawnsAnyOf(biome: Holder<Biome>, creatures: Set<String>): Boolean {
        val spawns = biome.value().attributes.applyModifier(EnvironmentAttributes.NATURAL_MOB_SPAWNS, MobSpawnSettings.EMPTY)
        return MobCategory.entries.any { category ->
            spawns.getMobsToSpawn(category).unwrap().any { BuiltInRegistries.ENTITY_TYPE.getKey(it.value().type()).toString() in creatures }
        }
    }

    private fun nearestStructure(level: ServerLevel, sets: Set<String>): BlockPos? {
        val lookup = level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
        val structures: List<Holder<Structure>> = sets.mapNotNull(Identifier::tryParse)
            .mapNotNull { lookup.get(net.minecraft.resources.ResourceKey.create(Registries.STRUCTURE_SET, it)).orElse(null) }
            .flatMap { set -> set.value().structures().map { it.structure() } }
        if (structures.isEmpty()) return null
        return level.chunkSource.generator.findNearestMapStructure(
            level, HolderSet.direct(structures), BlockPos.ZERO, SectionPos.blockToSectionCoord(REACH), false,
        )?.first
    }

    /**
     * The nearest column of a territory whose landform is one of [landforms], read off the region map alone — a
     * landform that takes the whole Age is everywhere, so the origin's own column.
     */
    private fun nearestTerritory(level: ServerLevel, recipe: AgeRecipe, landforms: Set<String>): BlockPos? =
        outward(TERRITORY_STEP) { x, z -> isTerritoryOf(level, recipe, landforms, x, z) }

    private fun isTerritoryOf(level: ServerLevel, recipe: AgeRecipe, landforms: Set<String>, x: Int, z: Int): Boolean =
        Ages.landformAt(level, recipe, x, z)?.key in landforms

    /** The first column [holds] that a walk outward from the origin a ring of [step] at a time reaches, within [REACH]. */
    private fun outward(step: Int, holds: (Int, Int) -> Boolean): BlockPos? {
        for (ring in 0..REACH / step) {
            val reach = ring * step
            for (along in -reach..reach step step.coerceAtLeast(1)) {
                val onTheRing = listOf(along to -reach, along to reach, -reach to along, reach to along)
                onTheRing.firstOrNull { (x, z) -> holds(x, z) }?.let { (x, z) -> return BlockPos(x, 0, z) }
            }
        }
        return null
    }

    /** The nearest column whose surface is the sea, walked outward a ring at a time. */
    private fun nearestSea(level: ServerLevel): BlockPos? = outward(SEA_STEP) { x, z -> isOpenSea(level, x, z) }

    /** Whether the sea stands at a column, or one laid for the arrival, and not a river or a lake the land carries. */
    private fun isOpenSea(level: ServerLevel, x: Int, z: Int): Boolean {
        val generator = level.chunkSource.generator as? AgeChunkGenerator ?: return isSea(level, x, z)
        if (generator.rock !is AgeRock.Ours) return isSea(level, x, z)
        if (generator.arrivalPlace?.ground?.holdsSeaAt(x, z) == true) return true
        val floor = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, level.chunkSource.randomState())
        return generator.seaFill.surfaceYAt(x, z)?.let { it >= floor } == true
    }

    private fun isSea(level: ServerLevel, x: Int, z: Int): Boolean {
        val generator = level.chunkSource.generator
        val randomState = level.chunkSource.randomState()
        val surface = generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, randomState)
        val floor = generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, randomState)
        return surface > floor
    }

    /** How far outside a structure a link near it arrives. */
    private const val A_SHORT_WALK = 32

    /** How far the edge of a biome, a landform or the sea is looked for, for a link near it. */
    private const val EDGE_REACH = 1024
    private const val EDGE_STEP = 16

    /** How far above and below the height a biome was found at its standing room is looked for. */
    private const val CAVE_REACH = 24

    /**
     * How far beside the found column, and in what steps, the columns looked through for room reach: the caves under
     * a landform of ours lie further apart than vanilla's.
     */
    private const val BESIDE = 64
    private const val BESIDE_STEP = 8

    /** How far from the origin a link-in looks (Jonah, 2026-10-21). */
    const val REACH = 2000

    /** Vanilla's own `/locate biome` steps. */
    private const val BIOME_STEP = 32
    private const val BIOME_STEP_UP = 64

    /** A sea is wide; a step finer than this costs columns of the generator and finds the same water. */
    private const val SEA_STEP = 32

    /** Far below the smallest territory a share produces, as `/age locate` steps. */
    private const val TERRITORY_STEP = 64
}
