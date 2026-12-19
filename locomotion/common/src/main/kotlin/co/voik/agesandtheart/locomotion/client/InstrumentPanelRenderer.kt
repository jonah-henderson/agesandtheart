package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.InstrumentPanelBlock
import co.voik.agesandtheart.locomotion.InstrumentPanelBlockEntity
import co.voik.agesandtheart.locomotion.panel.PanelFace
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.Direction
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.phys.Vec3

class InstrumentPanelRenderState : BlockEntityRenderState() {
    var layout: PanelLayout = PanelLayout.BLANK
    var facing: Direction = Direction.NORTH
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
    }

    override fun submit(state: InstrumentPanelRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        if (state.layout.isBlank) return
        poseStack.pushPose()
        poseStack.translate(HALF, 0.0, HALF)
        poseStack.rotateDegrees(Axis.YP, -turnFromNorth(state.facing))
        poseStack.translate(-HALF, PanelFace.PIVOT_Y, PanelFace.PIVOT_Z - HALF)
        poseStack.rotateDegrees(Axis.XP, PanelFace.TILT_DEGREES)
        poseStack.translate(0.0, -PanelFace.PIVOT_Y, -PanelFace.PIVOT_Z)
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(PART_TEXTURE)) { pose, buffer ->
            for (placed in state.layout.placed) {
                for (part in placed.control.parts) {
                    val light = if (part.glows) LightCoordsUtil.FULL_BRIGHT else state.lightCoords
                    Boxes.box(pose, buffer, light, PanelFace.boxOf(placed, part), part.colour)
                }
            }
        }
        poseStack.popPose()
    }

    private companion object {
        const val HALF = 0.5
        const val QUARTER_TURN = 90f

        val PART_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/white_concrete.png")

        /** How far [facing] is turned clockwise from north, seen from above, as the blockstate turns the model. */
        fun turnFromNorth(facing: Direction): Float = facing.get2DDataValue().let { (it + 2) % 4 } * QUARTER_TURN
    }
}
