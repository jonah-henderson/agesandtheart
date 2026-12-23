package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.SavedBlocks
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.track.BuildingSide
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.util.SimpleBitStorage
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import java.util.stream.LongStream

/** The blocks of [box] as they stood, each by its number in [palette], packed in the order [indexOf] counts them. */
class Ground private constructor(val box: BoundingBox, private val palette: List<BlockState>, private val packed: LongArray) {

    private val storage: SimpleBitStorage by lazy { SimpleBitStorage(bitsFor(palette.size), box.cellCount(), packed) }

    /** What stood within [within] that was not air, block by block. */
    fun heldWithin(within: BoundingBox): Map<BlockPos, BlockState> {
        val held = mutableMapOf<BlockPos, BlockState>()
        for (position in BlockPos.betweenClosed(within.minX(), within.minY(), within.minZ(), within.maxX(), within.maxY(), within.maxZ())) {
            if (!box.isInside(position)) continue
            val state = palette[storage.get(indexOf(position))]
            if (!state.isAir) held[position.immutable()] = state
        }
        return held
    }

    private fun indexOf(position: BlockPos): Int =
        ((position.y - box.minY()) * box.zSpan + (position.z - box.minZ())) * box.xSpan + (position.x - box.minX())

    companion object {
        private fun BoundingBox.cellCount(): Int = xSpan * ySpan * zSpan

        private fun bitsFor(paletteSize: Int): Int = maxOf(1, Mth.ceillog2(paletteSize))

        /** [box] in [level] as it stands now, [except] those blocks, taken for air. */
        fun of(box: BoundingBox, level: ServerLevel, except: Set<BlockPos> = emptySet()): Ground {
            val numbers = LinkedHashMap<BlockState, Int>()
            val cells = IntArray(box.cellCount())
            // Some twenty-five thousand blocks, numbered in the order indexOf counts them.
            var index = 0
            for (y in box.minY()..box.maxY()) for (z in box.minZ()..box.maxZ()) for (x in box.minX()..box.maxX()) {
                val position = BlockPos(x, y, z)
                val state = if (position in except) Blocks.AIR.defaultBlockState() else level.getBlockState(position)
                cells[index++] = numbers.getOrPut(state) { numbers.size }
            }
            val storage = SimpleBitStorage(bitsFor(numbers.size), cells.size)
            cells.forEachIndexed(storage::set)
            return Ground(box, numbers.keys.toList(), storage.raw)
        }

        val CODEC: Codec<Ground> = RecordCodecBuilder.create { instance ->
            instance.group(
                BoundingBox.CODEC.fieldOf("box").forGetter(Ground::box),
                SavedBlocks.STATE_OR_AIR.listOf().fieldOf("palette").forGetter(Ground::palette),
                Codec.LONG_STREAM.fieldOf("packed").forGetter { LongStream.of(*it.packed) },
            ).apply(instance) { box, palette, packed -> Ground(box, palette, packed.toArray()) }
        }
    }
}

/**
 * What stood about each dock as it was placed, as far as its box could ever reach: a block that still stands there unchanged
 * is the ground's, and never part of a car made there.
 */
class GroundAtDocks private constructor(saved: Map<BlockPos, Ground>) : SavedData() {
    private val byDock: MutableMap<BlockPos, Ground> = saved.toMutableMap()

    operator fun get(dock: BlockPos): Ground? = byDock[dock]

    /** Remembers what stands about [dock] now as its scenery, [except] those blocks, which are taken for air. */
    fun remember(dock: BlockPos, level: ServerLevel, except: Set<BlockPos> = emptySet()) {
        byDock[dock] = Ground.of(BuildingSide.reachAbout(dock), level, except)
        setDirty()
    }

    fun forget(dock: BlockPos) {
        if (byDock.remove(dock) != null) setDirty()
    }

    private data class AtDock(val dock: BlockPos, val ground: Ground)

    companion object {
        private val AT_DOCK_CODEC: Codec<AtDock> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("dock").forGetter(AtDock::dock),
                Ground.CODEC.fieldOf("ground").forGetter(AtDock::ground),
            ).apply(instance, ::AtDock)
        }

        private val CODEC: Codec<GroundAtDocks> = AT_DOCK_CODEC.listOf().fieldOf("docks").codec().xmap(
            { docks -> GroundAtDocks(docks.associate { it.dock to it.ground }) },
            { saved -> saved.byDock.map { (dock, ground) -> AtDock(dock, ground) } },
        )

        private val TYPE: SavedDataType<GroundAtDocks> =
            SavedDataType(Locomotion.id("ground_at_docks"), { GroundAtDocks(emptyMap()) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): GroundAtDocks = level.dataStorage.computeIfAbsent(TYPE)
    }
}
