package co.voik.agesandtheart.locomotion.panel

import net.minecraft.world.phys.AABB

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

    /** [part] of the control placed at [placed], as a box on the face before it is tilted. */
    fun boxOf(placed: PlacedControl, part: ControlPart): AABB = AABB(
        LEFT_X - (placed.column + part.left) * CELL_WIDTH,
        TOP + part.low * PIXEL,
        FAR_Z - (placed.row + part.top) * CELL_DEPTH,
        LEFT_X - (placed.column + part.right) * CELL_WIDTH,
        TOP + part.high * PIXEL,
        FAR_Z - (placed.row + part.bottom) * CELL_DEPTH,
    )
}
