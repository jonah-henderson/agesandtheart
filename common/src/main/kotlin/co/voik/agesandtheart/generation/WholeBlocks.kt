package co.voik.agesandtheart.generation

import co.voik.agesandtheart.age.MadeWholly
import co.voik.agesandtheart.age.aspect.Materials
import co.voik.agesandtheart.location
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.data.BlockFamilies
import net.minecraft.data.BlockFamily
import net.minecraft.resources.Identifier
import net.minecraft.tags.BlockTags
import net.minecraft.tags.TagKey
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.FallingBlock
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.ChunkAccess
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import net.minecraft.world.level.levelgen.synth.SimplexNoise
import net.minecraft.world.level.lighting.LightEngine
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * Making a thing of one block throughout: a whole Age, `all stone age`, or what is built or grown in one, `all stone
 * villages`. Every solid cube becomes the block, and every stair, slab or other shape the block has one of becomes that
 * one. What it has no shape for stays as it is, a door or a torch, and so does whatever holds something, flows, cannot
 * be broken or is tagged [STAYS_ITSELF]. Only generation is held to it, as to a ban ([BannedBlocks]).
 */
object WholeBlocks {

    /** Blocks that are something happening to an Age rather than what it is made of: a wound, a fissure. */
    val STAYS_ITSELF: TagKey<Block> = TagKey.create(Registries.BLOCK, "stays_itself".location())

    /** The shapes each block comes in, by the block. */
    val FAMILIES: Map<Block, BlockFamily> by lazy {
        BlockFamilies.getAllFamilies().toList().associateBy(BlockFamily::getBaseBlock)
    }

    private val SHAPES: Map<Block, BlockFamily.Variant> by lazy {
        FAMILIES.values.flatMap { family -> family.variants.map { (shape, block) -> block to shape } }.toMap()
    }

    /** What [state] is laid as in a thing made of [material] throughout, or null where it stays as it is. */
    fun laidAs(state: BlockState, material: Block): BlockState? {
        if (state.`is`(material) || state.isAir || state.block is LiquidBlock) return null
        if (state.hasBlockEntity() || state.`is`(STAYS_ITSELF)) return null
        if (state.getDestroySpeed(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) < 0.0f) return null
        if (isACube(state)) return material.withPropertiesOf(state)
        val shape = SHAPES[state.block] ?: return null
        return FAMILIES[material]?.variants?.get(shape)?.takeUnless(state::`is`)?.withPropertiesOf(state)
    }

    /** Whether [state] fills its place, or falls short of it only as a path, farmland or mud does. */
    private fun isACube(state: BlockState): Boolean {
        val boxes = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs()
        val box = boxes.singleOrNull() ?: return false
        val coversTheGround = box.minX <= 0.0 && box.minZ <= 0.0 && box.maxX >= 1.0 && box.maxZ >= 1.0
        return coversTheGround && box.minY <= 0.0 && box.maxY >= NEARLY_FULL
    }

    /** How low a sunken cube's top may be: mud and soul sand, two sixteenths down. */
    private const val NEARLY_FULL = 14.0 / 16.0

    /** An Age made wholly of [materials], those said together lying in patches, but for the blocks in [spared]. */
    class Age(private val materials: List<Block>, private val spared: Set<Block>, seed: Long) {

        private val patches = materials.indices.map { SimplexNoise(XoroshiroRandomSource(seed xor (it + 1) * PATCH_SALT)) }

        /** What each block is laid as in each material, found once: empty where it stays. */
        private val laid = materials.map { ConcurrentHashMap<BlockState, Optional<BlockState>>() }

        private fun laidAs(state: BlockState, material: Int): BlockState? = laid[material].getOrPut(state) {
            val isKept = state.block in spared || state.block in materials
            Optional.ofNullable(if (isKept) null else laidAs(state, materials[material]))
        }.orElse(null)

        private fun isChanged(state: BlockState): Boolean = materials.indices.any { laidAs(state, it) != null }

        /**
         * Lays all of [chunk] in the Age's own blocks. Asked once everything round it has been decorated, since a tree
         * reaching in from the next chunk looks for the soil this takes away.
         */
        fun lay(chunk: ChunkAccess) {
            val position = BlockPos.MutableBlockPos()
            for ((index, section) in chunk.sections.withIndex()) {
                if (section.hasOnlyAir() || !section.maybeHas(::isChanged)) continue
                val bottomY = SectionPos.sectionToBlockCoord(chunk.minSectionY + index)
                for (y in 0..<SECTION) for (z in 0..<SECTION) for (x in 0..<SECTION) {
                    val state = section.getBlockState(x, y, z)
                    if (state.isAir) continue
                    position.set(chunk.pos.minBlockX + x, bottomY + y, chunk.pos.minBlockZ + z)
                    val becomes = laidAs(state, materialAt(position)) ?: continue
                    if (becomes.block is FallingBlock && !isHeldUp(chunk, position)) continue
                    // Most of an Age is rock turned to rock, which neither the light nor the heights can tell apart.
                    val looksTheSame = !LightEngine.hasDifferentLightProperties(state, becomes) &&
                        HEIGHTS_READ.all { state.`is`(it) == becomes.`is`(it) }
                    if (looksTheSame) section.setBlockState(x, y, z, becomes) else chunk.setBlockState(position, becomes)
                }
            }
        }

        /** Whether what falls would lie still at [at]: the rock over a cave is left to hold up all that lies on it. */
        private fun isHeldUp(chunk: ChunkAccess, at: BlockPos): Boolean =
            at.y > chunk.minY && !FallingBlock.isFree(chunk.getBlockState(at.below()))

        private fun materialAt(at: BlockPos): Int {
            if (materials.size == 1) return 0
            fun strengthOf(material: Int) = patches[material].get(at.x / PATCH, at.y / PATCH, at.z / PATCH)
            return materials.indices.maxBy(::strengthOf)
        }

        companion object {
            /** The Age [made] describes, or null where it is made wholly of nothing the game has. */
            fun of(made: MadeWholly?, seed: Long): Age? {
                val materials = made?.of?.sorted()?.mapNotNull(::blockNamed).orEmpty()
                if (made == null || materials.isEmpty()) return null
                return Age(materials, made.butFor.mapNotNull(::blockNamed).toSet(), seed)
            }

            private fun blockNamed(spelled: String): Block? = Identifier.tryParse(spelled)?.let(Materials::laidAs)
                ?.let { BuiltInRegistries.BLOCK.getOptional(it).orElse(null) }

            /** What a chunk's heightmaps read of a block. */
            private val HEIGHTS_READ = listOf(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP, BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP_NO_LEAVES)

            private const val SECTION = 16

            /** How broad a patch of one material is, in blocks. */
            private const val PATCH = 24.0
            private const val PATCH_SALT = 0x41C6_4E6DL
        }
    }
}
