package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.BeamMergerBlock
import co.voik.agesandtheart.optics.BeamMergerBlockEntity
import co.voik.agesandtheart.optics.OpticPiece
import co.voik.agesandtheart.optics.ReflectorBlock
import co.voik.agesandtheart.optics.housedOrientation
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.BlockModelRenderState
import net.minecraft.client.renderer.block.BlockModelResolver
import net.minecraft.client.renderer.block.model.BlockDisplayContext
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf

class BeamMergerRenderState : BeamRenderState() {
    val mirror = BlockModelRenderState()
    val leftFocuser = BlockModelRenderState()
    val rightFocuser = BlockModelRenderState()
    var orientation: Quaternionf = Quaternionf()
    var leftTurn = 0f
    var rightTurn = 0f
}

/**
 * A beam merger's mirror and output focuser, turned to its output above the housing the block's own model is; its two
 * input focusers, easing round when they move ([BeamMergerBlock.focusing]); and its beam.
 */
class BeamMergerRenderer(context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<BeamMergerBlockEntity, BeamMergerRenderState> {

    private val blockModels: BlockModelResolver = context.blockModelResolver()

    override fun createRenderState(): BeamMergerRenderState = BeamMergerRenderState()

    override fun extractRenderState(
        merger: BeamMergerBlockEntity,
        state: BeamMergerRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(merger, state, partialTicks, cameraPosition, breakProgress)
        BeamDrawing.extract(merger, merger.level, state, partialTicks)
        val blockState = merger.blockState
        fun piece(piece: OpticPiece) = blockState.setValue(ReflectorBlock.PIECE, piece)
        blockModels.update(state.mirror, piece(OpticPiece.MIRROR), MIRROR)
        blockModels.update(state.leftFocuser, piece(OpticPiece.LEFT_FOCUSER), LEFT)
        blockModels.update(state.rightFocuser, piece(OpticPiece.RIGHT_FOCUSER), RIGHT)
        val faces = merger.faces
        state.orientation = housedOrientation(faces.first, ReflectorBlock.handleAt(faces.pivot, merger.isInverted))
        val focusing = BeamMergerBlock.focusing(blockState)
        val (leftTurn, rightTurn) = merger.focuserTurning.turnsNow(focusing, System.nanoTime())
        state.leftTurn = leftTurn
        state.rightTurn = rightTurn
    }

    override fun submit(
        state: BeamMergerRenderState,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        camera: CameraRenderState,
    ) {
        BeamDrawing.submit(state, poseStack, collector, camera.pos)
        fun turnedFromTheT(turn: Float) = Quaternionf(state.orientation).rotateY(turn)
        submitTurned(state.mirror, Quaternionf(state.orientation), state, poseStack, collector)
        submitTurned(state.leftFocuser, turnedFromTheT(state.leftTurn), state, poseStack, collector)
        submitTurned(state.rightFocuser, turnedFromTheT(state.rightTurn), state, poseStack, collector)
    }

    private fun submitTurned(
        model: BlockModelRenderState,
        turn: Quaternionf,
        state: BeamMergerRenderState,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
    ) {
        poseStack.pushPose()
        poseStack.translate(MIDDLE, MIDDLE, MIDDLE)
        poseStack.rotate(turn)
        poseStack.translate(-MIDDLE, -MIDDLE, -MIDDLE)
        model.submit(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, NO_OUTLINE)
        poseStack.popPose()
    }

    /** Its beam reaches well past its block. */
    override fun shouldRenderOffScreen(): Boolean = true

    private companion object {
        const val MIDDLE = 0.5f
        const val NO_OUTLINE = 0
        val MIRROR: BlockDisplayContext = BlockDisplayContext.create()
        val LEFT: BlockDisplayContext = BlockDisplayContext.create()
        val RIGHT: BlockDisplayContext = BlockDisplayContext.create()
    }
}
