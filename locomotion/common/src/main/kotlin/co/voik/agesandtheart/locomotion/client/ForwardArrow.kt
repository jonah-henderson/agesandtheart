package co.voik.agesandtheart.locomotion.client

import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * A big flat arrow lying just over a car's top, pointing the way it faces, as long as the car is along that way and as wide
 * as it is across, so that it never reaches past the car's own outline.
 */
object ForwardArrow {
    private const val LIFT_OVER_THE_TOP = 0.15
    private const val THICKNESS = 0.08

    /** How far above the car's top the arrow takes up. */
    const val ROOM_ABOVE = LIFT_OVER_THE_TOP + THICKNESS

    /** The boxes the arrow is built of, over the box from [lowest] to [highest], pointing [facing]; none for upright facing. */
    fun boxes(lowest: Vec3, highest: Vec3, facing: Direction): List<AABB> {
        if (facing.axis.isVertical) return emptyList()
        val forward = facing.unitVec3
        val right = facing.clockWise.unitVec3
        val size = highest.subtract(lowest)
        val length = abs(size.dot(forward))
        val width = minOf(abs(size.dot(right)), length * WIDEST_FOR_ITS_LENGTH)
        val middle = Vec3((lowest.x + highest.x) / 2, highest.y + LIFT_OVER_THE_TOP, (lowest.z + highest.z) / 2)
        fun slab(fromAlong: Double, toAlong: Double, halfWidth: Double): AABB {
            val oneCorner = middle.add(forward.scale(fromAlong)).add(right.scale(-halfWidth))
            val otherCorner = middle.add(forward.scale(toAlong)).add(right.scale(halfWidth)).add(0.0, THICKNESS, 0.0)
            return AABB(oneCorner, otherCorner)
        }
        val headLength = minOf(width, length * LONGEST_HEAD_FOR_ITS_LENGTH)
        val headStarts = length / 2 - headLength
        val shaft = slab(-length / 2 * SHAFT_REACH, headStarts, width * SHAFT_SHARE / 2)
        val step = headLength / HEAD_STEPS
        val head = (0..<HEAD_STEPS).map { index ->
            val narrowing = 1 - index.toDouble() / HEAD_STEPS
            slab(headStarts + index * step, headStarts + (index + 1) * step, width / 2 * narrowing)
        }
        return listOf(shaft) + head
    }

    private fun abs(value: Double) = kotlin.math.abs(value)

    private const val WIDEST_FOR_ITS_LENGTH = 0.8
    private const val LONGEST_HEAD_FOR_ITS_LENGTH = 0.45
    private const val SHAFT_SHARE = 0.35
    private const val SHAFT_REACH = 0.85
    private const val HEAD_STEPS = 10

    /** The arrow's colour, a bright yellow seen through a little. */
    const val COLOUR = 0xD0FFD040.toInt()
}
