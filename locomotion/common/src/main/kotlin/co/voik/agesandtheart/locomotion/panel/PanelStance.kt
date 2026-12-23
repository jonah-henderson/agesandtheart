package co.voik.agesandtheart.locomotion.panel

import net.minecraft.core.Direction
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4d
import org.joml.Matrix4dc
import org.joml.Vector3d

/**
 * How a panel's face leans in its block: [tiltedDegrees] about the axis from its user's left to their right at [pivotY] and
 * [pivotZ], its far edge lifted, once it is [lowered] from where [PanelFace] has it. All in blocks.
 */
enum class PanelLean(val tiltedDegrees: Double, val pivotY: Double, val pivotZ: Double, val lowered: Double) {
    /** The slanted panel's, as its model has it. */
    SLANTED(22.5, 4.0 / 16, 8.0 / 16, 0.0),

    /** The flat panel's against a floor, a wall and a ceiling, turned about its block's middle from lying on the floor. */
    ON_A_FLOOR(0.0, 0.5, 0.5, PanelFace.TOP - PanelFace.FLAT_THICKNESS),
    ON_A_WALL(90.0, 0.5, 0.5, PanelFace.TOP - PanelFace.FLAT_THICKNESS),
    ON_A_CEILING(180.0, 0.5, 0.5, PanelFace.TOP - PanelFace.FLAT_THICKNESS),
    ;

    companion object {
        fun against(face: AttachFace): PanelLean = when (face) {
            AttachFace.FLOOR -> ON_A_FLOOR
            AttachFace.WALL -> ON_A_WALL
            AttachFace.CEILING -> ON_A_CEILING
        }
    }
}

/**
 * How a panel's face stands in its block: leaning as [lean] has it, its user on the side [facing] says. A floor's or a
 * ceiling's reads the right way up to that user looking down or up at it, and a wall's is the right way up.
 */
data class PanelStance(val facing: Direction, val lean: PanelLean) {

    /** Takes a point on the face, as [PanelFace] has it, to where it is in the block, from its corner. */
    val toTheBlock: Matrix4dc by lazy {
        Matrix4d()
            .translate(HALF, 0.0, HALF).rotateY(-Math.toRadians(turnFromNorth)).translate(-HALF, 0.0, -HALF)
            .translate(0.0, lean.pivotY, lean.pivotZ).rotateX(-Math.toRadians(lean.tiltedDegrees)).translate(0.0, -lean.pivotY, -lean.pivotZ)
            .translate(0.0, -lean.lowered, 0.0)
    }

    private val toTheFace: Matrix4dc by lazy { toTheBlock.invertAffine(Matrix4d()) }

    /** How far it is turned clockwise from north, seen from above, as its blockstate turns its model. */
    private val turnFromNorth: Double get() = ((facing.get2DDataValue() + 2) % 4) * QUARTER_TURN

    /** [within] the panel's block, from its corner, where [PanelFace] has it. */
    fun onTheFace(within: Vec3): Vec3 = within.through(toTheFace)

    /** [box] on the face, or of the plate it is the top of, where it is in the block. */
    fun inTheBlock(box: AABB): AABB =
        AABB(Vec3(box.minX, box.minY, box.minZ).through(toTheBlock), Vec3(box.maxX, box.maxY, box.maxZ).through(toTheBlock))

    private fun Vec3.through(matrix: Matrix4dc): Vec3 = matrix.transformPosition(Vector3d(x, y, z)).let { Vec3(it.x, it.y, it.z) }

    private companion object {
        const val HALF = 0.5
        const val QUARTER_TURN = 90.0
    }
}
