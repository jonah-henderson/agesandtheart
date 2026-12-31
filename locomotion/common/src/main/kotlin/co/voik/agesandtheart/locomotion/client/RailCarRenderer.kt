package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.HidesFacesBetween
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.BogeyPart
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.WheelStance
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
        val clock = LinesSeen.clock
        val wheelsBefore = line.wheelsAt(body, before ?: return, clock.before)
        val wheels = line.wheelsAt(body, now ?: return, clock.time).mapValues { (cell, stance) -> wheelsBefore[cell]?.toward(stance, partialTicks.toDouble()) ?: stance }
        state.cells = cellsOf(lit, level.cardinalLighting(), wheels)
        val isRiddenHere = Minecraft.getInstance().player?.let { it.vehicle === entity || CarFrame.carOf(it) === entity } == true
        val aimed = CarControlsView.pointedAt.takeIf { isRiddenHere }
        fun pointedAtOn(panel: BlockPos) = aimed?.takeIf { it.cell == panel }?.let { line.panelAt(panel).at(it.press.column, it.press.row) }
        state.fittings = CarFittings.of(body, line::panelAt, CarFittings.readingsOn(line, level, partialTicks), level, partialTicks, lit::lightCoordsAt, standing::worldPositionOf, ::pointedAtOn)
    }

    private fun drawsNothing(state: RailCarRenderState) {
        state.cells = emptyList()
        state.fittings = CarFittings.NONE
    }

    /**
     * Every cell of [body] anything can see, each a block state of its own: `submitMovingBlock` keeps it by reference until
     * the frame is drawn, so none can be shared or kept. A bogey among [wheels] is drawn as its plate and, apart, its wheels as
     * they stand.
     */
    private fun cellsOf(lit: CarLit, world: CardinalLighting, wheels: Map<BlockPos, WheelStance>): List<Drawn> {
        val body = lit.standing.body
        val biome = lit.level.getBiome(BlockPos.containing(lit.standing.floorAt))
        val shades = lit.standing.shades(world)
        fun viewOf(cell: BlockPos, blockState: BlockState, shadedAs: CardinalLighting, isTurnedApart: Boolean = false) = (if (isTurnedApart) CellView(lit) else FixedCellView(lit)).also { drawn ->
            drawn.blockPos = cell
            drawn.randomSeedPos = cell
            drawn.blockState = blockState
            drawn.biome = biome
            drawn.cardinalLighting = shadedAs
        }
        return body.seen.flatMap { cell ->
            val blockState = body.blocks.getValue(cell)
            val corner = body.fromFloor(cell)
            val stance = wheels[cell] ?: return@flatMap listOf(Drawn(corner, viewOf(cell, blockState, shades)))
            val turned = Quaternionf(stance.turned)
            val wheelShades = lit.standing.turnedBy(turned).shades(world)
            listOf(
                Drawn(corner, viewOf(cell, blockState.setValue(BogeyBlock.PART, BogeyPart.PLATE), shades)),
                Drawn(corner, viewOf(cell, blockState.setValue(BogeyBlock.PART, BogeyPart.WHEELS), wheelShades, isTurnedApart = true), Turned(body.bogeyMiddle(cell), turned, stance.shifted)),
            )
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
            drawn.turned?.let { apart ->
                poseStack.translate(apart.about.x + apart.shifted.x, apart.about.y + apart.shifted.y, apart.about.z + apart.shifted.z)
                poseStack.rotate(apart.turned)
                poseStack.translate(-apart.about.x, -apart.about.y, -apart.about.z)
            }
            poseStack.translate(drawn.fromFloor.x, drawn.fromFloor.y, drawn.fromFloor.z)
            collector.submitMovingBlock(poseStack, drawn.block, NO_OUTLINE)
            poseStack.popPose()
        }
        state.fittings.submit(poseStack, collector, camera)
        poseStack.popPose()
        super.submit(state, poseStack, collector, camera)
    }

    /** One cell of a body: where its corner is from the middle of the floor, the block drawn there, and how it is [turned] apart from the car, if it is. */
    class Drawn(val fromFloor: Vec3, val block: MovingBlockRenderState, val turned: Turned? = null)

    /** Turned as [turned] says [about] a point, from the middle of the floor, and [shifted] from there. */
    class Turned(val about: Vec3, val turned: Quaternionf, val shifted: Vec3)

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
     * A cell that sees the rest of its body as its neighbours, so vanilla shades them together; and that takes its light from the car's, as the body would be lit standing where it is. It has no light
     * engine: its position is its cell, and the level's light there is some other block's.
     */
    private open class CellView(val lit: CarLit) : MovingBlockRenderState() {
        override fun getBlockState(pos: BlockPos): BlockState = lit.standing.body.blocks[pos] ?: Blocks.AIR.defaultBlockState()

        override fun getMinY(): Int = lit.minY

        override fun getHeight(): Int = lit.height

        override fun getBrightness(layer: LightLayer, pos: BlockPos): Int = lit.brightness(layer, pos)
    }

    /** A cell that stays put among its neighbours, so faces between them are left out. */
    private class FixedCellView(lit: CarLit) : CellView(lit), HidesFacesBetween

    private companion object {
        /** Nothing here is outlined; 26.2 asks every submitted block to say so. */
        const val NO_OUTLINE = 0
    }
}
