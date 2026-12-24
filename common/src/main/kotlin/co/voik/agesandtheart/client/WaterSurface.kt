package co.voik.agesandtheart.client

import co.voik.ephemeris.client.OffscreenLevelRender
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3

/**
 * Which side of the water a thing is seen from, which says when to draw a blended thing that writes no depth. Without
 * improved transparency, one drawn before the water is painted over by any water behind it, and one drawn after
 * (`DrawnOverWater`) is hidden by any water in front of it.
 */
object WaterSurface {
    /** Whether, in the level being drawn, one of [camera] and [at] is in a fluid and the other out of it. */
    fun isBetween(camera: Vec3, at: Vec3): Boolean {
        val level = OffscreenLevelRender.levelBeingDrawn() ?: return false
        fun isInFluid(position: Vec3) = !level.getFluidState(BlockPos.containing(position)).isEmpty
        return isInFluid(camera) != isInFluid(at)
    }
}
