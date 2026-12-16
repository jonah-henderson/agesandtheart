package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.content.RimeCrystalBlock
import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import it.unimi.dsi.fastutil.longs.LongSet
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.block.BeaconBeamBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.LevelChunk
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import java.util.Optional
import java.util.stream.LongStream

/** An optical block as it was when its chunk unloaded, with what its block entity knew that its state does not say. */
data class RememberedOptic(
    val state: BlockState,
    /** The crystal slotted in an emitter or a receiver. */
    val crystal: RimeColour? = null,
    /** A capacitor's share of its cluster's store. */
    val stored: Int = 0,
    /** Whether a redstone signal puts an emitter or a dispersion lens out. */
    val isPutOut: Boolean = false,
    /** Whether a collector has open sky and room to unfold, and whether rain falls where it stands when it rains. */
    val seesTheSky: Boolean = false,
    val isRainedOn: Boolean = false,
) {
    companion object {
        val CODEC: MapCodec<RememberedOptic> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                BlockState.CODEC.fieldOf("state").forGetter(RememberedOptic::state),
                CrystalHolder.COLOUR_CODEC.optionalFieldOf("crystal").forGetter { Optional.ofNullable(it.crystal) },
                Codec.INT.optionalFieldOf("stored", 0).forGetter(RememberedOptic::stored),
                Codec.BOOL.optionalFieldOf("put_out", false).forGetter(RememberedOptic::isPutOut),
                Codec.BOOL.optionalFieldOf("sees_the_sky", false).forGetter(RememberedOptic::seesTheSky),
                Codec.BOOL.optionalFieldOf("rained_on", false).forGetter(RememberedOptic::isRainedOn),
            ).apply(instance) { state, crystal, stored, isPutOut, seesTheSky, isRainedOn ->
                RememberedOptic(state, crystal.orElse(null), stored, isPutOut, seesTheSky, isRainedOn)
            }
        }
    }
}

/** A block entity that knows more than its state says, which light needs to be worked out without it. */
interface RemembersForLight {
    /**
     * [remembered] with what it knows. Asked as its chunk unloads, when asking about a block in another would load that
     * one again, so it answers from what it found out on its own ticks, and leaves what it has not found out as it was.
     */
    fun addTo(remembered: RememberedOptic): RememberedOptic
}

/**
 * A level's optics as they were wherever its chunks are unloaded, so light can be followed and worked out there without
 * loading anything (design §7.4): every optical block, and every block a beam from one could meet.
 *
 * A chunk is remembered as it unloads, after which nothing in it can change, and again each time the level saves, for a
 * server that stops without unloading. Where a chunk is loaded it is read instead of this ([OpticsView]), so a row here
 * is never more than what that chunk was last left as.
 *
 * A beam that is dark now is followed all the same, or a line last seen by night would be unknown by day. What nothing
 * has followed a beam into is unknown, and stops light.
 */
class OpticsMap private constructor(private val chunks: HashMap<Long, RememberedChunk>) : SavedData() {

    constructor() : this(HashMap())

    /**
     * One chunk's optics, and what a beam meets at each other block one could reach, as [whatABeamMeets] keeps it.
     */
    private data class RememberedChunk(val optics: Map<BlockPos, RememberedOptic>, val crossed: Map<BlockPos, BlockState>)

    /**
     * Every block the beam of each source that has ticked could meet, by the source's chunk. Kept because the chunks of a
     * line may unload in any order, the one its source stands in last. Never saved.
     */
    private val lines = HashMap<Long, HashMap<BlockPos, LongSet>>()

    val chunkCount: Int get() = chunks.size
    val opticCount: Int get() = chunks.values.sumOf { it.optics.size }
    val crossedCount: Int get() = chunks.values.sumOf { it.crossed.size }

    fun opticAt(pos: BlockPos): RememberedOptic? = chunks[ChunkPos.pack(pos)]?.optics?.get(pos)

    /** What stood at [pos] as a beam meets it, or null where it is not known. */
    fun stateAt(pos: BlockPos): BlockState? {
        val chunk = chunks[ChunkPos.pack(pos)] ?: return null
        return chunk.optics[pos]?.state ?: chunk.crossed[pos]
    }

    /** Told by each block that sends out a beam, every tick it stands at [source], lit or not. */
    fun sourceTicked(level: ServerLevel, source: BlockPos) {
        val fromItsChunk = lines.getOrPut(ChunkPos.pack(source)) { HashMap() }
        val isDue = source !in fromItsChunk || (level.gameTime + source.asLong()) % LINES_FOLLOWED_EVERY == 0L
        if (isDue) fromItsChunk[source.immutable()] = lineFrom(OpticsView(level, this), source)
    }

    /** Remembers [chunk] as it unloads. */
    fun chunkLeaving(level: ServerLevel, chunk: LevelChunk) = remember(chunk, Following(OpticsView(level, this, leaving = chunk)))

    /** Remembers every loaded chunk, as [level] saves. */
    fun levelSaving(level: ServerLevel) {
        val following = Following(OpticsView(level, this))
        level.chunkSource.chunkMap.forEachReadyToSendChunk { remember(it, following) }
    }

