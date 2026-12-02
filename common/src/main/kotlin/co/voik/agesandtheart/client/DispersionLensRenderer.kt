package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.Dispersion
import co.voik.agesandtheart.optics.DispersionLensBlock
import co.voik.agesandtheart.optics.DispersionLensBlockEntity
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.Direction
import net.minecraft.util.ARGB
import net.minecraft.world.phys.Vec3

class DispersionLensRenderState : BlockEntityRenderState() {
    var isShining = false
    var facing: Direction = Direction.NORTH
    var spread = 0.0
    var length = 0.0
    var tint = 0
}

/**
 * What a shining dispersion lens draws: a glow over its glass, and the faint cone it throws, as wide as its aperture
 * spreads and as far as its middle reaches.
 */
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
        if (!state.isShining) return
        val forward = Vec3.atLowerCornerOf(state.facing.unitVec3i)
        val from = Vec3(HALF, HALF, HALF).add(forward.scale(HALF))
        glowOnTheFront(state, poseStack, collector, from, forward, camera.pos.subtract(Vec3.atLowerCornerOf(state.blockPos)))
        if (state.length <= 0.0) return
        val to = from.add(forward.scale(state.length))
        LightCones.submit(
            poseStack, collector, from, to,
            radiusFrom = LENS_RADIUS, radiusTo = LENS_RADIUS + state.spread * state.length,
            tint = state.tint, brightness = BRIGHTNESS, lightAtTheEnd = LIGHT_AT_THE_END,
        )
    }

    /** A glow spread over the glass, lifted off it by a hair, and a flare held clear of its middle, as a laser's end has. */
    private fun glowOnTheFront(
        state: DispersionLensRenderState,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        front: Vec3,
        forward: Vec3,
        cameraFromOrigin: Vec3,
    ) {
        val colour = Rgba.of(ARGB.opaque(state.tint))
        fun toward(whiteness: Float, alpha: Float) = colour.lerp(WHITE, whiteness).let { Rgba(it.red, it.green, it.blue, alpha) }
        fun haloAt(point: Vec3, facing: Vec3, light: Rgba, radius: Double) {
            poseStack.pushPose()
            poseStack.translate(point.x, point.y, point.z)
            AddedLight.halo(collector, poseStack, facing, light, radius, AgeRenderTypes.lightThroughFogOverWater)
            poseStack.popPose()
        }
        haloAt(front.add(forward.scale(OFF_THE_FACE)), forward, toward(SPREAD_WHITENESS, SPREAD_ALPHA), SPREAD_RADIUS)
        val lifted = front.add(forward.scale(FLARE_LIFTED))
        haloAt(lifted, cameraFromOrigin.subtract(lifted), toward(FLARE_WHITENESS, FLARE_ALPHA), FLARE_RADIUS)
    }

    /** A cone reaches well past its block, so it is drawn whether or not that block is in view. */
    override fun shouldRenderOffScreen(): Boolean = true

    private companion object {
        const val HALF = 0.5
        const val LENS_RADIUS = 0.3
        const val BRIGHTNESS = 1.0f
        const val LIGHT_AT_THE_END = 0.15f

        /** The glow over the glass, which spans the front, and the flare held clear of its middle. */
        const val SPREAD_RADIUS = 0.6
        const val SPREAD_ALPHA = 0.5f
        const val SPREAD_WHITENESS = 0.4f
        const val OFF_THE_FACE = 0.004
        const val FLARE_RADIUS = 0.2
        const val FLARE_ALPHA = 0.8f
        const val FLARE_WHITENESS = 0.65f
        const val FLARE_LIFTED = 0.12

        val WHITE = Rgba(1f, 1f, 1f)
    }
}
