package co.voik.agesandtheart.optics

import co.voik.agesandtheart.compat.CarriedStructures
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
import net.minecraft.world.entity.Entity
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
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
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
 * A chunk is remembered as it stops being readable, after which nothing in it can change, whether or not it goes on to
 * unload, and again each time the level saves, for a server that stops without warning. Where a chunk is loaded it is read instead of this ([OpticsView]), so a row here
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
    private data class RememberedChunk(
        val optics: Map<BlockPos, RememberedOptic>,
        val crossed: Map<BlockPos, BlockState>,
        /** What each capacitor's share has come to since, worked out while it was not loaded, until it takes it back. */
        val stores: MutableMap<BlockPos, Int>,
    ) {
        /** Those that send out a beam. */
        val sources: List<BlockPos> by lazy { optics.filterValues { sendsToward(it.state) != null }.keys.toList() }
    }

    /** Where a source's beam goes were it lit, as [followedAt]: every block it could [meet][met], and those it [ends] against. */
    class Way(val met: LongSet, val ends: List<BlockPos>, val followedAt: Long)

    /**
     * The way of each source that has ticked or been asked about, by the source's chunk. Kept because the chunks of a line
     * may unload in any order, the one its source stands in last. Never saved.
     */
    private val ways = HashMap<Long, HashMap<BlockPos, Way>>()

    val chunkCount: Int get() = chunks.size
    val opticCount: Int get() = chunks.values.sumOf { it.optics.size }
    val crossedCount: Int get() = chunks.values.sumOf { it.crossed.size }

    fun opticAt(pos: BlockPos): RememberedOptic? = chunks[ChunkPos.pack(pos)]?.optics?.get(pos)

    /** What stood at [pos] as a beam meets it, or null where it is not known. */
    fun stateAt(pos: BlockPos): BlockState? {
        val chunk = chunks[ChunkPos.pack(pos)] ?: return null
        return chunk.optics[pos]?.state ?: chunk.crossed[pos]
    }

    /** Told of each optical block at [pos] every tick it ticks, lit or not; one that sends out no beam has no way to follow. */
    fun sourceTicked(level: ServerLevel, pos: BlockPos) {
        val view = OpticsView(level, this)
        if (sendsToward(view.getBlockState(pos)) != null) wayOf(view, pos)
    }

    /** The way of the source at [source], followed again every so often, as what it crosses may change wherever that is loaded. */
    fun wayOf(view: OpticsView, source: BlockPos): Way {
        val fromItsChunk = ways.getOrPut(ChunkPos.pack(source)) { HashMap() }
        val last = fromItsChunk[source]
        if (last != null && view.now - last.followedAt < WAYS_FOLLOWED_EVERY) return last
        return wayFrom(view, source).also { fromItsChunk[source.immutable()] = it }
    }

    /** Every laser there would be were every source in the level lit that can send one. */
    fun lasersWereAllLit(view: OpticsView): List<BeamSegment> {
        val sources = ways.values.flatMapTo(mutableSetOf()) { it.keys } + chunks.values.flatMap { it.sources }
        return sources.filter { view.isKnown(it) && sendsALaser(view.getBlockState(it)) }.flatMap { followedFrom(view, it).segments }
    }

    /** Every source near enough to each block to reach it, found once a chunk however many blocks are asked about. */
    inner class Feeders(private val view: OpticsView) {
        private val byEnd = HashMap<Long, Map<BlockPos, List<BlockPos>>>()

        /** The sources whose beams end at [taker]. */
        fun of(taker: BlockPos): List<BlockPos> =
            chunksReaching(ChunkPos.containing(taker)).flatMap { key -> byEnd.getOrPut(key) { endsFrom(key) }[taker].orEmpty() }

        private fun endsFrom(chunk: Long): Map<BlockPos, List<BlockPos>> {
            val sources = ways[chunk]?.keys.orEmpty() + chunks[chunk]?.sources.orEmpty()
            return sources.flatMap { source -> wayOf(view, source).ends.map { it to source } }.groupBy({ it.first }, { it.second })
        }
    }

    /** What the capacitor at [pos] was left with while it was not loaded, where that has been worked out since. */
    fun storeSince(pos: BlockPos): Int? = chunks[ChunkPos.pack(pos)]?.stores?.get(pos)

    /** The same, to be kept by the capacitor itself from now on. */
    fun takeStoreSince(pos: BlockPos): Int? {
        val stores = chunks[ChunkPos.pack(pos)]?.stores ?: return null
        return stores.remove(pos)?.also { setDirty() }
    }

    /** Keeps [share] for the capacitor at [pos], which is not loaded. */
    fun keepStore(pos: BlockPos, share: Int) {
        val stores = chunks[ChunkPos.pack(pos)]?.stores ?: return
        if (stores.put(pos.immutable(), share) != share) setDirty()
    }

    /** Remembers [chunk] as it stops being readable, on its way to unloading or not. */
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
        val stores = was?.stores.orEmpty().filterKeys { it in optics }.toMutableMap()
        val now = if (isEmpty) null else RememberedChunk(optics, crossed, stores)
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
            for (key in chunksReaching(chunk)) {
                val ticked = ways[key]
                ticked?.keys?.removeIf { view.isKnown(it) && sendsToward(view.getBlockState(it)) == null }
                ticked?.values?.forEach { cells.addAll(it.met) }
                val sources = ticked?.keys.orEmpty() + chunks[key]?.sources.orEmpty()
                for (source in sources) cells.addAll(followed.getOrPut(source) { wayFrom(view, source).met })
            }
            return cells
        }
    }

    companion object {
        private const val NAME = "agesandtheart_optics"

        /** How often a source's beam is followed whether or not it is lit, in ticks. */
        private const val WAYS_FOLLOWED_EVERY = 20L

        private const val CHUNK_BITS = 4
        private const val CHUNK_WIDTH = 1 shl CHUNK_BITS

        /** How many chunks from its own a beam can reach: [Beam.LASER_RANGE] from the far edge of one. */
        private const val CHUNKS_REACHED = (Beam.LASER_RANGE + CHUNK_WIDTH - 1) / CHUNK_WIDTH

        /** Bright enough that no splitter shares it away to nothing. */
        private val FOLLOWED_AS = Light(Light.MOST, RimeColour.WHITE)

        /** Every chunk a beam into [chunk] could come from, itself among them. */
        private fun chunksReaching(chunk: ChunkPos): List<Long> =
            (-CHUNKS_REACHED..CHUNKS_REACHED).flatMap { x -> (-CHUNKS_REACHED..CHUNKS_REACHED).map { z -> ChunkPos.pack(chunk.x + x, chunk.z + z) } }

        /** The way of the source at [source], read through [view], past whatever moves in it; none where no source stands. */
        fun wayFrom(view: OpticsView, source: BlockPos): Way {
            val met = LongOpenHashSet()
            return Way(met, followedFrom(view, source, met::add).hits.map { it.pos }, view.now)
        }

        /** The beam of the source at [source] as it would be lit, each block it could meet told to [meeting]. */
        private fun followedFrom(view: OpticsView, source: BlockPos, meeting: (Long) -> Unit = {}): BeamPath {
            val toward = if (view.isKnown(source)) sendsToward(view.getBlockState(source)) else null
            if (toward == null) return BeamPath.DARK
            val noting = object : BeamGround {
                override val blocks: BlockGetter get() = view
                override fun isKnown(pos: BlockPos): Boolean = view.isKnown(pos).also { isKnown -> if (isKnown) meeting(pos.asLong()) }
                override fun firstInTheWay(start: Vec3, end: Vec3): Double? = null
            }
            return Beam.trace(noting, source, toward, FOLLOWED_AS, Beam.LASER_RANGE, diffuse = false)
        }

        /** Whether what [state] is may send a laser, where a collector sends only unfocused light. */
        private fun sendsALaser(state: BlockState): Boolean = sendsToward(state) != null && state.block !is SunlightCollectorBlock

        /** The way what [state] is sends a beam out, or null where it sends none. */
        fun sendsToward(state: BlockState): Direction? = when (state.block) {
            is AstriteEmitterBlock -> state.getValue(AstriteEmitterBlock.FACING)
            is SunlightCollectorBlock -> state.getValue(SunlightCollectorBlock.FACING)
            is BeamMergerBlock -> state.getValue(HalfSilvered.FACES).first
            else -> null
        }

        /** Whether [state] is remembered wherever it stands, rather than only in a beam's way. */
        fun isRemembered(state: BlockState): Boolean = when (state.block) {
            is AstriteEmitterBlock, is SunlightCollectorBlock, is BeamMergerBlock, is BeamReceiverBlock, is DispersionLensBlock,
            is OpticalConduitBlock, is CapacitorBlock, is LightStationBlock,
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
                byPosition(Codec.INT.fieldOf("stored")).optionalFieldOf("stores", emptyMap()).forGetter { it.second.stores },
            ).apply(instance) { chunk, optics, crossed, stores -> chunk to RememberedChunk(optics, crossed, stores.toMutableMap()) }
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
 * not. [leaving] is a chunk on its way out, which the level no longer answers for. Never loads anything. What is neither
 * loaded nor remembered is not [known][isKnown], and reads as stone.
 */
class OpticsView(
    private val level: ServerLevel,
    private val map: OpticsMap,
    private val leaving: LevelChunk? = null,
) : BlockGetter, BeamGround {

    override val blocks: BlockGetter get() = this

    val now: Long get() = level.gameTime

    /** The chunk last asked for, since the next block is mostly in the same one. A view is not kept from tick to tick. */
    private var lastKey = ChunkPos.INVALID_CHUNK_POS
    private var lastChunk: LevelChunk? = null

    private fun loadedAt(pos: BlockPos): LevelChunk? {
        val key = ChunkPos.pack(pos)
        if (key == lastKey) return lastChunk
        val at = ChunkPos.containing(pos)
        val chunk = if (leaving != null && leaving.pos == at) leaving else level.chunkSource.getChunkNow(at.x, at.z)
        lastKey = key
        lastChunk = chunk
        return chunk
    }

    /** The optical block at [pos] with all that is known of it, or null where there is none. */
    fun opticAt(pos: BlockPos): RememberedOptic? {
        val chunk = loadedAt(pos) ?: return map.opticAt(pos)
        val state = chunk.getBlockState(pos)
        if (!OpticsMap.isRemembered(state)) return null
        val before = map.opticAt(pos)?.takeIf { it.state.block == state.block } ?: RememberedOptic(state)
        val optic = before.copy(state = state)
        return (chunk.getBlockEntity(pos) as? RemembersForLight)?.addTo(optic) ?: optic
    }

    /** What the capacitor at [pos] holds. A loaded one first takes back what was worked out for it while it was not. */
    fun storedIn(pos: BlockPos): Int {
        val capacitor = getBlockEntity(pos) as? CapacitorBlockEntity
        if (capacitor == null) return map.storeSince(pos) ?: map.opticAt(pos)?.stored ?: 0
        map.takeStoreSince(pos)?.let(capacitor::storeShare)
        return capacitor.stored
    }

    /** Leaves the capacitor at [pos] with [share] of its cluster's store. */
    fun store(pos: BlockPos, share: Int) {
        val capacitor = getBlockEntity(pos) as? CapacitorBlockEntity
        if (capacitor != null) capacitor.storeShare(share) else map.keepStore(pos, share)
    }

    override fun firstInTheWay(start: Vec3, end: Vec3): Double? {
        val inTheWay = level.getEntities(null as Entity?, AABB(start, end)) { Beam.stopsBeams(it) }
        val stops = inTheWay.mapNotNull { Beam.distanceInto(it.boundingBox, start, end) } +
            listOfNotNull(CarriedStructures.whereABeamStops(level, start, end))
        return stops.minOrNull()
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