    private fun remember(chunk: LevelChunk, following: Following) {
        val key = chunk.pos.pack()
        val was = chunks[key]
        val optics = opticsIn(chunk, was)
        val crossed = HashMap<BlockPos, BlockState>()
        val cells = following.cellsNear(chunk.pos).iterator()
        while (cells.hasNext()) {
            val cell = cells.nextLong()
            if (ChunkPos.pack(BlockPos.getX(cell) shr CHUNK_BITS, BlockPos.getZ(cell) shr CHUNK_BITS) != key) continue
            val pos = BlockPos.of(cell)
            if (pos !in optics) crossed[pos] = whatABeamMeets(chunk, pos)
        }
        val isEmpty = optics.isEmpty() && crossed.isEmpty()
        val now = if (isEmpty) null else RememberedChunk(optics, crossed)
        if (now == was) return
        if (now == null) chunks.remove(key) else chunks[key] = now
        setDirty()
    }

    private fun opticsIn(chunk: LevelChunk, was: RememberedChunk?): Map<BlockPos, RememberedOptic> {
        val found = HashMap<BlockPos, RememberedOptic>()
        for ((index, section) in chunk.sections.withIndex()) {
            if (section.hasOnlyAir() || !section.maybeHas(::isRemembered)) continue
            val corner = BlockPos(chunk.pos.minBlockX, chunk.getSectionYFromSectionIndex(index) shl CHUNK_BITS, chunk.pos.minBlockZ)
            for (x in 0 until CHUNK_WIDTH) for (y in 0 until CHUNK_WIDTH) for (z in 0 until CHUNK_WIDTH) {
                val state = section.getBlockState(x, y, z)
                if (!isRemembered(state)) continue
                val pos = corner.offset(x, y, z)
                val before = was?.optics?.get(pos)?.takeIf { it.state.block == state.block }
                val remembered = before?.copy(state = state) ?: RememberedOptic(state)
                val knowsMore = chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) as? RemembersForLight
                found[pos] = knowsMore?.addTo(remembered) ?: remembered
            }
        }
        return found
    }

    /** Beams followed through one [view], each source's once however many chunks are remembered by it. */
    private inner class Following(private val view: OpticsView) {
        private val followed = HashMap<BlockPos, LongSet>()

        /** Every block a beam from any source near enough to [chunk] could meet. */
        fun cellsNear(chunk: ChunkPos): LongSet {
            val cells = LongOpenHashSet()
            for (x in chunk.x - CHUNKS_REACHED..chunk.x + CHUNKS_REACHED) for (z in chunk.z - CHUNKS_REACHED..chunk.z + CHUNKS_REACHED) {
                val key = ChunkPos.pack(x, z)
                val ticked = lines[key]
                ticked?.keys?.removeIf { view.isKnown(it) && sendsToward(view.getBlockState(it)) == null }
                ticked?.values?.forEach(cells::addAll)
                val remembered = chunks[key]?.optics?.filterValues { sendsToward(it.state) != null }?.keys.orEmpty()
                for (source in ticked?.keys.orEmpty() + remembered) cells.addAll(followed.getOrPut(source) { lineFrom(view, source) })
            }
            return cells
        }
    }

    companion object {
        private const val NAME = "agesandtheart_optics"

        /** How often a source's beam is followed whether or not it is lit, in ticks. */
        private const val LINES_FOLLOWED_EVERY = 20L

        private const val CHUNK_BITS = 4
        private const val CHUNK_WIDTH = 1 shl CHUNK_BITS

        /** How many chunks from its own a beam can reach: [Beam.LASER_RANGE] from the far edge of one. */
        private const val CHUNKS_REACHED = (Beam.LASER_RANGE + CHUNK_WIDTH - 1) / CHUNK_WIDTH

        /** Bright enough that no splitter shares it away to nothing. */
        private val FOLLOWED_AS = Light(Light.MOST, RimeColour.WHITE)

        /** Every block the beam of the source at [source] could meet, read through [view]; none where no source stands. */
        fun lineFrom(view: OpticsView, source: BlockPos): LongSet {
            val met = LongOpenHashSet()
            val noting = object : BeamGround by view {
                override fun isKnown(pos: BlockPos): Boolean = view.isKnown(pos).also { isKnown -> if (isKnown) met.add(pos.asLong()) }
            }
            follow(noting, source)
            return met
        }

        /** Every block the beam of the source at [source] ends against, were it lit, read through [view]. */
        fun endsOf(view: OpticsView, source: BlockPos): List<BlockPos> = follow(view, source).hits.map { it.pos }

        private fun follow(ground: BeamGround, source: BlockPos): BeamPath {
            val toward = if (ground.isKnown(source)) sendsToward(ground.blocks.getBlockState(source)) else null
            if (toward == null) return BeamPath.DARK
            return Beam.trace(ground, source, toward, FOLLOWED_AS, Beam.LASER_RANGE, diffuse = false)
        }

        /** The way what [state] is sends a beam out, or null where it sends none. */
        fun sendsToward(state: BlockState): Direction? = when (state.block) {
            is AstriteEmitterBlock -> state.getValue(AstriteEmitterBlock.FACING)
            is SunlightCollectorBlock -> state.getValue(SunlightCollectorBlock.FACING)
            is BeamMergerBlock -> state.getValue(HalfSilvered.FACES).first
            else -> null
        }

        /** Whether [state] is remembered wherever it stands, rather than only in a beam's way. */
        private fun isRemembered(state: BlockState): Boolean = when (state.block) {
            is AstriteEmitterBlock, is SunlightCollectorBlock, is BeamMergerBlock, is BeamReceiverBlock, is DispersionLensBlock,
            is OpticalConduitBlock, is CapacitorBlock,
            -> true
            else -> false
        }

        /**
         * What stands at [pos] as a beam meets it: what turns, divides or colours one as it is, and anything else as air
         * or stone, so that nothing but our own and vanilla's blocks is ever saved.
         */
        private fun whatABeamMeets(chunk: LevelChunk, pos: BlockPos): BlockState {
            val state = chunk.getBlockState(pos)
            val block = state.block
            return when {
                block is ReflectorBlock || block is BeamSplitterBlock || block is RimeCrystalBlock -> state
                !Beam.passes(state, chunk, pos) -> Blocks.STONE.defaultBlockState()
                block is BeaconBeamBlock -> stainedGlass(block)
                else -> Blocks.AIR.defaultBlockState()
            }
        }

        private fun stainedGlass(of: BeaconBeamBlock): BlockState {
            val id = Identifier.withDefaultNamespace("${of.color.serializedName}_stained_glass")
            return BuiltInRegistries.BLOCK.getValue(id).defaultBlockState()
        }

        /** Each thing once, with every position it is at: a chunk of conduits is mostly the same few states. */
        private fun <T : Any> byPosition(thing: MapCodec<T>): Codec<Map<BlockPos, T>> {
            val row: Codec<Pair<T, LongStream>> = RecordCodecBuilder.create { instance ->
                instance.group(
                    thing.forGetter { it.first },
                    Codec.LONG_STREAM.fieldOf("at").forGetter { it.second },
                ).apply(instance, ::Pair)
            }
            return row.listOf().xmap(
                { rows -> rows.flatMap { (what, at) -> at.toArray().map { BlockPos.of(it) to what } }.toMap() },
                { all ->
                    all.entries.groupBy({ it.value }, { it.key.asLong() }).map { (what, at) -> what to LongStream.of(*at.toLongArray()) }
                },
            )
        }

        private val CHUNK_CODEC: Codec<Pair<Long, RememberedChunk>> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.LONG.fieldOf("chunk").forGetter { it.first },
                byPosition(RememberedOptic.CODEC).optionalFieldOf("optics", emptyMap()).forGetter { it.second.optics },
                byPosition(BlockState.CODEC.fieldOf("state")).optionalFieldOf("crossed", emptyMap()).forGetter { it.second.crossed },
            ).apply(instance) { chunk, optics, crossed -> chunk to RememberedChunk(optics, crossed) }
        }

        private val CODEC: Codec<OpticsMap> =
            CHUNK_CODEC.listOf().xmap({ OpticsMap(HashMap(it.toMap())) }, { it.chunks.toList() })

        /** [DataFixTypes.LEVEL] because the record demands one, as `AgeSavedData` names it. */
        private val TYPE: SavedDataType<OpticsMap> =
            SavedDataType(Identifier.withDefaultNamespace(NAME), ::OpticsMap, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): OpticsMap = level.dataStorage.computeIfAbsent(TYPE)
    }
}

