package co.voik.agesandtheart.locomotion.panel

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

/**
 * A panel's face, laid flat at [TOP] in its block with its user to the north, before [PanelStance] puts it where it stands.
 * The grid runs from the user's left, which is east, and from the far edge, which is south. All in blocks.
 */
object PanelFace {
    private const val PIXEL = 1.0 / 16

    const val TOP = 7 * PIXEL

    /** How thick the flat panel is. */
    const val FLAT_THICKNESS = 2 * PIXEL

    private const val LEFT_X = 15 * PIXEL
    private const val RIGHT_X = 1 * PIXEL
    private const val FAR_Z = 14 * PIXEL
    private const val NEAR_Z = 2 * PIXEL

    private const val CELL_WIDTH = (LEFT_X - RIGHT_X) / PanelLayout.COLUMNS
    private const val CELL_DEPTH = (FAR_Z - NEAR_Z) / PanelLayout.ROWS

    /** The flat panel's plate, which the face is the top of. */
    val FLAT_PLATE = AABB(0.0, TOP - FLAT_THICKNESS, 0.0, 1.0, TOP, 1.0)

    /** [part] of the control placed at [placed], as a box on the face. */
    fun boxOf(placed: PlacedControl, part: ControlPart): AABB = AABB(
        LEFT_X - (placed.column + part.left) * CELL_WIDTH,
        TOP + part.low * PIXEL,
        FAR_Z - (placed.row + part.top) * CELL_DEPTH,
        LEFT_X - (placed.column + part.right) * CELL_WIDTH,
        TOP + part.high * PIXEL,
        FAR_Z - (placed.row + part.bottom) * CELL_DEPTH,
    )

    /**
     * The eight corners of [part] of the control placed at [placed], on the face, turned as the part is:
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

    /** The point [across] cells from the left and [down] from the far edge of the control placed at [placed], [high] sixteenths off the face. */
    fun pointOf(placed: PlacedControl, across: Double, down: Double, high: Double): Vec3 =
        Vec3(LEFT_X - (placed.column + across) * CELL_WIDTH, TOP + high * PIXEL, FAR_Z - (placed.row + down) * CELL_DEPTH)

    /** How far [cells] across the face reach, and down it, in blocks. */
    fun widthOf(cells: Double): Double = cells * CELL_WIDTH

    fun depthOf(cells: Double): Double = cells * CELL_DEPTH

    /**
     * The press a hand reaching from [near] to [far], as [PanelStance.onTheFace] has them, makes on [layout]: what it reaches
     * first, and nothing from behind the face, as through the wall a panel is on.
     */
    fun pressFrom(layout: PanelLayout, near: Vec3, far: Vec3): PanelPress? {
        if (near.y < TOP) return null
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
