package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.panel.CarPanels
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.ride.CarPose
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.MovingBlockRenderState
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.util.LightCoordsUtil
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.CushionRenderState
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.resources.Identifier
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.EntityTypes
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
    var panels: List<RailCarRenderer.DrawnPanel> = emptyList()
    var cushions: List<RailCarRenderer.DrawnCushion> = emptyList()
    var byTheirRenderers: List<RailCarRenderer.DrawnByItsRenderer> = emptyList()
}

/**
 * A car as the blocks its body is built of, the cushions on them and the controls on its panels, each cell submitted as a moving block that sees the rest of the body about it,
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
        if (turned == null || level == null || line == null) {
            drawsNothing(state)
            return
        }
        val body = CarBodyOf.line(level, line)
        if (StandingSeen.isHandedOver(level, line, body)) {
            drawsNothing(state)
            return
        }
        state.cells = cellsOf(body, Vec3(state.x, state.y, state.z), turned, level)
        val world = CarInTheWorld(body, Vec3(state.x, state.y, state.z), turned, level)
        state.byTheirRenderers = DetachedBlockEntities.of(body, level).mapNotNull { (cell, blockEntity) ->
            val light = LightCoordsUtil.getLightCoords(level, world.worldPositionOf(cell))
            DetachedBlockEntities.extracted(blockEntity, light, partialTicks)?.let { DrawnByItsRenderer(body.fromFloor(cell), it) }
        }
        val isRiddenHere = Minecraft.getInstance().player?.let { it.vehicle === entity || CarFrame.carOf(it) === entity } == true
        val aimed = CarControlsView.pointedAt.takeIf { isRiddenHere }
        state.panels = body.panels.map { panel ->
            val layout = line.panelAt(panel.cell)
            val pointedAt = aimed?.takeIf { it.cell == panel.cell }?.let { layout.at(it.press.column, it.press.row) }
            DrawnPanel(body.fromFloor(panel.cell), CarPanels.turnFromNorth(panel.facing).toFloat(), layout, pointedAt)
        }
        state.cushions = body.cushions.map { cushion ->
            val drawn = CushionRenderState()
            drawn.entityType = EntityTypes.CUSHION
            drawn.direction = cushion.facing
            drawn.texture = Identifier.withDefaultNamespace("textures/entity/cushion/${cushion.color.getName()}_cushion.png")
            drawn.lightCoords = state.lightCoords
            DrawnCushion(cushion.at.subtract(body.floorMiddle), drawn)
        }
    }

    private fun drawsNothing(state: RailCarRenderState) {
        state.cells = emptyList()
        state.panels = emptyList()
        state.cushions = emptyList()
        state.byTheirRenderers = emptyList()
    }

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
        for (drawn in state.byTheirRenderers) {
            poseStack.pushPose()
            poseStack.translate(drawn.fromFloor.x, drawn.fromFloor.y, drawn.fromFloor.z)
            DetachedBlockEntities.submit(drawn.state, poseStack, collector, camera)
            poseStack.popPose()
        }
        state.panels.forEach { submitPanel(it, state.lightCoords, poseStack, collector) }
        state.cushions.forEach { submitCushion(it, poseStack, collector, camera) }
        poseStack.popPose()
        super.submit(state, poseStack, collector, camera)
    }

    /** The controls on a panel's face, turned as its block is, the one a rider points at drawn lighter; its block draws the panel. */
    private fun submitPanel(panel: DrawnPanel, light: Int, poseStack: PoseStack, collector: SubmitNodeCollector) {
        if (panel.layout.isBlank) return
        poseStack.pushPose()
        poseStack.translate(panel.corner.x + HALF_A_BLOCK, panel.corner.y, panel.corner.z + HALF_A_BLOCK)
        poseStack.rotateDegrees(Axis.YP, -panel.turnFromNorth)
        poseStack.translate(-HALF_A_BLOCK, 0.0, -HALF_A_BLOCK)
        PanelDrawing.submit(panel.layout, light, poseStack, collector, drawsThePlate = false, pointedAt = panel.pointedAt)
        poseStack.popPose()
    }

    /** A cushion, drawn by vanilla's own renderer where it rests. */
    private fun submitCushion(cushion: DrawnCushion, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val renderer = Minecraft.getInstance().entityRenderDispatcher.getRenderer(cushion.state)
        if (renderer != null) {
            poseStack.pushPose()
            poseStack.translate(cushion.fromFloor.x, cushion.fromFloor.y, cushion.fromFloor.z)
            renderer.submit(cushion.state, poseStack, collector, camera)
            poseStack.popPose()
        }
    }

    /** One cell of a body: where its corner is from the middle of the floor, and the block drawn there. */
    class Drawn(val fromFloor: Vec3, val block: MovingBlockRenderState)

    /** A cell of a body whose block is drawn by its own renderer too: its corner from the middle of the floor, and what it draws. */
    class DrawnByItsRenderer(val fromFloor: Vec3, val state: BlockEntityRenderState)

    /** A panel on a body: its block's corner from the middle of the floor, how its block is turned, and what it carries. */
    class DrawnPanel(val corner: Vec3, val turnFromNorth: Float, val layout: PanelLayout, val pointedAt: PlacedControl?)

    /** A cushion on a body: the middle of its bottom from the middle of the floor, and how it is drawn. */
    class DrawnCushion(val fromFloor: Vec3, val state: CushionRenderState)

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
    }
}
