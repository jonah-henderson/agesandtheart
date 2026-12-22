package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.panel.PanelReadings
import co.voik.agesandtheart.locomotion.InstrumentPanelBlock
import co.voik.agesandtheart.locomotion.InstrumentPanelBlockEntity
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

class InstrumentPanelRenderState : BlockEntityRenderState() {
    var layout: PanelLayout = PanelLayout.BLANK
    var facing: Direction = Direction.NORTH
    var pointedAt: PlacedControl? = null
    var readings: PanelReadings? = null
}

/** The controls on a panel's face, standing off it; the panel itself is its block's model. */
class InstrumentPanelRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<InstrumentPanelBlockEntity, InstrumentPanelRenderState> {

    override fun createRenderState() = InstrumentPanelRenderState()

    override fun extractRenderState(
        panel: InstrumentPanelBlockEntity,
        state: InstrumentPanelRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(panel, state, partialTicks, cameraPosition, breakProgress)
        state.layout = panel.layout
        state.facing = panel.blockState.getValue(InstrumentPanelBlock.FACING)
        state.pointedAt = CarControlsView.pointedAtInTheWorld?.takeIf { it.panel == panel.blockPos }?.placed
        state.readings = panel.level?.takeUnless { panel.layout.isBlank }?.let { level ->
            StandingSeen.lineStandingAround(level, panel.blockPos)?.let { line -> PanelReadings.of(line, LinesSeen.networkIn(level), LinesSeen.clock.timeAt(partialTicks)) }
        }
    }

    override fun submit(state: InstrumentPanelRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        if (state.layout.isBlank) return
        poseStack.pushPose()
        poseStack.translate(HALF, 0.0, HALF)
        poseStack.rotateDegrees(Axis.YP, -turnFromNorth(state.facing))
        poseStack.translate(-HALF, 0.0, -HALF)
        PanelDrawing.submit(state.layout, state.lightCoords, poseStack, collector, drawsThePlate = false, pointedAt = state.pointedAt, readings = state.readings)
        poseStack.popPose()
    }

    private companion object {
        const val HALF = 0.5
        const val QUARTER_TURN = 90f

        /** How far [facing] is turned clockwise from north, seen from above, as the blockstate turns the model. */
        fun turnFromNorth(facing: Direction): Float = facing.get2DDataValue().let { (it + 2) % 4 } * QUARTER_TURN
    }
}
