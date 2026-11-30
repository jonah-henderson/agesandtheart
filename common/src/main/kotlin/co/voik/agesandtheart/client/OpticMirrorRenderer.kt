package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.HoldsAMirror
import co.voik.agesandtheart.optics.MirrorTurning
import co.voik.agesandtheart.optics.OpticPiece
import co.voik.agesandtheart.optics.ReflectorBlock
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.block.BlockModelRenderState
import net.minecraft.client.renderer.block.BlockModelResolver
import net.minecraft.client.renderer.block.model.BlockDisplayContext
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf

class OpticMirrorRenderState : BlockEntityRenderState() {
    val mirror = BlockModelRenderState()
    var mirrorTurn: Quaternionf = Quaternionf()
}

/**
 * A reflector's mirror plane, standing at 45 degrees between its two faces in the housing the block's own model is, and
 * easing round when they change ([MirrorTurning]).
 */
class OpticMirrorRenderer<T>(context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<T, OpticMirrorRenderState> where T : BlockEntity, T : HoldsAMirror {

    private val blockModels: BlockModelResolver = context.blockModelResolver()

    override fun createRenderState(): OpticMirrorRenderState = OpticMirrorRenderState()

    override fun extractRenderState(
        holder: T,
        state: OpticMirrorRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(holder, state, partialTicks, cameraPosition, breakProgress)
        val blockState = holder.blockState
        blockModels.update(state.mirror, blockState.setValue(ReflectorBlock.PIECE, OpticPiece.MIRROR), MIRROR)
        val turn = holder.turning.orientationNow(holder.faces, System.nanoTime())
        state.mirrorTurn = if (holder.isInverted) turn.mul(MirrorTurning.END_FOR_END) else turn
    }

    override fun submit(
        state: OpticMirrorRenderState,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        camera: CameraRenderState,
    ) {
        poseStack.pushPose()
        poseStack.translate(MIDDLE, MIDDLE, MIDDLE)
        poseStack.rotate(state.mirrorTurn)
        poseStack.translate(-MIDDLE, -MIDDLE, -MIDDLE)
        state.mirror.submit(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, NO_OUTLINE)
        poseStack.popPose()
    }

    private companion object {
        const val MIDDLE = 0.5f
        const val NO_OUTLINE = 0
        val MIRROR: BlockDisplayContext = BlockDisplayContext.create()
    }
}
