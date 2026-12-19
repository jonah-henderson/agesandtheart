package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.SlabType
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.stream.IntStream

/**
 * How a car is held by one way of mounting it: its [floor], the middle of where riders stand, from the point between the
 * connectors that hold it that way, which rides its track; and how far before and behind that point it is held.
 */
data class Holding(val mounting: Mounting, val floor: Vec3, val reach: Double) {
    companion object {
        val CODEC: Codec<Holding> = RecordCodecBuilder.create { instance ->
            instance.group(
                Mounting.CODEC.fieldOf("mounting").forGetter(Holding::mounting),
                Vec3.CODEC.fieldOf("floor").forGetter(Holding::floor),
                Codec.DOUBLE.fieldOf("reach").forGetter(Holding::reach),
            ).apply(instance, ::Holding)
        }

        private val byMounting: Map<Mounting, Holding> by lazy {
            Mounting.ALL.associateWith { mounting ->
                requireNotNull(CarBody.debug(listOf(mounting)).holdingFor(mounting)) { "the debug car is held by every mounting" }
            }
        }

        /** How the debug car is held by [mounting], for a car whose body has no connector for it. */
        fun of(mounting: Mounting): Holding = byMounting.getValue(mounting)
    }
}

/**
 * The blocks a car is built of, each in its cell, a cell's corner at its position, all in the car's own space: its right to
 * +x, up to +y and its front to -z. A body is never changed; a car changed is a new body.
 */
class CarBody(val blocks: Map<BlockPos, BlockState>) {

    /** What holds it to track, and how. */
    val connectors: Map<BlockPos, Mounting> by lazy {
        blocks.mapNotNull { (cell, state) -> CarConnectorBlock.mountingOf(state)?.let { cell to it } }.toMap()
    }

    private val cabin: Collection<BlockPos> by lazy { blocks.keys.filter { it !in connectors }.ifEmpty { blocks.keys } }

    /** The middle of where riders stand, on top of its lowest blocks that are not connectors, among its cells. */
    val floorMiddle: Vec3 by lazy {
        val xs = cabin.map { it.x }
        val zs = cabin.map { it.z }
        Vec3((xs.min() + xs.max() + 1) / 2.0, cabin.minOf { it.y } + 1.0, (zs.min() + zs.max() + 1) / 2.0)
    }

    /** Where [cell]'s corner is, from the middle of its floor. */
    fun fromFloor(cell: BlockPos): Vec3 = Vec3.atLowerCornerOf(cell).subtract(floorMiddle)

    /** The box it fills, from the middle of its floor. */
    val bounds: AABB by lazy {
        val all = blocks.keys
        AABB(
            all.minOf { it.x }.toDouble(), all.minOf { it.y }.toDouble(), all.minOf { it.z }.toDouble(),
            all.maxOf { it.x } + 1.0, all.maxOf { it.y } + 1.0, all.maxOf { it.z } + 1.0,
        ).move(floorMiddle.reverse())
    }

    /** The eight corners of its box, from the middle of its floor: the bottom's four and then the top's, as `Boxes` lays them. */
    val corners: List<Vec3> by lazy {
        listOf(bounds.minY, bounds.maxY).flatMap { y ->
            listOf(Vec3(bounds.minX, y, bounds.minZ), Vec3(bounds.maxX, y, bounds.minZ), Vec3(bounds.maxX, y, bounds.maxZ), Vec3(bounds.minX, y, bounds.maxZ))
        }
    }

    /**
     * How it is held by [mounting]: at the middle of its connectors that hold it that way, from a block below its track's line
     * where it hangs and a block above where it stands, and as far before and behind as they run. Null where none do.
     */
    fun holdingFor(mounting: Mounting): Holding? {
        val holding = connectors.filterValues { it == mounting }.keys.ifEmpty { return null }
        val zs = holding.map { it.z }
        val trackAbove = if (mounting.hold == Hold.HANGING) 1.0 else -1.0
        val heldAt = Vec3(
            holding.map { it.x }.average() + HALF_A_BLOCK,
            holding.map { it.y }.average() + HALF_A_BLOCK + trackAbove,
            (zs.min() + zs.max()) / 2.0 + HALF_A_BLOCK,
        )
        val reach = maxOf((zs.max() - zs.min()) / 2.0, LEAST_REACH)
        return Holding(mounting, floorMiddle.subtract(heldAt), reach)
    }

    /** How it is held by every way it can be. */
    val holdings: List<Holding> by lazy { connectors.values.distinct().mapNotNull(::holdingFor) }

    /** Whether nothing of it covers [cell]'s [side]. */
    private fun isOpen(cell: BlockPos, side: Direction): Boolean = blocks[cell.relative(side)]?.canOcclude() != true

    /** The cells something can be seen in: every one not walled in on all sides. */
    val seen: List<BlockPos> by lazy { blocks.keys.filter { cell -> Direction.entries.any { isOpen(cell, it) } } }

