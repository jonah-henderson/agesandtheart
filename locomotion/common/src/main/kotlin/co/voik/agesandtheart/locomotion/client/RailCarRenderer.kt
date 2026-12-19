package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.panel.CarPanel
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import co.voik.agesandtheart.locomotion.ride.CarPose
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.MovingBlockRenderState
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Quaternionf
import org.joml.Vector3f

class RailCarRenderState : EntityRenderState() {
    var turned: Quaternionf? = null
    var cells: List<RailCarRenderer.Drawn> = emptyList()
    var panel: PanelLayout = PanelLayout.BLANK
    var pointedAt: PlacedControl? = null
}

/**
 * A car as the blocks its body is built of, each cell submitted as a moving block that sees the rest of the body about it,
 * so faces between blocks are not drawn and shade as they would in the world; lit by the world where each cell is now. A
 * car whose body has not arrived is drawn as the debug car.
 *
 * The car is drawn between its last two ticks exactly as its riders' eyes are, so the cabin is still about them.
 */
class RailCarRenderer(context: EntityRendererProvider.Context) : EntityRenderer<RailCar, RailCarRenderState>(context) {

    override fun createRenderState() = RailCarRenderState()

    override fun affectedByCulling(car: RailCar): Boolean = false

    override fun extractRenderState(entity: RailCar, state: RailCarRenderState, partialTicks: Float) {
        super.extractRenderState(entity, state, partialTicks)
        val now = entity.pose
        val before = entity.poseBefore
        val turned = if (now != null && before != null) between(before, now, partialTicks) else null
        state.turned = turned
        val level = entity.level() as? ClientLevel
        val line = LinesSeen.line(entity.level(), entity.lineId)
        state.cells = if (turned != null && level != null && line != null) {
            cellsOf(bodyOf(line, level), Vec3(state.x, state.y, state.z), turned, level)
        } else {
            emptyList()
        }
        state.panel = line?.panel ?: PanelLayout.BLANK
        val isRiddenHere = Minecraft.getInstance().player?.vehicle === entity
        val press = CarControlsView.pointedAt.takeIf { isRiddenHere }
        state.pointedAt = press?.let { state.panel.at(it.column, it.row) }
    }

    private fun bodyOf(line: RailLine, level: ClientLevel): CarBody =
        line.body?.let { BodiesSeen.body(level, it.id) } ?: CarBody.debug(line.mountings)

    /**
     * Every cell of [body] anything can see, each a block state of its own: `submitMovingBlock` keeps it by reference until
     * the frame is drawn, so none can be shared or kept.
     */
    private fun cellsOf(body: CarBody, floorAt: Vec3, turned: Quaternionf, level: ClientLevel): List<Drawn> {
        val world = CarInTheWorld(body, floorAt, turned, level)
        val biome = level.getBiome(BlockPos.containing(floorAt))
        return body.seen.map { cell ->
            val drawn = CellView(world)
            drawn.blockPos = cell
            drawn.randomSeedPos = cell
            drawn.blockState = body.blocks.getValue(cell)
            drawn.biome = biome
            drawn.cardinalLighting = level.cardinalLighting()
            drawn.lightEngine = level.lightEngine
            Drawn(body.fromFloor(cell), drawn)
        }
    }

    private fun between(before: CarPose, now: CarPose, partialTicks: Float): Quaternionf =
        Quaternionf(Quaterniond(before.turned).slerp(now.turned, partialTicks.toDouble()))

    override fun submit(state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val turned = state.turned ?: return
        poseStack.pushPose()
        // Its floor is where the entity is, and it turns about where it is held.
        poseStack.rotate(turned)
        for (drawn in state.cells) {
            poseStack.pushPose()
            poseStack.translate(drawn.fromFloor.x, drawn.fromFloor.y, drawn.fromFloor.z)
            collector.submitMovingBlock(poseStack, drawn.block, NO_OUTLINE)
            poseStack.popPose()
        }
        submitPanel(state, poseStack, collector)
        poseStack.popPose()
        super.submit(state, poseStack, collector, camera)
    }

    /** The panel before the first seat, turned to face it, the control a rider points at drawn lighter. */
    private fun submitPanel(state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector) {
        poseStack.pushPose()
        val corner = CarPanel.CORNER
        poseStack.translate(corner.x + HALF_A_BLOCK, corner.y, corner.z + HALF_A_BLOCK)
        poseStack.rotateDegrees(Axis.YP, HALF_TURN)
        poseStack.translate(-HALF_A_BLOCK, 0.0, -HALF_A_BLOCK)
        PanelDrawing.submit(state.panel, state.lightCoords, poseStack, collector, drawsThePlate = true, pointedAt = state.pointedAt)
        poseStack.popPose()
    }

    /** One cell of a body: where its corner is from the middle of the floor, and the block drawn there. */
    class Drawn(val fromFloor: Vec3, val block: MovingBlockRenderState)

    /** A body standing in the world, its floor at [floorAt] and [turned] about it, to light its cells by where they are. */
    private class CarInTheWorld(val body: CarBody, val floorAt: Vec3, val turned: Quaternionf, val level: ClientLevel) {
        private val lowest = body.blocks.keys.minOf { it.y }
        private val highest = body.blocks.keys.maxOf { it.y }

        val minY: Int get() = lowest - 1
        val height: Int get() = highest - lowest + 3

        /** Where in the world the middle of [cell] is. */
        fun worldPositionOf(cell: BlockPos): BlockPos {
            val within = body.fromFloor(cell).add(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK)
            val offset = turned.transform(Vector3f(within.x.toFloat(), within.y.toFloat(), within.z.toFloat()))
            return BlockPos.containing(floorAt.x + offset.x, floorAt.y + offset.y, floorAt.z + offset.z)
        }
    }

    /**
     * A cell that sees the rest of its body as its neighbours, so vanilla culls the faces between them and shades them
     * together; and that takes its light from where it is in the world rather than from its place in the body.
     */
    private class CellView(val world: CarInTheWorld) : MovingBlockRenderState() {
        override fun getBlockState(pos: BlockPos): BlockState = world.body.blocks[pos] ?: Blocks.AIR.defaultBlockState()

        override fun getMinY(): Int = world.minY

        override fun getHeight(): Int = world.height

        override fun getBrightness(layer: LightLayer, pos: BlockPos): Int = world.level.getBrightness(layer, world.worldPositionOf(pos))
    }

    private companion object {
        /** Nothing here is outlined; 26.2 asks every submitted block to say so. */
        const val NO_OUTLINE = 0
        const val HALF_A_BLOCK = 0.5
        const val HALF_TURN = 180f
    }
}
