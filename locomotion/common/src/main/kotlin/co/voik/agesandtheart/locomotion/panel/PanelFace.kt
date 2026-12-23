package co.voik.agesandtheart.locomotion.panel

import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Where a panel's face is in its block, as its model has it facing north: a plate whose top lies flat at [TOP] until it is
 * tilted [TILT_DEGREES] about [PIVOT_Y] and [PIVOT_Z] around the east–west axis, its far edge lifted. The grid runs from the
 * user's left, which facing north is east, and from the far edge, which is south. All in blocks.
 */
object PanelFace {
    private const val PIXEL = 1.0 / 16

    const val TILT_DEGREES = -22.5f
    const val PIVOT_Y = 4 * PIXEL
    const val PIVOT_Z = 8 * PIXEL
    private const val TOP = 7 * PIXEL

    private const val LEFT_X = 15 * PIXEL
    private const val RIGHT_X = 1 * PIXEL
    private const val FAR_Z = 14 * PIXEL
    private const val NEAR_Z = 2 * PIXEL

    private const val CELL_WIDTH = (LEFT_X - RIGHT_X) / PanelLayout.COLUMNS
    private const val CELL_DEPTH = (FAR_Z - NEAR_Z) / PanelLayout.ROWS

    /** The plate the face is the top of, before it is tilted. */
    val PLATE = AABB(0.0, PIVOT_Y, 1 * PIXEL, 1.0, TOP, 15 * PIXEL)

    /** [part] of the control placed at [placed], as a box on the face before it is tilted. */
    fun boxOf(placed: PlacedControl, part: ControlPart): AABB = AABB(
        LEFT_X - (placed.column + part.left) * CELL_WIDTH,
        TOP + part.low * PIXEL,
        FAR_Z - (placed.row + part.top) * CELL_DEPTH,
        LEFT_X - (placed.column + part.right) * CELL_WIDTH,
        TOP + part.high * PIXEL,
        FAR_Z - (placed.row + part.bottom) * CELL_DEPTH,
    )

    /**
     * The eight corners of [part] of the control placed at [placed], on the face before it is tilted, turned as the part is:
     * its bottom four, then its top four, each going round alike.
     */
    fun cornersOf(placed: PlacedControl, part: ControlPart): List<Vec3> {
        val box = boxOf(placed, part)
        val corners = listOf(box.minY, box.maxY).flatMap { y ->
            listOf(Vec3(box.minX, y, box.minZ), Vec3(box.maxX, y, box.minZ), Vec3(box.maxX, y, box.maxZ), Vec3(box.minX, y, box.maxZ))
        }
        val pivot = part.pivot ?: return corners
        val about = pointOf(placed, pivot.across, pivot.down, 0.0)
        // The user faces the far edge, toward greater z, with their right toward smaller x: clockwise turns +z toward -x.
        val turn = part.turned
        return corners.map { corner ->
            val x = corner.x - about.x
            val z = corner.z - about.z
            Vec3(about.x + x * cos(turn) - z * sin(turn), corner.y, about.z + x * sin(turn) + z * cos(turn))
        }
    }

    /** The point [across] cells from the left and [down] from the far edge of the control placed at [placed], [high] sixteenths off the face, before it is tilted. */
    fun pointOf(placed: PlacedControl, across: Double, down: Double, high: Double): Vec3 =
        Vec3(LEFT_X - (placed.column + across) * CELL_WIDTH, TOP + high * PIXEL, FAR_Z - (placed.row + down) * CELL_DEPTH)

    /** How far [cells] across the face reach, and down it, in blocks. */
    fun widthOf(cells: Double): Double = cells * CELL_WIDTH

    fun depthOf(cells: Double): Double = cells * CELL_DEPTH

    private const val HALF_A_BLOCK = 0.5
    private const val QUARTER_TURN = 90.0

    /** How far a panel facing [facing] is turned clockwise from north, seen from above, as its blockstate turns its model. */
    fun turnFromNorth(facing: Direction): Double = ((facing.get2DDataValue() + 2) % 4) * QUARTER_TURN

    /** [within] a panel's block facing [facing], from its corner, where it is in the block as its model has it facing north. */
    fun asFacingNorth(facing: Direction, within: Vec3): Vec3 {
        val angle = Math.toRadians(turnFromNorth(facing))
        val x = within.x - HALF_A_BLOCK
        val z = within.z - HALF_A_BLOCK
        val turnedX = x * cos(angle).roundToInt() + z * sin(angle).roundToInt()
        val turnedZ = -x * sin(angle).roundToInt() + z * cos(angle).roundToInt()
        return Vec3(turnedX + HALF_A_BLOCK, within.y, turnedZ + HALF_A_BLOCK)
    }

    /** [point], in the panel's block as it is drawn, where it would be on the face before it is tilted. */
    fun untilted(point: Vec3): Vec3 {
        val angle = Math.toRadians(-TILT_DEGREES.toDouble())
        val up = point.y - PIVOT_Y
        val back = point.z - PIVOT_Z
        return Vec3(point.x, PIVOT_Y + up * cos(angle) - back * sin(angle), PIVOT_Z + up * sin(angle) + back * cos(angle))
    }

    /** The press a hand reaching from [from] to [to], in the panel's block as it is drawn, makes on [layout]: what it reaches first. */
    fun pressFrom(layout: PanelLayout, from: Vec3, to: Vec3): PanelPress? {
        val near = untilted(from)
        val far = untilted(to)
        data class Reached(val placed: PlacedControl, val part: ControlPart, val at: Vec3)
        val reached = layout.placed.flatMap { placed ->
            placed.control.parts.mapNotNull { part -> boxOf(placed, part).clip(near, far).orElse(null)?.let { Reached(placed, part, it) } }
        }
        val first = reached.minByOrNull { it.at.distanceToSqr(near) } ?: return null
        val across = (LEFT_X - first.at.x) / CELL_WIDTH - first.placed.column
        val down = (FAR_Z - first.at.z) / CELL_DEPTH - first.placed.row
        return PanelPress(first.placed.column, first.placed.row, first.placed.control.buttonPressed(first.part, across, down))
    }
}
