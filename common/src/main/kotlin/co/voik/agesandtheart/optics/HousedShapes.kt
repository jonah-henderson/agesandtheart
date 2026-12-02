package co.voik.agesandtheart.optics

import net.minecraft.core.Direction
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * The shape of an optical block housed in the emitter's cage: the cage, a fitting at its front, and an arm out to a
 * conduit port on each other side, turned to each way it can face.
 */
class HousedShapes(frontNear: Double, frontFar: Double, frontHalfWidth: Double) {
    private val shapes: Map<Direction, VoxelShape> = Direction.entries.associateWith { front ->
        val fitting = inFrom(front, frontNear, frontFar, frontHalfWidth)
        val armsAndPorts = Direction.entries.filter { it != front }.map { side ->
            val port = inFrom(side, near = 0.0, far = PORT_DEPTH, halfWidth = PORT_HALF_WIDTH)
            val arm = inFrom(side, near = PORT_DEPTH, far = CAGE_NEAR, halfWidth = ARM_HALF_WIDTH)
            Shapes.or(port, arm)
        }
        armsAndPorts.fold(Shapes.or(CAGE, fitting), Shapes::or)
    }

    fun facing(front: Direction): VoxelShape = shapes.getValue(front)

    private companion object {
        const val MIDDLE = 8.0
        const val EDGE = 16.0
        const val CAGE_NEAR = 4.0
        const val PORT_DEPTH = 1.0
        const val PORT_HALF_WIDTH = 4.0
        const val ARM_HALF_WIDTH = 2.0
        val CAGE: VoxelShape = Block.box(CAGE_NEAR, CAGE_NEAR, CAGE_NEAR, EDGE - CAGE_NEAR, EDGE - CAGE_NEAR, EDGE - CAGE_NEAR)

        /**
         * A box on the line through the middle of [side], [halfWidth] about it, from [near] to [far] in from that side,
         * in pixels.
         */
        fun inFrom(side: Direction, near: Double, far: Double, halfWidth: Double): VoxelShape {
            fun along(axis: Direction.Axis): Pair<Double, Double> = when {
                axis != side.axis -> MIDDLE - halfWidth to MIDDLE + halfWidth
                side.axisDirection == Direction.AxisDirection.POSITIVE -> EDGE - far to EDGE - near
                else -> near to far
            }
            val (x1, x2) = along(Direction.Axis.X)
            val (y1, y2) = along(Direction.Axis.Y)
            val (z1, z2) = along(Direction.Axis.Z)
            return Block.box(x1, y1, z1, x2, y2, z2)
        }
    }
}
