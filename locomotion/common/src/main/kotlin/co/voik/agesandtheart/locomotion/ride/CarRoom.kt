package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.track.Track
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil

/** A car's body, how it is held on the track it is on, and the way it faces there where it is held beside it. */
data class CarOnTrack(val body: CarBody, val holding: Holding, val besideFacing: Direction? = null)

/**
 * The room a car needs: its own cells, less an allowance in each (`CarBody.roomPoints`), so that a tunnel dug to the car's
 * size passes it and a block that cuts well into it does not.
 */
object CarRoom {
    /** How far apart the places along a track a car's room is looked for are, in blocks. */
    private const val SAMPLE_LENGTH = 1.0

    /**
     * Where [car] going along [track] from [from] to [to] first meets a block in its room, and the last place before it that it
     * fits; null where it meets none, its orientation kept as [lock] says, if locked. Blocks where [isLoaded] says no are
     * taken as open.
     */
    fun firstBlocked(
        track: Track,
        car: CarOnTrack,
        level: BlockGetter,
        from: Double = 0.0,
        to: Double = track.length,
        isLoaded: (BlockPos) -> Boolean = { true },
        lock: Lock? = null,
    ): Blocked? {
        val samples = ceil(abs(to - from) / SAMPLE_LENGTH).toInt().coerceAtLeast(1)
        var lastClear: Double? = null
        for (sample in 0..samples) {
            val along = from + (to - from) * sample / samples
            val standing = CarState(standingAt = along, facesOnward = lock?.facesOnward ?: true)
            val onTrack = CarPose.of(track, car.holding, standing, 0.0, besideFacing = car.besideFacing)
            val pose = lock?.applyTo(onTrack, standing, 0.0) ?: onTrack
            val isBlocked = car.body.roomPoints.any { isInsideABlock(pose.placeFromFloor(it), level, isLoaded) }
            if (isBlocked) return Blocked(along, lastClear, pose)
            lastClear = along
        }
        return null
    }

    /** Where a car is first blocked, [distance] along its track and standing as [pose]; and the last place before it that it fits, if any. */
    class Blocked(val distance: Double, val lastClear: Double?, val pose: CarPose)

    /** Whether [point] is inside what a block in [level] collides with; never where [isLoaded] says no. */
    fun isInsideABlock(point: Vec3, level: BlockGetter, isLoaded: (BlockPos) -> Boolean): Boolean {
        val position = BlockPos.containing(point)
        if (!isLoaded(position)) return false
        val shape = level.getBlockState(position).getCollisionShape(level, position)
        if (shape.isEmpty) return false
        val within = point.subtract(Vec3.atLowerCornerOf(position))
        return shape.toAabbs().any { it.contains(within) }
    }
}
