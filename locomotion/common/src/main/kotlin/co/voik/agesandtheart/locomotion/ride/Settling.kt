package co.voik.agesandtheart.locomotion.ride

import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/** Getting a box a little sunk into solid ones clear of them. */
object Settling {
    /** The most it is lifted onto what it is sunk into, and moved sideways out of what it is beside, in blocks. */
    private const val LIFTED_AT_MOST = 0.5
    private const val MOVED_ASIDE_AT_MOST = 0.1

    /**
     * How far to move [box] to be clear of [solid], out of each it is in by the shortest way, up or to a side: a floor it has
     * sunk into is under it, and a wall it only touches is beside it. What it is too deep in for either is left.
     */
    fun outOf(solid: List<AABB>, box: AABB): Vec3 {
        var moved = Vec3.ZERO
        val sunkInto = solid.filter(box::intersects).mapNotNull { shortestWayOut(it, box) }.sortedBy { it.length() }
        for (way in sunkInto) moved = Vec3(furthest(moved.x, way.x), furthest(moved.y, way.y), furthest(moved.z, way.z))
        return moved
    }

    private fun shortestWayOut(solid: AABB, box: AABB): Vec3? {
        val up = Vec3(0.0, solid.maxY - box.minY, 0.0).takeIf { it.y <= LIFTED_AT_MOST }
        val aside = listOf(
            Vec3(solid.maxX - box.minX, 0.0, 0.0), Vec3(solid.minX - box.maxX, 0.0, 0.0),
            Vec3(0.0, 0.0, solid.maxZ - box.minZ), Vec3(0.0, 0.0, solid.minZ - box.maxZ),
        ).filter { it.length() <= MOVED_ASIDE_AT_MOST }
        return (listOfNotNull(up) + aside).minByOrNull { it.length() }
    }

    private fun furthest(one: Double, other: Double): Double = if (abs(other) > abs(one)) other else one
}
