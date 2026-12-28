package co.voik.agesandtheart.locomotion.client

import net.minecraft.world.level.Level
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.body.BodyPanel
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PanelReadings
import co.voik.agesandtheart.locomotion.panel.PanelStance
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.entity.state.CushionRenderState
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.item.DyeColor
import net.minecraft.world.phys.Vec3

/**
 * What is drawn of a car besides its blocks' models: the blocks drawn by renderers of their own, as a chest or a sign's
 * words are, the controls on its panels, and its cushions.
 */
class CarFittings(
    private val byTheirRenderers: List<DrawnByItsRenderer>,
    private val panels: List<DrawnPanel>,
    private val cushions: List<DrawnCushion>,
) {
    /** A block drawn by its own renderer: its corner, and what it draws. */
    class DrawnByItsRenderer(val corner: Vec3, val state: BlockEntityRenderState)

    /** A panel: its block's corner, how its face stands there, what it carries, and what it shows. */
    class DrawnPanel(val corner: Vec3, val stance: PanelStance, val layout: PanelLayout, val pointedAt: PlacedControl?, val light: Int, val readings: PanelReadings)

    /** A cushion: the middle of its bottom, and how it is drawn. */
    class DrawnCushion(val at: Vec3, val state: CushionRenderState)

    /** Draws them all, each [movedBy] from where it was found. */
    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState, movedBy: Vec3 = Vec3.ZERO) {
        fun at(place: Vec3, draw: () -> Unit) {
            val moved = place.add(movedBy)
            poseStack.pushPose()
            poseStack.translate(moved.x, moved.y, moved.z)
            draw()
            poseStack.popPose()
        }
        for (drawn in byTheirRenderers) at(drawn.corner) { DetachedBlockEntities.submit(drawn.state, poseStack, collector, camera) }
        for (panel in panels) at(panel.corner) {
            PanelDrawing.submit(panel.layout, panel.stance, panel.light, poseStack, collector, panel.pointedAt, panel.readings)
        }
        for (cushion in cushions) {
            val renderer = Minecraft.getInstance().entityRenderDispatcher.getRenderer(cushion.state)
            at(cushion.at) { renderer.submit(cushion.state, poseStack, collector, camera) }
        }
    }

    companion object {
        val NONE = CarFittings(emptyList(), emptyList(), emptyList())

        /**
         * Those of a car built of [body], placed from the middle of its floor: its panels carrying what [layoutOf] says and
         * showing what [readingsOf] says, the control [pointedAt] says of each drawn lighter, and each lit as [lightAt] says of its cell. A
         * picture of a car, which stands nowhere, has its blocks stand by the player.
         */
        fun of(
            body: CarBody,
            layoutOf: (BlockPos) -> PanelLayout,
            readingsOf: (BodyPanel) -> PanelReadings,
            level: ClientLevel,
            partialTicks: Float,
            lightAt: (BlockPos) -> Int = { LightCoordsUtil.FULL_BRIGHT },
            worldPositionOf: (BlockPos) -> BlockPos = { byThePlayer() },
            pointedAt: (BlockPos) -> PlacedControl? = { null },
        ) = CarFittings(
            DetachedBlockEntities.of(body, level).mapNotNull { (cell, blockEntity) ->
                DetachedBlockEntities.moveTo(blockEntity, worldPositionOf(cell))
                DetachedBlockEntities.extracted(blockEntity, lightAt(cell), partialTicks)?.let { DrawnByItsRenderer(body.fromFloor(cell), it) }
            },
            body.panels.map { DrawnPanel(body.fromFloor(it.cell), it.stance, layoutOf(it.cell), pointedAt(it.cell), lightAt(it.cell), readingsOf(it)) },
            body.cushions.map { DrawnCushion(it.at.subtract(body.floorMiddle), drawnAs(it.facing, it.color, lightAt(BlockPos.containing(it.at)))) },
        )

        private fun byThePlayer(): BlockPos = Minecraft.getInstance().player?.blockPosition() ?: BlockPos.ZERO

        /** Those of the car on [line], built of [body], as they are now, all lit fully. */
        fun ofLine(line: RailLine, body: CarBody, level: Level): CarFittings {
            if (level !is ClientLevel) return NONE
            val partialTicks = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(true)
            return of(body, line::panelAt, readingsOn(line, level, partialTicks), level, partialTicks)
        }

        /** What each panel of the car on [line] shows now. */
        fun readingsOn(line: RailLine, level: ClientLevel, partialTicks: Float): (BodyPanel) -> PanelReadings {
            val time = LinesSeen.clock.timeAt(partialTicks)
            val readings = PanelReadings.of(line, LinesSeen.networkIn(level), time)
            return { panel -> if (readings.throttleShare == 0.0) readings else readings.shownBy(line.facingOf(panel, time)) }
        }

        /** Those of the car that [blocks] are, standing in [level], placed where they are in the world. */
        fun standing(blocks: Set<BlockPos>, level: ClientLevel, partialTicks: Float): CarFittings {
            val byTheirRenderers = blocks.mapNotNull { position ->
                val there = level.getBlockEntity(position)
                val blockEntity = if (there is TrackAnchorBlockEntity) DetachedBlockEntities.carriedBy(there, level) else there
                blockEntity?.let { DetachedBlockEntities.extracted(it, LightCoordsUtil.FULL_BRIGHT, partialTicks) }
                    ?.let { DrawnByItsRenderer(Vec3.atLowerCornerOf(position), it) }
            }
            val cushions = CarsAsBlocks.cushionsOn(blocks, level).map { cushion ->
                DrawnCushion(cushion.position(), drawnAs(Direction.fromYRot(cushion.yRot.toDouble()), cushion.color, LightCoordsUtil.FULL_BRIGHT))
            }
            return CarFittings(byTheirRenderers, panels = emptyList(), cushions)
        }

        private fun drawnAs(facing: Direction, color: DyeColor, light: Int) = CushionRenderState().apply {
            entityType = EntityTypes.CUSHION
            direction = facing
            texture = Identifier.withDefaultNamespace("textures/entity/cushion/${color.getName()}_cushion.png")
            lightCoords = light
        }
    }
}
