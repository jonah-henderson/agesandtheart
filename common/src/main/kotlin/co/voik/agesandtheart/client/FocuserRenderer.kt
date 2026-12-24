package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.FocusedOpticBlock
import co.voik.agesandtheart.optics.HalfSilvered
import co.voik.agesandtheart.optics.OpticPiece
import co.voik.agesandtheart.optics.ReflectorBlock
import co.voik.agesandtheart.optics.ShinesABeam
import co.voik.agesandtheart.optics.TurnsFocusers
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
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf

class FocuserRenderState : BeamRenderState() {
    val mirror = BlockModelRenderState()
    val leftFocuser = BlockModelRenderState()
    val rightFocuser = BlockModelRenderState()
    var orientation: Quaternionf = Quaternionf()
    var leftTurn = 0f
    var rightTurn = 0f
}

/**
 * A splitter's or merger's mirror and fixed focuser, turned to its straight face above the housing the block's own
 * model is; its two turning focusers, easing round when they move ([FocusedOpticBlock.focusing]); and a merger's beam.
 */
class FocuserRenderer<T>(context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<T, FocuserRenderState>, RendersBeyondItsBlock where T : BlockEntity, T : TurnsFocusers {

    private val blockModels: BlockModelResolver = context.blockModelResolver()

    override fun createRenderState(): FocuserRenderState = FocuserRenderState()

    override fun extractRenderState(
        holder: T,
        state: FocuserRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(holder, state, partialTicks, cameraPosition, breakProgress)
        if (holder is ShinesABeam) BeamDrawing.extract(holder, holder.level, state, partialTicks)
        else state.segments = emptyList()
        val blockState = holder.blockState
        val block = blockState.block as? FocusedOpticBlock ?: return
        fun piece(piece: OpticPiece) = blockState.setValue(ReflectorBlock.PIECE, piece)
        blockModels.update(state.mirror, piece(OpticPiece.MIRROR), MIRROR)
        blockModels.update(state.leftFocuser, piece(OpticPiece.LEFT_FOCUSER), LEFT)
        blockModels.update(state.rightFocuser, piece(OpticPiece.RIGHT_FOCUSER), RIGHT)
        val faces = blockState.getValue(HalfSilvered.FACES)
        val handle = ReflectorBlock.handleAt(faces.pivot, blockState.getValue(ReflectorBlock.INVERTED))
        state.orientation = housedOrientation(faces.first, handle)
        val (leftTurn, rightTurn) = holder.focuserTurning.turnsNow(block.focusing(blockState), System.nanoTime())
        state.leftTurn = leftTurn
        state.rightTurn = rightTurn
    }

    override fun submit(
        state: FocuserRenderState,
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
        state: FocuserRenderState,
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

    /** A merger's beam reaches well past its block. */
    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = BeamReach.viewDistance()

    override fun renderBounds(blockEntity: BlockEntity): AABB = BeamReach.boundsAround(blockEntity)

    private companion object {
        const val MIDDLE = 0.5f
        const val NO_OUTLINE = 0
        val MIRROR: BlockDisplayContext = BlockDisplayContext.create()
        val LEFT: BlockDisplayContext = BlockDisplayContext.create()
        val RIGHT: BlockDisplayContext = BlockDisplayContext.create()
    }
}
