package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.panel.PanelReadings
import co.voik.agesandtheart.locomotion.InstrumentPanelBlock
import co.voik.agesandtheart.locomotion.InstrumentPanelBlockEntity
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PanelStance
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.phys.Vec3

class InstrumentPanelRenderState : BlockEntityRenderState() {
    var layout: PanelLayout = PanelLayout.BLANK
    var stance: PanelStance? = null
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
        state.stance = (panel.blockState.block as? InstrumentPanelBlock)?.stanceOf(panel.blockState)
        state.pointedAt = CarControlsView.pointedAtInTheWorld?.takeIf { it.panel == panel.blockPos }?.placed
        state.readings = panel.level?.takeUnless { panel.layout.isBlank }?.let { level ->
            StandingSeen.lineStandingAround(level, panel.blockPos)?.let { line ->
                val time = LinesSeen.clock.timeAt(partialTicks)
                val look = panel.blockState.getValue(InstrumentPanelBlock.FACING).opposite.unitVec3
                PanelReadings.of(line, LinesSeen.networkIn(level), time).shownBy(line.facingOf(panel.layout, look, time))
            }
        }
    }

    override fun submit(state: InstrumentPanelRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val stance = state.stance ?: return
        PanelDrawing.submit(state.layout, stance, state.lightCoords, poseStack, collector, state.pointedAt, state.readings)
    }
}
