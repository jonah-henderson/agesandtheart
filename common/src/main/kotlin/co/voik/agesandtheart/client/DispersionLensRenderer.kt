package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.Dispersion
import co.voik.agesandtheart.optics.DispersionLensBlock
import co.voik.agesandtheart.optics.DispersionLensBlockEntity
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

class DispersionLensRenderState : BlockEntityRenderState() {
    var isShining = false
    var facing: Direction = Direction.NORTH
    var spread = 0.0
    var length = 0.0
    var tint = 0
}

/** The faint cone a shining dispersion lens throws, as wide as its aperture spreads and as far as its middle reaches. */
class DispersionLensRenderer : BlockEntityRenderer<DispersionLensBlockEntity, DispersionLensRenderState> {

    override fun createRenderState(): DispersionLensRenderState = DispersionLensRenderState()

    override fun extractRenderState(
        lens: DispersionLensBlockEntity,
        state: DispersionLensRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(lens, state, partialTicks, cameraPosition, breakProgress)
        val shown = lens.shown
        state.isShining = shown != null
        if (shown == null) return
        state.facing = lens.blockState.getValue(DispersionLensBlock.FACING)
        state.spread = Dispersion.spreadAt(lens.blockState.getValue(DispersionLensBlock.APERTURE))
        state.length = shown.length.toDouble()
        state.tint = shown.colour.tint
    }

    override fun submit(state: DispersionLensRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        if (!state.isShining || state.length <= 0.0) return
        val forward = Vec3.atLowerCornerOf(state.facing.unitVec3i)
        val from = Vec3(HALF, HALF, HALF).add(forward.scale(HALF))
        val to = from.add(forward.scale(state.length))
        LightCones.submit(
            poseStack, collector, from, to,
            radiusFrom = LENS_RADIUS, radiusTo = LENS_RADIUS + state.spread * state.length,
            tint = state.tint, brightness = BRIGHTNESS, lightAtTheEnd = LIGHT_AT_THE_END,
        )
    }

    /** A cone reaches well past its block, so it is drawn whether or not that block is in view. */
    override fun shouldRenderOffScreen(): Boolean = true

    private companion object {
        const val HALF = 0.5
        const val LENS_RADIUS = 0.3
        const val BRIGHTNESS = 1.0f
        const val LIGHT_AT_THE_END = 0.15f
    }
}