    /**
     * The points in its room that are tried for blocks in its way, from the middle of its floor: the middle of every cell on
     * its outside and each corner of it less an allowance, so that a block cutting only a little into a cell does not count.
     */
    val roomPoints: List<Vec3> by lazy {
        val outside = blocks.keys.filter { cell -> Direction.entries.any { blocks[cell.relative(it)] == null } }
        outside.flatMap { cell ->
            val corner = fromFloor(cell)
            CORNERS_WITHIN_A_CELL.map(corner::add)
        }.distinct()
    }

    companion object {
        private const val HALF_A_BLOCK = 0.5
        private const val LEAST_REACH = 0.5
        private const val ALLOWANCE = 0.3

        private val CORNERS_WITHIN_A_CELL: List<Vec3> = listOf(Vec3(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK)) +
            listOf(ALLOWANCE, 1 - ALLOWANCE).flatMap { x ->
                listOf(ALLOWANCE, 1 - ALLOWANCE).flatMap { y -> listOf(ALLOWANCE, 1 - ALLOWANCE).map { z -> Vec3(x, y, z) } }
            }

        /** As saved and sent: each block state once, and every cell as its position and which of them it holds. */
        val CODEC: Codec<CarBody> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockState.CODEC.listOf().fieldOf("palette").forGetter { it.palette },
                Codec.INT_STREAM.fieldOf("cells").forGetter { IntStream.of(*it.packedCells) },
            ).apply(instance) { palette, cells -> unpacked(palette, cells.toArray()) }
        }

        private val CarBody.palette: List<BlockState> get() = blocks.values.distinct()

        private const val NUMBERS_TO_A_CELL = 4

        private val CarBody.packedCells: IntArray get() {
            val index = palette.withIndex().associate { (number, state) -> state to number }
            return blocks.entries.flatMap { (cell, state) -> listOf(cell.x, cell.y, cell.z, index.getValue(state)) }.toIntArray()
        }

        private fun unpacked(palette: List<BlockState>, cells: IntArray): CarBody {
            val blocks = (cells.indices step NUMBERS_TO_A_CELL)
                .filter { it + NUMBERS_TO_A_CELL <= cells.size }
                .associate { at -> BlockPos(cells[at], cells[at + 1], cells[at + 2]) to (palette.getOrNull(cells[at + 3]) ?: Blocks.AIR.defaultBlockState()) }
                .filterValues { !it.isAir }
            return CarBody(blocks)
        }

        /** Unweathered cut copper, the first of its kinds. */
        private val CUT_COPPER: BlockState get() = Blocks.CUT_COPPER.asList().first().defaultBlockState()

        private const val SIDE = 1
        private const val FRONT = -2
        private const val BACK = 2
        private const val ROOF = 3

        /**
         * The debug car, standing in for cars players build: a cabin three blocks wide and five long, a block of floor and roof
         * and two of copper walls with windows, two seats and a stand for its panel, with connectors for each of [mountings]
         * in its roof where it hangs and in its floor where it stands.
         */
        fun debug(mountings: Collection<Mounting>): CarBody {
            val blocks = mutableMapOf<BlockPos, BlockState>()
            for (x in -SIDE..SIDE) for (z in FRONT..BACK) {
                blocks[BlockPos(x, 0, z)] = Blocks.DARK_OAK_PLANKS.defaultBlockState()
                blocks[BlockPos(x, ROOF, z)] = CUT_COPPER
                val isWall = x == -SIDE || x == SIDE || z == FRONT || z == BACK
                if (!isWall) continue
                blocks[BlockPos(x, 1, z)] = CUT_COPPER
                val isWindow = z != BACK && (x == 0 || z != FRONT)
                blocks[BlockPos(x, 2, z)] = if (isWindow) Blocks.GLASS.defaultBlockState() else CUT_COPPER
            }
            fun slab(block: net.minecraft.world.level.block.Block) = block.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM)
            blocks[BlockPos(0, 1, 0)] = slab(Blocks.DARK_OAK_SLAB)
            blocks[BlockPos(0, 1, 1)] = slab(Blocks.DARK_OAK_SLAB)
            blocks[BlockPos(0, 1, -1)] = slab(Blocks.POLISHED_BLACKSTONE_SLAB)
            for ((hold, mountingsHeldSo) in mountings.distinct().groupBy { it.hold }) {
                val layer = if (hold == Hold.HANGING) ROOF else 0
                mountingsHeldSo.zip(CONNECTOR_PLACES).forEach { (mounting, xs) ->
                    for (x in xs) for (z in listOf(-1, 1)) blocks[BlockPos(x, layer, z)] = connector(mounting)
                }
            }
            return CarBody(blocks)
        }

        /** Where the debug car's connectors of each further mounting held one way go across it, their middle always its middle. */
        private val CONNECTOR_PLACES: List<List<Int>> = listOf(listOf(0), listOf(-SIDE, SIDE))

        private fun connector(mounting: Mounting): BlockState = LocomotionContent.CAR_CONNECTOR_BLOCK.defaultBlockState()
            .setValue(CarConnectorBlock.GAUGE, mounting.gauge)
            .setValue(CarConnectorBlock.HOLD, mounting.hold)
    }
}
