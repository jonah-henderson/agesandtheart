package co.voik.agesandtheart.locomotion.ride

import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import kotlin.math.abs

/** Vanilla's sweep of a box through shapes, axis by axis with a step up, against a car's blocks in its own space alone. */
internal class Sweep(private val shapes: List<VoxelShape>) {

    fun collide(box: AABB, movement: Vec3, stepUp: Double, isOnGround: Boolean): Vec3 {
        val swept = sweep(box, movement)
        val isBlockedSideways = swept.x != movement.x || swept.z != movement.z
        val isOnSomething = isOnGround || (movement.y < 0 && swept.y != movement.y)
        if (stepUp <= 0 || !isBlockedSideways || !isOnSomething) return swept
        val up = Shapes.collide(Direction.Axis.Y, box, shapes, stepUp)
        val raised = box.move(0.0, up, 0.0)
        val across = sweep(raised, Vec3(movement.x, 0.0, movement.z))
        val moved = raised.move(across.x, 0.0, across.z)
        val down = Shapes.collide(Direction.Axis.Y, moved, shapes, -up + minOf(movement.y, 0.0))
        val stepped = Vec3(across.x, up + down, across.z)
        return if (stepped.horizontalDistanceSqr() > swept.horizontalDistanceSqr()) stepped else swept
    }

    private fun sweep(start: AABB, movement: Vec3): Vec3 {
        var box = start
        val y = if (movement.y != 0.0) Shapes.collide(Direction.Axis.Y, box, shapes, movement.y) else 0.0
        if (y != 0.0) box = box.move(0.0, y, 0.0)
        val isZFirst = abs(movement.x) < abs(movement.z)
        var z = movement.z
        if (isZFirst && z != 0.0) {
            z = Shapes.collide(Direction.Axis.Z, box, shapes, z)
            if (z != 0.0) box = box.move(0.0, 0.0, z)
        }
        var x = movement.x
        if (x != 0.0) {
            x = Shapes.collide(Direction.Axis.X, box, shapes, x)
            if (!isZFirst && x != 0.0) box = box.move(x, 0.0, 0.0)
        }
        if (!isZFirst && z != 0.0) z = Shapes.collide(Direction.Axis.Z, box, shapes, z)
        return if (x == movement.x && y == movement.y && z == movement.z) movement else Vec3(x, y, z)
    }
}
