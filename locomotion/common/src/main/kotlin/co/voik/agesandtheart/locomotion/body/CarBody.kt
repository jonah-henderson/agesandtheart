package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.SavedBlocks
import co.voik.agesandtheart.locomotion.InstrumentPanelBlock
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.LocomotionTags
import co.voik.agesandtheart.locomotion.panel.PanelStance
import co.voik.agesandtheart.locomotion.track.DoorSide
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import java.util.Optional
import java.util.stream.IntStream
import kotlin.math.abs
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.world.item.DyeColor
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * How a car is held by one way of mounting it: its [floor], the middle of where riders stand, from the point between the
 * bogeys that hold it that way, which rides its track; and how far before and behind that point it is held.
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

        private val byMounting = java.util.concurrent.ConcurrentHashMap<Mounting, Holding>()

        /** How the debug car is held by [mounting], for a car whose body has no bogey for it. */
        fun of(mounting: Mounting): Holding = byMounting.computeIfAbsent(mounting) {
            requireNotNull(CarBody.debug(listOf(mounting)).holdingFor(mounting)) { "the debug car is held by every mounting" }
        }
    }
}

/** A cushion resting on one of a body's blocks: the middle of its bottom [at], in the body's cells, facing [facing]. */
data class BodyCushion(val at: Vec3, val facing: Direction, val color: DyeColor) {
    companion object {
        val CODEC: Codec<BodyCushion> = RecordCodecBuilder.create { instance ->
            instance.group(
                Vec3.CODEC.fieldOf("at").forGetter(BodyCushion::at),
                Direction.CODEC.fieldOf("facing").forGetter(BodyCushion::facing),
                DyeColor.CODEC.fieldOf("color").forGetter(BodyCushion::color),
            ).apply(instance, ::BodyCushion)
        }
    }
}

/** Where a rider sits, from the middle of a car's floor, and the box that is clicked to sit there. */
data class Seat(val at: Vec3, val box: AABB)

/** An instrument panel on a body: its [cell], and how its face stands there. */
data class BodyPanel(val cell: BlockPos, val stance: PanelStance)

/**
 * The blocks a car is built of, each in its cell, a cell's corner at its position, all in the car's own space: its right to
 * +x, up to +y and its front to -z; the cushions resting on them; and what its block entities hold, by cell. A body is
 * never changed; a car changed is a new body.
 */
