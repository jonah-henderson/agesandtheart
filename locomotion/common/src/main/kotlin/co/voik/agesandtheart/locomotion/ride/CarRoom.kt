package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.RailSupportBlock
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.track.Track
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * A car's body, how it is held on the track it is on, the way it faces there where it is held beside it, and whether it
 * faces onward along it.
 */
data class CarOnTrack(val body: CarBody, val holding: Holding, val besideFacing: Direction? = null, val facesOnward: Boolean = true)

/**
 * The room a car needs: its own cells, less an allowance in each (`CarBody.roomPoints`), so that a tunnel dug to the car's
 * size passes it and a block that cuts well into it does not.
 */
object CarRoom {
    /**
     * The places between [from] and [to] along [track] a car's room is looked for at, in the order it comes to them: the
     * track's own, so that what is in its way does not depend on where it set off, and [to] itself where the track is square to
     * the world, for a block just before a car that comes to rest there.
     */
    fun placesBetween(track: Track, from: Double, to: Double): List<Double> {
        val between = track.roomPlaces.filter { it in minOf(from, to)..maxOf(from, to) }
        val onTheWay = if (to < from) between.asReversed() else between
        return if (track.isSquareAt(to) && onTheWay.lastOrNull() != to) onTheWay + to else onTheWay
    }

    /**
     * Where [car] going along [track] from [from] to [to] first meets a block in its room, and the last place before it that it
     * fits; null where it meets none, its orientation locked where [lockAlong] says. Blocks where [isLoaded] says no are
     * taken as open; the top and bottom of the world are taken as solid, but for a car past one already, which may come back.
     */
    fun firstBlocked(
        track: Track,
        car: CarOnTrack,
        level: BlockGetter,
        from: Double = 0.0,
        to: Double = track.length,
        isLoaded: (BlockPos) -> Boolean = { true },
        lockAlong: LockAlong? = null,
        probe: BlockProbe = BlockProbe(level, isLoaded),
    ): Blocked? {
        val places = placesBetween(track, from, to)
        var lastClear: Double? = from.takeIf { places.firstOrNull() != from }
        val mayStandOut = standsOutOfTheWorld(car.body, poseAt(track, car, from, lockAlong), level)
        for (along in places) {
            probe.along = along
            val pose = poseAt(track, car, along, lockAlong)
            val isBlocked = car.body.roomPoints.any { point ->
                val placed = pose.placeFromFloor(point)
                outOfTheWorld(placed, level) > mayStandOut || probe.isInsideABlock(placed)
            }
            if (isBlocked) return Blocked(along, lastClear, pose)
            lastClear = along
        }
        return null
    }

    /** How [car] stands held [along] blocks along [track], its orientation locked where [lockAlong] says. */
    fun poseAt(track: Track, car: CarOnTrack, along: Double, lockAlong: LockAlong? = null): CarPose {
        val lock = lockAlong?.lockAt(along)
        val standing = CarState(standingAt = along, facesOnward = lock?.facesOnward ?: car.facesOnward)
        val onTrack = CarPose.of(track, car.holding, standing, 0.0, besideFacing = car.besideFacing)
        return lock?.applyTo(onTrack, standing, 0.0) ?: onTrack
    }

    /** Every block [probe] finds in the room of [body] standing as [pose]. */
    fun blocksInTheWay(body: CarBody, pose: CarPose, probe: BlockProbe): Set<BlockPos> =
        body.roomPoints.map(pose::placeFromFloor).filter(probe::isInsideABlock).mapTo(HashSet()) { BlockPos.containing(it) }

    /** How far past the top or bottom of [level] the furthest of [body]'s room is, standing as [pose]; nothing where it is all inside. */
    fun standsOutOfTheWorld(body: CarBody, pose: CarPose, level: LevelHeightAccessor): Double =
        body.roomPoints.maxOfOrNull { outOfTheWorld(pose.placeFromFloor(it), level) } ?: 0.0

    private fun outOfTheWorld(point: Vec3, level: LevelHeightAccessor): Double =
        maxOf(point.y - (level.maxY + 1), level.minY - point.y, 0.0)

    /** Where a car is first blocked, [distance] along its track and standing as [pose]; and the last place before it that it fits, if any. */
    class Blocked(val distance: Double, val lastClear: Double?, val pose: CarPose)

    /**
     * Looks up blocks for one scan of a car's room, each block once however many points fall in it; and notes each chunk
     * section it looks in, with how far along the track it last did, and whether it met ground not loaded.
     */
    class BlockProbe(private val level: BlockGetter, private val isLoaded: (BlockPos) -> Boolean) {
        private class Looked(val shape: VoxelShape?, val section: SectionMet)

        private val looked = HashMap<Long, Looked>()

        /** How far along the track the scan is now. */
        var along = 0.0

        /** Each section looked in, by [SectionPos.asLong]. */
        val sectionsMet = HashMap<Long, SectionMet>()
        var metUnloaded = false
            private set

        fun isInsideABlock(point: Vec3): Boolean {
            val position = BlockPos.containing(point)
            val seen = looked.getOrPut(position.asLong()) { lookAt(position) }
            seen.section.last = along
            val shape = seen.shape ?: return false
            val within = point.subtract(Vec3.atLowerCornerOf(position))
            return shape.toAabbs().any { it.contains(within) }
        }

        private fun lookAt(position: BlockPos): Looked {
            val section = sectionsMet.getOrPut(SectionPos.asLong(position)) { SectionMet(along, along) }
            if (!isLoaded(position)) {
                metUnloaded = true
                return Looked(null, section)
            }
            return Looked(shapeInTheWay(level, position), section)
        }
    }

    /** How far along the track a scan first and last looked in a section. */
    class SectionMet(val first: Double, var last: Double)

    /** What the block at [position] collides with, if a car minds it: never a rail support, which cars pass over. */
    private fun shapeInTheWay(level: BlockGetter, position: BlockPos): VoxelShape? {
        val state = level.getBlockState(position)
        if (state.block is RailSupportBlock) return null
        return state.getCollisionShape(level, position).takeUnless { it.isEmpty }
    }

    /** Whether [point] is inside what a block in [level] collides with; never where [isLoaded] says no. */
    fun isInsideABlock(point: Vec3, level: BlockGetter, isLoaded: (BlockPos) -> Boolean): Boolean {
        val position = BlockPos.containing(point)
        if (!isLoaded(position)) return false
        val shape = shapeInTheWay(level, position) ?: return false
        val within = point.subtract(Vec3.atLowerCornerOf(position))
        return shape.toAabbs().any { it.contains(within) }
    }
}