/**
 * [level]'s blocks for light to be followed through: read where they are loaded, and as [map] remembers them where they are
 * not. [leaving] is a chunk being unloaded, which the level no longer answers for. Never loads anything. What is neither
 * loaded nor remembered is not [known][isKnown], and reads as stone.
 */
class OpticsView(
    private val level: ServerLevel,
    private val map: OpticsMap,
    private val leaving: LevelChunk? = null,
) : BlockGetter, BeamGround {

    override val blocks: BlockGetter get() = this

    private fun loadedAt(pos: BlockPos): LevelChunk? {
        val at = ChunkPos.containing(pos)
        return if (leaving != null && leaving.pos == at) leaving else level.chunkSource.getChunkNow(at.x, at.z)
    }

    override fun isKnown(pos: BlockPos): Boolean =
        !level.isOutsideBuildHeight(pos) && (loadedAt(pos) != null || map.stateAt(pos) != null)

    override fun getBlockState(pos: BlockPos): BlockState =
        loadedAt(pos)?.getBlockState(pos) ?: map.stateAt(pos) ?: Blocks.STONE.defaultBlockState()

    override fun getFluidState(pos: BlockPos): FluidState = getBlockState(pos).fluidState

    override fun getBlockEntity(pos: BlockPos): BlockEntity? = loadedAt(pos)?.getBlockEntity(pos)

    override fun getHeight(): Int = level.height

    override fun getMinY(): Int = level.minY
}
