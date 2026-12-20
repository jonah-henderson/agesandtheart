package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.CarDetectedPayload
import co.voik.agesandtheart.locomotion.CarProblem
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceKey
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * What a dock's screen asked about making a car there, a client's own: the car detected, drawn green with what is wrong drawn
 * red, until it is made or detected again; and the docks whose buildable area is shown.
 */
object CarDetections {
    private data class Key(val dimension: ResourceKey<Level>, val dock: BlockPos)

    /** A car detected at a dock: its [blocks], what is wrong with it, the [stamp] making it names, and whether making found it changed. */
    class Detected(val blocks: Set<BlockPos>, val problems: List<CarProblem>, val stamp: Int, val isAfterMaking: Boolean) {
        val mayBeMade: Boolean get() = problems.isEmpty() && blocks.isNotEmpty()
    }

    private val detected = mutableMapOf<Key, Detected>()
    private val areasShown = mutableSetOf<Key>()

    fun at(level: Level, dock: BlockPos): Detected? = detected[Key(level.dimension(), dock)]

    fun showsAreaAt(level: Level, dock: BlockPos): Boolean = Key(level.dimension(), dock) in areasShown

    fun showArea(level: Level, dock: BlockPos, isShown: Boolean) {
        val key = Key(level.dimension(), dock)
        if (isShown) areasShown += key else areasShown -= key
    }

    /** What the server said of the car at a dock; where it was made, the detection let go and its screen closed. */
    fun received(payload: CarDetectedPayload) {
        val minecraft = Minecraft.getInstance()
        val level = minecraft.level ?: return
        val key = Key(level.dimension(), payload.dock)
        val wasMade = payload.afterMaking && payload.blocks.isEmpty() && payload.problems.isEmpty()
        if (wasMade) {
            detected -= key
            (minecraft.gui.screen() as? DockScreen)?.takeIf { it.dock == payload.dock }?.onClose()
            return
        }
        detected[key] = Detected(payload.blocks.toSet(), payload.problems, payload.stamp, payload.afterMaking)
        (minecraft.gui.screen() as? DockScreen)?.takeIf { it.dock == payload.dock }?.refresh()
    }

    fun forget() {
        detected.clear()
        areasShown.clear()
    }

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        val shown = detected.filterKeys { it.dimension == level.dimension() && it.dock.distToCenterSqr(camera) < SHOWN_WITHIN * SHOWN_WITHIN }
        if (shown.isEmpty()) return
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(TrackLook.GHOST)) { pose, buffer ->
            for (detection in shown.values) {
                val wrong = detection.problems.mapNotNull { it.at.orElse(null) }.toSet()
                for (position in detection.blocks) {
                    val colour = if (position in wrong) WRONG else CAR
                    for (side in Direction.entries) {
                        if (position.relative(side) in detection.blocks) continue
                        Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, faceOf(position, side).move(camera.reverse()), colour)
                    }
                }
                for (position in wrong - detection.blocks) {
                    Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, AABB(position).inflate(OUTSET).move(camera.reverse()), WRONG)
                }
            }
        }
    }

    /** A thin slab just outside [side] of the block at [position]. */
    private fun faceOf(position: BlockPos, side: Direction): AABB {
        val block = AABB(position).inflate(OUTSET)
        val axis = side.axis
        val isOnTheFarSide = side.axisDirection == Direction.AxisDirection.POSITIVE
        val low = if (isOnTheFarSide) block.max(axis) - FACE_THICKNESS else block.min(axis)
        val high = if (isOnTheFarSide) block.max(axis) else block.min(axis) + FACE_THICKNESS
        return when (axis) {
            Direction.Axis.X -> AABB(low, block.minY, block.minZ, high, block.maxY, block.maxZ)
            Direction.Axis.Y -> AABB(block.minX, low, block.minZ, block.maxX, high, block.maxZ)
            Direction.Axis.Z -> AABB(block.minX, block.minY, low, block.maxX, block.maxY, high)
        }
    }

    private const val CAR = 0x6040FF60
    private const val WRONG = 0x90FF4040.toInt()
    private const val OUTSET = 0.01
    private const val FACE_THICKNESS = 0.02
    private const val SHOWN_WITHIN = 160.0
}
