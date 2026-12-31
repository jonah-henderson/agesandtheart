package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.TrackSweep
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceKey
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

/**
 * The blocks in a car's way along all the track it can reach, marked red and seen through the ground, for each car a player
 * asked it of. The track is gone along a little each frame, over and over, so that what is built in the way later is marked
 * too; where it is not loaded, what was marked there is kept, and drawn once back within the render distance. A client's own, kept until it leaves the world.
 */
object TrackObstructions {
    private data class Key(val dimension: ResourceKey<Level>, val lineId: Int)

    private class Marks {
        var body: CarBody? = null
        var ahead: Iterator<CarPose>? = null
        var goesAgainAt = 0L
        var drawnAgainAt = 0L
        val foundThisTime = HashSet<BlockPos>()
        var foundLastTime: Set<BlockPos> = emptySet()
        var faces: List<MarkedBlocks.Face> = emptyList()
    }

    private val marks = HashMap<Key, Marks>()

    fun isMarkedFor(level: Level, lineId: Int): Boolean = Key(level.dimension(), lineId) in marks

    fun mark(level: Level, lineId: Int) {
        marks[Key(level.dimension(), lineId)] = Marks()
    }

    fun unmark(level: Level, lineId: Int) {
        marks.remove(Key(level.dimension(), lineId))
    }

    fun forget() = marks.clear()

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        marks.keys.removeIf { it.dimension == level.dimension() && LinesSeen.line(level, it.lineId) == null }
        for ((key, marked) in marks) {
            if (key.dimension != level.dimension()) continue
            val line = LinesSeen.line(level, key.lineId) ?: continue
            goOn(marked, line, level)
            if (level.gameTime >= marked.drawnAgainAt) {
                marked.faces = MarkedBlocks.facesOf(stillInTheWay(marked, level, camera))
                marked.drawnAgainAt = level.gameTime + DRAWN_AGAIN_EVERY
            }
            MarkedBlocks.submit(marked.faces, IN_THE_WAY, isSeenThroughTheGround = true, poseStack, collector, camera)
        }
    }

    /** Goes on along the track of [line]'s car for as long as a frame allows, or, having been along it all, begins again once it is time. */
    private fun goOn(marked: Marks, line: RailLine, level: Level) {
        val body = CarBodyOf.line(level, line)
        if (body !== marked.body) {
            marked.body = body
            marked.ahead = null
            marked.goesAgainAt = level.gameTime
            marked.foundThisTime.clear()
            marked.foundLastTime = emptySet()
        }
        if (marked.ahead == null && level.gameTime < marked.goesAgainAt) return
        val ahead = marked.ahead ?: TrackSweep.poses(line, body, LinesSeen.networkIn(level), LinesSeen.clock.time).iterator().also { marked.ahead = it }
        val probe = CarRoom.BlockProbe(level, level::isLoaded)
        val stopsAt = System.nanoTime() + NANOS_A_FRAME
        while (System.nanoTime() < stopsAt) {
            if (!ahead.hasNext()) {
                val notLoaded = marked.foundLastTime.filterNot(level::isLoaded)
                marked.foundLastTime = marked.foundThisTime + notLoaded
                marked.foundThisTime.clear()
                marked.ahead = null
                marked.goesAgainAt = level.gameTime + GOES_AGAIN_AFTER
                return
            }
            marked.foundThisTime += CarRoom.blocksInTheWay(body, ahead.next(), probe)
        }
    }

    /** The blocks found within the render distance of [camera] that have not gone since, leaving out those that are cars standing as blocks. */
    private fun stillInTheWay(marked: Marks, level: Level, camera: Vec3): Set<BlockPos> {
        val furthest = SectionPos.sectionToBlockCoord(Minecraft.getInstance().options.effectiveRenderDistance).toDouble()
        fun isWithinTheRenderDistance(position: BlockPos) =
            Mth.lengthSquared(position.x + 0.5 - camera.x, position.z + 0.5 - camera.z) <= furthest * furthest
        val near = (marked.foundLastTime + marked.foundThisTime).filter(::isWithinTheRenderDistance)
        if (near.isEmpty()) return emptySet()
        val ofCars = LinesSeen.linesIn(level).flatMapTo(HashSet()) { blocksOfCar(it, level) }
        fun isStillThere(position: BlockPos) =
            !level.isLoaded(position) || !level.getBlockState(position).getCollisionShape(level, position).isEmpty
        return near.filterTo(HashSet()) { it !in ofCars && isStillThere(it) }
    }

    /** The blocks the car on [line] stands as, if it does. */
    private fun blocksOfCar(line: RailLine, level: Level): List<BlockPos> {
        val body = CarBodyOf.line(level, line)
        if (!StandingSeen.isStanding(level, line, body)) return emptyList()
        val squared = Squared.of(line.poseAt(LinesSeen.clock.time), body) ?: return emptyList()
        return body.blocks.keys.map(squared::worldOf)
    }

    /** How long a frame spends going along a car's track, in nanoseconds. */
    private const val NANOS_A_FRAME = 1_000_000L

    /** How long after going along it all it goes along it again, in ticks. */
    private const val GOES_AGAIN_AFTER = 40L

    /** How often the marks are looked at for blocks that have gone, in ticks. */
    private const val DRAWN_AGAIN_EVERY = 4L

    private val IN_THE_WAY = MarkedBlocks.Shades(upAndDown = 0x48FF5050, northAndSouth = 0x48E03838, eastAndWest = 0x48C02828)
}