class CarBody(
    val blocks: Map<BlockPos, BlockState>,
    val cushions: List<BodyCushion> = emptyList(),
    val blockEntities: Map<BlockPos, CompoundTag> = emptyMap(),
) {
    /** The cells its blocks reach across. */
    val box: BoundingBox by lazy { BoundingBox.encapsulatingPositions(blocks.keys).orElse(BoundingBox(BlockPos.ZERO)) }

    val boxMiddle: Vec3 by lazy { Vec3((box.minX() + box.maxX() + 1) / 2.0, (box.minY() + box.maxY() + 1) / 2.0, (box.minZ() + box.maxZ() + 1) / 2.0) }

    /** Whether it is built just as [other] is. */
    fun isBuiltAs(other: CarBody): Boolean =
        blocks == other.blocks && cushions == other.cushions && blockEntities == other.blockEntities

    /** Its doors, trapdoors and fence gates, each on the side of the car it is in. */
    val doors: Map<BlockPos, DoorSide> by lazy { CarDoors.sidesOf(this) }

    @Volatile
    private var lastChanged: Pair<Map<BlockPos, BlockState>, CarBody>? = null

    /** It with [changed]'s block states in place of its own in the same cells, as a door opened on board leaves it. */
    fun withChanged(changed: Map<BlockPos, BlockState>): CarBody {
        if (changed.isEmpty()) return this
        lastChanged?.takeIf { it.first == changed }?.let { return it.second }
        val inItsCells = changed.filterKeys { it in blocks }
        val body = CarBody(blocks + inItsCells, cushions, blockEntities)
        lastChanged = changed to body
        return body
    }

    /** The bogeys that hold it to track, and how. */
    val bogeys: Map<BlockPos, Mounting> by lazy {
        blocks.mapNotNull { (cell, state) -> BogeyBlock.mountingOf(state)?.let { cell to it } }.toMap()
    }

    /** The middle of the bogey in [cell], on its track's line, from the middle of its floor: between the two blocks of a wide one. */
    fun bogeyMiddle(cell: BlockPos): Vec3 {
        val middle = fromFloor(cell).add(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK)
        val partner = blocks[cell]?.getOptionalValue(WideBogeyBlock.PARTNER)?.orElse(null) ?: return middle
        return middle.add(partner.unitVec3.scale(HALF_A_BLOCK))
    }

    /** Whether it has more bogeys along track it is held on as [mounting] says than stay on that track round a bend: two. */
    fun hasTooManyBogeysToBend(mounting: Mounting): Boolean =
        bogeys.filterValues { it == mounting }.keys.distinctBy { it.get(mounting.trackAxis) }.size > MOST_BOGEYS_ROUND_A_BEND

    /** Whether a single bogey holds it on track it is held on as [mounting] says: one block, or one wide pair. */
    fun isOnASingleBogey(mounting: Mounting): Boolean {
        return isASingleBogey(bogeys.values.count { it == mounting }, mounting.gauge)
    }

    private val cabin: Collection<BlockPos> by lazy { blocks.keys.filter { it !in bogeys }.ifEmpty { blocks.keys } }

    /** The middle of where riders stand, on top of its lowest blocks that are not bogeys, among its cells. */
    val floorMiddle: Vec3 by lazy {
        val xs = cabin.map { it.x }
        val zs = cabin.map { it.z }
        Vec3((xs.min() + xs.max() + 1) / 2.0, cabin.minOf { it.y } + 1.0, (zs.min() + zs.max() + 1) / 2.0)
    }

    /** Where [cell]'s corner is, from the middle of its floor. */
    fun fromFloor(cell: BlockPos): Vec3 = Vec3.atLowerCornerOf(cell).subtract(floorMiddle)

    /**
     * How far before where [holding] holds it, toward its front along its track, the middles of its back and front cells
     * stand: the back's negative where it is held ahead of it. For one held beside its track, whose track runs up it, ahead
     * is down.
     */
    fun endsAhead(holding: Holding): ClosedFloatingPointRange<Double> {
        val axis = holding.mounting.trackAxis
        val heldFromTheFloor = -holding.floor.get(axis)
        return (heldFromTheFloor - (bounds.max(axis) - HALF_A_BLOCK))..(heldFromTheFloor - (bounds.min(axis) + HALF_A_BLOCK))
    }

    /** Its stop plates' cells. */
    val stopPlates: List<BlockPos> by lazy { blocks.filterValues { it.block is StopPlateBlock }.keys.toList() }

    /**
     * What of it stands in a dock's cell along the track where it comes to rest, held as [holding] says: how far that is before
     * where it is held, as [endsAhead] counts. Its foremost stop plate, the way it comes, front first where it [comesAhead];
     * or where it has none, what was over the dock it was made at, which is the origin of its cells, where any of it is there still. Its height counts only where [wasMadeOnAShaft],
     * and one made on level track lines up in a shaft by the cells over its floor. Failing all, its bogey nearest its middle.
     */
    fun stopsAhead(holding: Holding, wasMadeOnAShaft: Boolean, comesAhead: Boolean): Double {
        val axis = holding.mounting.trackAxis
        fun ahead(cell: BlockPos) = -holding.floor.get(axis) - (fromFloor(cell).get(axis) + HALF_A_BLOCK)
        if (stopPlates.isNotEmpty()) return stopPlates.map(::ahead).let { if (comesAhead) it.max() else it.min() }
        val wasMadeOnSuchTrack = holding.mounting.isBeside == wasMadeOnAShaft
        val isStillThere = blocks.keys.any { it.get(axis) == BlockPos.ZERO.get(axis) }
        if (wasMadeOnSuchTrack && isStillThere) return ahead(BlockPos.ZERO)
        if (holding.mounting.isBeside) return -holding.floor.get(axis) - HALF_A_BLOCK
        val nearestItsMiddle = bogeys.filterValues { it == holding.mounting }.keys
            .minWithOrNull(compareBy({ abs(it.get(axis) + HALF_A_BLOCK - boxMiddle.get(axis)) }, { it.get(axis) }))
        return nearestItsMiddle?.let(::ahead) ?: 0.0
    }

    /** [endsAhead] for its bogeys that hold it as [holding] does; where it has none, where it is held. */
    fun bogeysAhead(holding: Holding): ClosedFloatingPointRange<Double> {
        val axis = holding.mounting.trackAxis
        val heldFromTheFloor = -holding.floor.get(axis)
        val middles = bogeys.filterValues { it == holding.mounting }.keys.map { fromFloor(it).get(axis) + HALF_A_BLOCK }
        if (middles.isEmpty()) return 0.0..0.0
        return (heldFromTheFloor - middles.max())..(heldFromTheFloor - middles.min())
    }

    /** The box it fills, from the middle of its floor. */
    val bounds: AABB by lazy {
        val all = blocks.keys
        AABB(
            all.minOf { it.x }.toDouble(), all.minOf { it.y }.toDouble(), all.minOf { it.z }.toDouble(),
            all.maxOf { it.x } + 1.0, all.maxOf { it.y } + 1.0, all.maxOf { it.z } + 1.0,
        ).move(floorMiddle.reverse())
    }

    /** What its blocks are to bump into and stand on, as boxes from the middle of its floor. */
    val solidBoxes: List<AABB> by lazy {
        blocks.flatMap { (cell, state) ->
            val corner = fromFloor(cell)
            state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs().map { it.move(corner) }
        }
    }

    /** The first of its blocks one at [eye] meets reaching to [reached], both from the middle of its floor, and how far off, squared. */
    fun firstMet(eye: Vec3, reached: Vec3): Pair<BlockPos, Double>? {
        fun metAt(cell: BlockPos): Double? {
            val corner = fromFloor(cell)
            val boxes = blocks.getValue(cell).getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs()
            return boxes.mapNotNull { it.move(corner).clip(eye, reached).orElse(null)?.distanceToSqr(eye) }.minOrNull()
        }
        val passed = AABB(eye, reached).inflate(1.0)
        val near = blocks.keys.filter { passed.contains(fromFloor(it).add(0.5, 0.5, 0.5)) }
        return near.mapNotNull { cell -> metAt(cell)?.let { cell to it } }.minByOrNull { it.second }
    }

    /** [solidBoxes] as shapes. */
    val solidShapes: List<VoxelShape> by lazy { solidBoxes.map(Shapes::create) }

    /** The eight corners of its box, from the middle of its floor: the bottom's four and then the top's, as `Boxes` lays them. */
    val corners: List<Vec3> by lazy {
        listOf(bounds.minY, bounds.maxY).flatMap { y ->
            listOf(Vec3(bounds.minX, y, bounds.minZ), Vec3(bounds.maxX, y, bounds.minZ), Vec3(bounds.maxX, y, bounds.maxZ), Vec3(bounds.minX, y, bounds.maxZ))
        }
    }

    /**
     * How it is held by [mounting]: at the middle of its bogeys that hold it that way, which stand on their track's line, and
     * as far before and behind as they run along it. Null where none do.
     */
    fun holdingFor(mounting: Mounting): Holding? {
        val holding = bogeys.filterValues { it == mounting }.keys.ifEmpty { return null }
        return Holding(mounting, floorMiddle.subtract(heldAt(holding, mounting)), reachOf(holding, mounting))
    }

    /** How it is held by every way it can be. */
    val holdings: List<Holding> by lazy { bogeys.values.distinct().mapNotNull(::holdingFor) }

    /**
     * Where its riders sit, front to back: on its cushions, and on its seat blocks (`car_seats`: Create's), on top of the
     * block, each clicked by its own box.
     */
    val seats: List<Seat> by lazy {
        val onCushions = cushions.map { cushion ->
            val bottom = cushion.at.subtract(floorMiddle)
            Seat(bottom.add(0.0, CUSHION_HEIGHT, 0.0), AABB(bottom.x - HALF_A_BLOCK, bottom.y, bottom.z - HALF_A_BLOCK, bottom.x + HALF_A_BLOCK, bottom.y + CUSHION_HEIGHT * 2, bottom.z + HALF_A_BLOCK))
        }
        val onSeatBlocks = blocks.filterValues { it.`is`(LocomotionTags.CAR_SEATS) }.map { (cell, state) ->
            val shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
            val top = if (shape.isEmpty) HALF_A_BLOCK else shape.max(Direction.Axis.Y)
            val corner = fromFloor(cell)
            Seat(corner.add(HALF_A_BLOCK, top, HALF_A_BLOCK), AABB(corner, corner.add(1.0, maxOf(top, HALF_A_BLOCK), 1.0)))
        }
        (onCushions + onSeatBlocks).sortedWith(compareBy({ it.at.z }, { it.at.x }))
    }

    /** The seat on [cushion], one of its own, as [seats] counts them. */
    fun seatOn(cushion: BodyCushion): Int? {
        val sitsAt = cushion.at.subtract(floorMiddle).add(0.0, CUSHION_HEIGHT, 0.0)
        return seats.indexOfFirst { it.at.distanceToSqr(sitsAt) < SAME_PLACE }.takeIf { it >= 0 }
    }

    /** Its instrument panels. */
    val panels: List<BodyPanel> by lazy {
        blocks.mapNotNull { (cell, state) -> (state.block as? InstrumentPanelBlock)?.let { BodyPanel(cell, it.stanceOf(state)) } }
    }

    /** Whether nothing of it covers [cell]'s [side]. */
    private fun isOpen(cell: BlockPos, side: Direction): Boolean = blocks[cell.relative(side)]?.canOcclude() != true

    /** The cells something can be seen in: every one not walled in on all sides. */
    val seen: List<BlockPos> by lazy { blocks.keys.filter { cell -> Direction.entries.any { isOpen(cell, it) } } }

    /**
     * The points in its room that are tried for blocks in its way, from the middle of its floor: the middle of every cell on
     * its outside and each corner of it less an allowance, so that a block cutting only a little into a cell does not count.
     */
    /** The points of [cell] that must be clear for it to have room, from the middle of its floor: its middle, and near its corners. */
    fun roomPointsIn(cell: BlockPos): List<Vec3> = fromFloor(cell).let { corner -> CORNERS_WITHIN_A_CELL.map(corner::add) }

    val roomPoints: List<Vec3> by lazy {
        val outside = blocks.keys.filter { cell -> Direction.entries.any { blocks[cell.relative(it)] == null } }
        outside.flatMap { cell ->
            val corner = fromFloor(cell)
            CORNERS_WITHIN_A_CELL.map(corner::add)
        }.distinct()
    }

    companion object {
        private const val MOST_BOGEYS_ROUND_A_BEND = 2

        /** How many blocks one wide bogey is: a pair, side by side. */
        private const val WIDE_BOGEY_BLOCKS = 2

        /** Where bogeys in [cells] holding a car as [mounting] say it is held, in its cells: on their track's line. */
        fun heldAt(cells: Collection<BlockPos>, mounting: Mounting): Vec3 {
            fun middleOn(axis: Direction.Axis): Double {
                val along = cells.map { it.get(axis) }
                val middle = if (axis == mounting.trackAxis) (along.min() + along.max()) / 2.0 else along.average()
                return middle + HALF_A_BLOCK
            }
            return Vec3(middleOn(Direction.Axis.X), middleOn(Direction.Axis.Y), middleOn(Direction.Axis.Z))
        }

        /** How far before and behind where they hold it bogeys in [cells] holding a car as [mounting] run. */
        fun reachOf(cells: Collection<BlockPos>, mounting: Mounting): Double {
            val along = cells.map { it.get(mounting.trackAxis) }
            return maxOf((along.max() - along.min()) / 2.0, LEAST_REACH)
        }

        /** Whether [blocks] bogey blocks of [gauge] are one bogey: one block, or one wide pair. */
        fun isASingleBogey(blocks: Int, gauge: Gauge): Boolean = blocks in 1..if (gauge == Gauge.WIDE) WIDE_BOGEY_BLOCKS else 1

        private const val HALF_A_BLOCK = 0.5
        private const val CUSHION_HEIGHT = 0.25
        private const val SAME_PLACE = 1.0e-4
        private const val LEAST_REACH = 0.5
        private const val ALLOWANCE = 0.3

        private val CORNERS_WITHIN_A_CELL: List<Vec3> = listOf(Vec3(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK)) +
            listOf(ALLOWANCE, 1 - ALLOWANCE).flatMap { x ->
                listOf(ALLOWANCE, 1 - ALLOWANCE).flatMap { y -> listOf(ALLOWANCE, 1 - ALLOWANCE).map { z -> Vec3(x, y, z) } }
            }

        /**
         * As saved and sent: each block state once, and every cell as its position and which of them it holds. The box a body
         * once kept is read and let go.
         */
        val CODEC: Codec<CarBody> = RecordCodecBuilder.create { instance ->
            instance.group(
                SavedBlocks.STATE_OR_AIR.listOf().fieldOf("palette").forGetter { it.palette },
                Codec.INT_STREAM.fieldOf("cells").forGetter { IntStream.of(*it.packedCells) },
                BodyCushion.CODEC.listOf().optionalFieldOf("cushions", emptyList()).forGetter(CarBody::cushions),
                HeldByACell.CODEC.listOf().optionalFieldOf("block_entities", emptyList())
                    .forGetter { body -> body.blockEntities.map { (cell, data) -> HeldByACell(cell, data) } },
                BoundingBox.CODEC.optionalFieldOf("box").forGetter { Optional.empty() },
            ).apply(instance) { palette, cells, cushions, held, _ ->
                unpacked(palette, cells.toArray(), cushions, held.associate { it.cell to it.data })
            }
        }

        private val CarBody.palette: List<BlockState> get() = blocks.values.distinct()

        private const val NUMBERS_TO_A_CELL = 4

        private val CarBody.packedCells: IntArray get() {
            val index = palette.withIndex().associate { (number, state) -> state to number }
            return blocks.entries.flatMap { (cell, state) -> listOf(cell.x, cell.y, cell.z, index.getValue(state)) }.toIntArray()
        }

        /** What the block entity in [cell] holds. */
        private data class HeldByACell(val cell: BlockPos, val data: CompoundTag) {
            companion object {
                val CODEC: Codec<HeldByACell> = RecordCodecBuilder.create { instance ->
                    instance.group(
                        BlockPos.CODEC.fieldOf("cell").forGetter(HeldByACell::cell),
                        CompoundTag.CODEC.fieldOf("data").forGetter(HeldByACell::data),
                    ).apply(instance, ::HeldByACell)
                }
            }
        }

        private fun unpacked(
            palette: List<BlockState>,
            cells: IntArray,
            cushions: List<BodyCushion>,
            blockEntities: Map<BlockPos, CompoundTag>,
        ): CarBody {
            val blocks = (cells.indices step NUMBERS_TO_A_CELL)
                .filter { it + NUMBERS_TO_A_CELL <= cells.size }
                .associate { at -> BlockPos(cells[at], cells[at + 1], cells[at + 2]) to (palette.getOrNull(cells[at + 3]) ?: Blocks.AIR.defaultBlockState()) }
                .filterValues { !it.isAir }
            return CarBody(blocks, cushions, blockEntities.filterKeys { it in blocks })
        }

        /** Unweathered cut copper, the first of its kinds. */
        private val CUT_COPPER: BlockState get() = Blocks.CUT_COPPER.asList().first().defaultBlockState()

        private const val SIDE = 1
        private const val FRONT = -2
        private const val BACK = 2
        private const val ROOF = 3

        /**
         * The debug car, standing in for cars players build: a cabin three blocks wide and five long, a block of floor and roof
         * and two of copper walls with windows, two cushions on the floor and a panel before them, with bogeys for each of
         * [mountings] in its roof where it hangs, in its floor where it stands, and in the wall where it is held beside.
         */
        fun debug(mountings: Collection<Mounting>): CarBody = debugBodies.computeIfAbsent(mountings.distinct(), ::laidOutForDebug)

        private val debugBodies = java.util.concurrent.ConcurrentHashMap<List<Mounting>, CarBody>()

        private fun laidOutForDebug(mountings: List<Mounting>): CarBody {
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
            val seats = listOf(BlockPos(0, 1, 0), BlockPos(0, 1, 1))
            blocks[BlockPos(0, 1, -1)] = LocomotionContent.INSTRUMENT_PANEL_BLOCK.defaultBlockState()
                .setValue(InstrumentPanelBlock.FACING, Direction.SOUTH)
            for ((rail, mountingsHeldSo) in mountings.groupBy { it.rail }) {
                mountingsHeldSo.zip(CONNECTOR_PLACES).forEach { (mounting, across) ->
                    for (cell in debugBogeyCells(rail, across)) blocks[cell] = bogey(mounting, rail)
                }
            }
            val cushions = seats.map { BodyCushion(Vec3.atBottomCenterOf(it), Direction.NORTH, DyeColor.RED) }
            return CarBody(blocks, cushions)
        }

        /** Where the debug car's bogeys of each further mounting held one way go across it, their middle always its middle. */
        private val CONNECTOR_PLACES: List<List<Int>> = listOf(listOf(0), listOf(-SIDE, SIDE))

        /** The debug car's cells for bogeys toward [rail], [across] its track: two along its roof, floor or a wall. */
        private fun debugBogeyCells(rail: Direction, across: List<Int>): List<BlockPos> = when (rail) {
            Direction.UP -> across.flatMap { x -> listOf(-1, 1).map { z -> BlockPos(x, ROOF, z) } }
            Direction.DOWN -> across.flatMap { x -> listOf(-1, 1).map { z -> BlockPos(x, 0, z) } }
            Direction.EAST, Direction.WEST -> across.map { z -> BlockPos(rail.stepX * SIDE, 1, z) } + across.map { z -> BlockPos(rail.stepX * SIDE, 2, z) }
            Direction.NORTH, Direction.SOUTH -> {
                val wall = if (rail == Direction.NORTH) FRONT else BACK
                across.map { x -> BlockPos(x, 1, wall) } + across.map { x -> BlockPos(x, 2, wall) }
            }
        }

        private fun bogey(mounting: Mounting, rail: Direction): BlockState {
            val along = if (mounting.isBeside) Direction.Axis.Y else Direction.Axis.Z
            val bogey = requireNotNull(LocomotionContent.bogeyFor(mounting.gauge)) { "the debug car rides only the gauges cars do" }
            return bogey.mountedState(rail, along, Direction.EAST)
        }
    }
}
