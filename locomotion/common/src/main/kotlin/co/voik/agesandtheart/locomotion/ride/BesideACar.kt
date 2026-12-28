package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.body.CarBody
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * Whoever is outside a car of [body], standing as [pose] says at whatever angle, and moves up against it: [width] wide and
 * [height] tall, their feet at [feet] in the world. They are stopped in the car's space, where its blocks are square, standing
 * upright there as whoever is in it does, so that one who walks in through a door fits as they did outside it.
 */
class BesideACar(private val pose: CarPose, body: CarBody, feet: Vec3, width: Double, height: Double, reach: Double) {
    private val box: AABB
    private val sweep: Sweep

    init {
        val at = pose.fromFloorOf(feet)
        val upright = AABB.ofSize(at.add(0.0, height / 2, 0.0), width, height, width)
        val near = body.solidBoxes.indices.filter { body.solidBoxes[it].intersects(upright.inflate(reach)) }
        val isSunkIn = near.any { body.solidBoxes[it].intersects(upright) }
        box = if (isSunkIn) upright.deflate(SUNK_AT_MOST, 0.0, SUNK_AT_MOST) else upright
        sweep = Sweep(near.map(body.solidShapes::get))
    }

    /** How far they get of [movement], in the world: stepping up no more than [stepUp] where they are [isOnGround]. */
    fun allowed(movement: Vec3, stepUp: Double, isOnGround: Boolean): Vec3 {
        var allowed = movement
        for (attempt in 0..<ATTEMPTS) {
            val wanted = pose.turnedBack(allowed)
            val swept = sweep.collide(box, wanted, if (attempt == 0) stepUp else 0.0, isOnGround)
            val stoppedBy = swept.subtract(wanted)
            if (stoppedBy.length() < AS_GOOD_AS_CLEAR) return allowed
            allowed = allowed.add(inTheWorld(stoppedBy))
        }
        return Vec3(0.0, allowed.y, 0.0)
    }

    /** Whether [movement] takes them into none of its blocks, or no further than they were. */
    fun isClear(movement: Vec3): Boolean {
        val wanted = pose.turnedBack(movement)
        return sweep.collide(box, wanted, 0.0, isOnGround = false).distanceTo(wanted) < CLEAR_ENOUGH
    }

    /**
     * What makes up for being [stoppedBy] so much in the car's space: by a wall, only a move aside, and by a floor or a ceiling
     * only one up or down, so that one who falls beside a leaning wall neither climbs it nor is taken for standing on it.
     */
    private fun inTheWorld(stoppedBy: Vec3): Vec3 {
        val along = listOf(Vec3(1.0, 0.0, 0.0) to stoppedBy.x, Vec3(0.0, 1.0, 0.0) to stoppedBy.y, Vec3(0.0, 0.0, 1.0) to stoppedBy.z)
        return along.filter { (_, by) -> by != 0.0 }.fold(Vec3.ZERO) { made, (axis, by) ->
            val facing = pose.turned(axis)
            val isUpAndDown = abs(facing.y) > STEEP
            val moved = if (isUpAndDown) Vec3(0.0, by / facing.y, 0.0) else Vec3(facing.x, 0.0, facing.z).scale(by / facing.horizontalDistanceSqr())
            made.add(moved)
        }
    }

    private companion object {
        /** How far into a car's side its own swaying may have put someone, in blocks, and they still be stopped by it. */
        const val SUNK_AT_MOST = 0.1

        /** How many times a move is made up for: twice does for a car that leans, making up for one side moving it along another. */
        const val ATTEMPTS = 6
        const val AS_GOOD_AS_CLEAR = 1.0e-9
        const val CLEAR_ENOUGH = 1.0e-5

        /** How far up a side of it faces to be a floor or a ceiling rather than a wall: as far up as across. */
        const val STEEP = 0.707
    }
}
