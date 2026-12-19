package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.Mounting
import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil

/**
 * The room a car needs: its box, from the middle of its floor, less a generous allowance all round, so that a tunnel dug to
 * the car's size passes it and a block that cuts well into it does not.
 */
object CarRoom {
    const val HALF_WIDTH = 1.0
    const val HALF_LENGTH = 1.5
    const val HEIGHT = 2.4
    private const val ALLOWANCE = 0.3

    /** How far apart the places along a track a car's room is looked for are, in blocks, and within it the points tried. */
    private const val SAMPLE_LENGTH = 1.0
    private const val POINTS_ACROSS = 5

    /** The eight corners of the room, from the middle of the floor: the floor's four and then the roof's, as `Boxes` lays them. */
    val CORNERS: List<Vec3> = run {
        val across = HALF_WIDTH - ALLOWANCE
        val along = HALF_LENGTH - ALLOWANCE
        listOf(ALLOWANCE, HEIGHT - ALLOWANCE).flatMap { up ->
            listOf(Vec3(-across, up, -along), Vec3(across, up, -along), Vec3(across, up, along), Vec3(-across, up, along))
        }
    }

    /** The points in the room that are tried, from the middle of the floor. */
    private val POINTS: List<Vec3> = run {
        fun spread(from: Double, to: Double) = (0..<POINTS_ACROSS).map { from + (to - from) * it / (POINTS_ACROSS - 1) }
        val first = CORNERS.first()
        val last = CORNERS[6]
        spread(first.x, last.x).flatMap { x -> spread(first.y, last.y).flatMap { y -> spread(first.z, last.z).map { z -> Vec3(x, y, z) } } }
    }

    /**
     * Where a car going along [track], mounted as [mounting], from [from] to [to] first meets a block in its room, and the last
     * place before it that it fits; null where it meets none, its orientation kept as [lock] says, if locked. Blocks where
     * [isLoaded] says no are taken as open.
     */
    fun firstBlocked(
        track: Track,
        mounting: Mounting,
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
            val onTrack = CarPose.of(track, mounting, standing, 0.0)
            val pose = lock?.applyTo(onTrack, standing, 0.0) ?: onTrack
            val isBlocked = POINTS.any { isInsideABlock(pose.placeFromFloor(it), level, isLoaded) }
            if (isBlocked) return Blocked(along, lastClear, pose)
            lastClear = along
        }
        return null
    }

    /** Where a car is first blocked, [distance] along its track and standing as [pose]; and the last place before it that it fits, if any. */
    class Blocked(val distance: Double, val lastClear: Double?, val pose: CarPose)

    private fun isInsideABlock(point: Vec3, level: BlockGetter, isLoaded: (BlockPos) -> Boolean): Boolean {
        val position = BlockPos.containing(point)
        if (!isLoaded(position)) return false
        val shape = level.getBlockState(position).getCollisionShape(level, position)
        if (shape.isEmpty) return false
        val within = point.subtract(Vec3.atLowerCornerOf(position))
        return shape.toAabbs().any { it.contains(within) }
    }
}
