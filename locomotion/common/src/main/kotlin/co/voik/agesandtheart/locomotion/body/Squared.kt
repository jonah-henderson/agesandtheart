package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.ride.CarPose
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.phys.Vec3
import org.joml.Vector3d
import kotlin.math.abs
import kotlin.math.floor

/**
 * A car standing square to the world: level and upright, facing along an axis, its cells landing on the grid. Its cell at
 * the car's own origin is the block at [origin], and it is turned from facing north by [rotation].
 */
data class Squared(val origin: BlockPos, val rotation: Rotation) {
    private val turnedBack: Rotation get() = TURNED_BACK.getValue(rotation)

    /** The block [cell] of a car is in the world. */
    fun worldOf(cell: BlockPos): BlockPos = origin.offset(cell.rotate(rotation))

    /** The cell of a car the block at [world] is. */
    fun cellOf(world: BlockPos): BlockPos = world.subtract(origin).rotate(turnedBack)

    /** [state], a car's, as it stands in the world. */
    fun inTheWorld(state: BlockState): BlockState = state.rotate(rotation)

    /** [state], standing in the world, as a car holds it. */
    fun inTheCar(state: BlockState): BlockState = state.rotate(turnedBack)

    /** [direction], a car's, in the world; and back. */
    fun inTheWorld(direction: Direction): Direction = rotation.rotate(direction)
    fun inTheCar(direction: Direction): Direction = turnedBack.rotate(direction)

    /** [point], in a car's cells, in the world, turned about the middle of the cell it is in as its block is; and back. */
    fun inTheWorld(point: Vec3): Vec3 = turnedVec(point.subtract(MIDDLE), rotation).add(MIDDLE).add(Vec3.atLowerCornerOf(origin))
    fun inTheCar(point: Vec3): Vec3 = turnedVec(point.subtract(Vec3.atLowerCornerOf(origin)).subtract(MIDDLE), turnedBack).add(MIDDLE)

    /** The blocks of the world [cells], a box of a car's, covers. */
    fun worldBoxOf(cells: BoundingBox): BoundingBox =
        BoundingBox.fromCorners(worldOf(BlockPos(cells.minX(), cells.minY(), cells.minZ())), worldOf(BlockPos(cells.maxX(), cells.maxY(), cells.maxZ())))

    /** Whether any of [body]'s bogeys stands in [level] where it would put it, as it would: whether it stands there as blocks. */
    fun isStandingIn(level: BlockGetter, body: CarBody): Boolean =
        body.bogeys.keys.any { cell -> CarriedBlocks.stateAt(level, worldOf(cell)) == inTheWorld(body.blocks.getValue(cell)) }

    companion object {
        val CODEC: Codec<Squared> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("origin").forGetter(Squared::origin),
                Rotation.CODEC.fieldOf("rotation").forGetter(Squared::rotation),
            ).apply(instance, ::Squared)
        }

        /** How far off square a car may stand and still count, as a direction and in blocks. */
        private const val TURNED_OFF = 1.0e-3
        private const val OFF_THE_GRID = 0.02
        private const val HALF_A_BLOCK = 0.5
        private val MIDDLE = Vec3(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK)

        private val TURNED_BACK = mapOf(
            Rotation.NONE to Rotation.NONE,
            Rotation.CLOCKWISE_90 to Rotation.COUNTERCLOCKWISE_90,
            Rotation.CLOCKWISE_180 to Rotation.CLOCKWISE_180,
            Rotation.COUNTERCLOCKWISE_90 to Rotation.CLOCKWISE_90,
        )

        /** Which way a car facing each way along the ground is turned from facing north. */
        private val ROTATION_FACING = mapOf(
            Direction.NORTH to Rotation.NONE,
            Direction.EAST to Rotation.CLOCKWISE_90,
            Direction.SOUTH to Rotation.CLOCKWISE_180,
            Direction.WEST to Rotation.COUNTERCLOCKWISE_90,
        )

        /** Which way a car facing [facing], along the ground, is turned from facing north. */
        fun rotationFacing(facing: Direction): Rotation = ROTATION_FACING.getValue(facing)

        private fun turnedVec(point: Vec3, rotation: Rotation): Vec3 = when (rotation) {
            Rotation.NONE -> point
            Rotation.CLOCKWISE_90 -> Vec3(-point.z, point.y, point.x)
            Rotation.CLOCKWISE_180 -> Vec3(-point.x, point.y, -point.z)
            Rotation.COUNTERCLOCKWISE_90 -> Vec3(point.z, point.y, -point.x)
        }

        /** How [body] standing as [pose] stands square to the world; null where it does not. */
        fun of(pose: CarPose, body: CarBody): Squared? {
            fun turned(x: Double, y: Double, z: Double): Vec3 = pose.turned.transform(Vector3d(x, y, z)).let { Vec3(it.x, it.y, it.z) }
            val up = turned(0.0, 1.0, 0.0)
            val front = turned(0.0, 0.0, -1.0)
            val isUpright = up.y > 1 - TURNED_OFF
            val facing = Direction.getApproximateNearest(front)
            val isAlongAnAxis = facing.axis.isHorizontal && front.dot(facing.unitVec3) > 1 - TURNED_OFF
            if (!isUpright || !isAlongAnAxis) return null
            val middleOfTheFirstCell = pose.placeFromFloor(body.fromFloor(BlockPos.ZERO).add(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK))
            fun isOnTheGrid(coordinate: Double) = abs(coordinate - floor(coordinate) - HALF_A_BLOCK) < OFF_THE_GRID
            val landsOnTheGrid = isOnTheGrid(middleOfTheFirstCell.x) && isOnTheGrid(middleOfTheFirstCell.y) && isOnTheGrid(middleOfTheFirstCell.z)
            if (!landsOnTheGrid) return null
            return Squared(BlockPos.containing(middleOfTheFirstCell), ROTATION_FACING.getValue(facing))
        }
    }
}
