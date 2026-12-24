package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.panel.PanelReadings
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.ride.CarPose
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.MovingBlockRenderState
import net.minecraft.util.LightCoordsUtil
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.world.level.CardinalLighting
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf

class RailCarRenderState : EntityRenderState() {
    var turned: Quaternionf? = null
    var cells: List<RailCarRenderer.Drawn> = emptyList()
    var fittings: CarFittings = CarFittings.NONE
}

/**
 * A car as the blocks its body is built of, the cushions on them and the controls on its panels, each cell submitted as a moving block that sees the rest of the body about it,
 * so faces between blocks are not drawn and shade as they would in the world; lit as the body would be standing where it is
 * now ([CarLight]), and each face shaded by where it points in the world now. A car whose body has not arrived is drawn as
 * the debug car.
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
        val standing = CarInTheWorld(body, Vec3(state.x, state.y, state.z), turned)
        val lit = CarLit(standing, CarLight.of(entity, standing, level), level)
        state.cells = cellsOf(lit, standing.shades(level.cardinalLighting()))
        val isRiddenHere = Minecraft.getInstance().player?.let { it.vehicle === entity || CarFrame.carOf(it) === entity } == true
        val aimed = CarControlsView.pointedAt.takeIf { isRiddenHere }
        val readings = PanelReadings.of(line, LinesSeen.networkIn(level), LinesSeen.clock.timeAt(partialTicks))
        fun pointedAtOn(panel: BlockPos) = aimed?.takeIf { it.cell == panel }?.let { line.panelAt(panel).at(it.press.column, it.press.row) }
        state.fittings = CarFittings.of(body, line::panelAt, readings, level, partialTicks, lit::lightCoordsAt, standing::worldPositionOf, ::pointedAtOn)
    }

    private fun drawsNothing(state: RailCarRenderState) {
        state.cells = emptyList()
        state.fittings = CarFittings.NONE
    }

    /**
     * Every cell of [body] anything can see, each a block state of its own: `submitMovingBlock` keeps it by reference until
     * the frame is drawn, so none can be shared or kept.
     */
    private fun cellsOf(lit: CarLit, shades: CardinalLighting): List<Drawn> {
        val body = lit.standing.body
        val biome = lit.level.getBiome(BlockPos.containing(lit.standing.floorAt))
        return body.seen.map { cell ->
            val drawn = CellView(lit)
            drawn.blockPos = cell
            drawn.randomSeedPos = cell
            drawn.blockState = body.blocks.getValue(cell)
            drawn.biome = biome
            drawn.cardinalLighting = shades
            Drawn(body.fromFloor(cell), drawn)
        }
    }

    private fun between(before: CarPose, now: CarPose, partialTicks: Float): Quaternionf = CarInTheWorld.turnedBetween(before, now, partialTicks)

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
        state.fittings.submit(poseStack, collector, camera)
        poseStack.popPose()
        super.submit(state, poseStack, collector, camera)
    }

    /** One cell of a body: where its corner is from the middle of the floor, and the block drawn there. */
    class Drawn(val fromFloor: Vec3, val block: MovingBlockRenderState)

    /** A body standing in the world and lit as it stands: by its own light within its grid, and the world's beyond. */
    private class CarLit(val standing: CarInTheWorld, val light: CarLight, val level: ClientLevel) {
        private val lowest = standing.body.blocks.keys.minOf { it.y }
        private val highest = standing.body.blocks.keys.maxOf { it.y }

        val minY: Int get() = lowest - 1
        val height: Int get() = highest - lowest + 3

        fun brightness(layer: LightLayer, cell: BlockPos): Int = light.brightness(layer, cell) ?: level.getBrightness(layer, standing.worldPositionOf(cell))

        fun lightCoordsAt(cell: BlockPos): Int = LightCoordsUtil.pack(brightness(LightLayer.BLOCK, cell), brightness(LightLayer.SKY, cell))
    }

    /**
     * A cell that sees the rest of its body as its neighbours, so vanilla culls the faces between them and shades them
     * together; and that takes its light from the car's, as the body would be lit standing where it is. It has no light
     * engine: its position is its cell, and the level's light there is some other block's.
     */
    private class CellView(val lit: CarLit) : MovingBlockRenderState() {
        override fun getBlockState(pos: BlockPos): BlockState = lit.standing.body.blocks[pos] ?: Blocks.AIR.defaultBlockState()

        override fun getMinY(): Int = lit.minY

        override fun getHeight(): Int = lit.height

        override fun getBrightness(layer: LightLayer, pos: BlockPos): Int = lit.brightness(layer, pos)
    }

    private companion object {
        /** Nothing here is outlined; 26.2 asks every submitted block to say so. */
        const val NO_OUTLINE = 0
    }
}
