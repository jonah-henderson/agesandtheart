package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.Dispersion
import co.voik.agesandtheart.optics.DispersionLensBlock
import co.voik.agesandtheart.optics.DispersionLensBlockEntity
import co.voik.agesandtheart.optics.LensPiece
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.multiplayer.ClientLevel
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
import net.minecraft.core.Direction
import net.minecraft.util.ARGB
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

class DispersionLensRenderState : BlockEntityRenderState() {
    var facing: Direction = Direction.NORTH
    val petals: Map<LensPiece, BlockModelRenderState> = LensPiece.PETALS.associateWith { BlockModelRenderState() }
    var slidOut: Map<LensPiece, Float> = emptyMap()
    var isShining = false
    var spread = 0.0
    var length = 0.0
    var tint = 0
}

/**
 * What a dispersion lens draws: its petals, each set slid out of it as its aperture opens and back in as it closes
 * ([co.voik.agesandtheart.optics.PetalMotion]); and while it shines, a glow over its glass and the faint cone it throws,
 * as wide as its aperture spreads and as far as its middle reaches.
 */
class DispersionLensRenderer(context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<DispersionLensBlockEntity, DispersionLensRenderState>, RendersBeyondItsBlock {

    private val blockModels: BlockModelResolver = context.blockModelResolver()

    override fun createRenderState(): DispersionLensRenderState = DispersionLensRenderState()

    override fun extractRenderState(
        lens: DispersionLensBlockEntity,
        state: DispersionLensRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(lens, state, partialTicks, cameraPosition, breakProgress)
        val blockState = lens.blockState
        state.facing = blockState.getValue(DispersionLensBlock.FACING)
        val aperture = blockState.getValue(DispersionLensBlock.APERTURE)
        state.slidOut = lens.petals.slidOutNow(aperture, System.nanoTime())
        for ((petals, model) in state.petals) {
            blockModels.update(model, blockState.setValue(DispersionLensBlock.PIECE, petals), DISPLAY_CONTEXTS.getValue(petals))
        }
        // One being carried is drawn in a level of its own, with the cone it had as it was picked up; what it throws now is
        // drawn in the world instead ([CarriedShines]).
        val shown = lens.shown.takeIf { lens.level is ClientLevel }
        state.isShining = shown != null
        if (shown == null) return
        state.spread = Dispersion.spreadAt(aperture)
        state.length = shown.length.toDouble()
        state.tint = shown.colour.tint
    }

    override fun submit(state: DispersionLensRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val forward = Vec3.atLowerCornerOf(state.facing.unitVec3i)
        submitPetals(state, poseStack, collector, forward)
        if (!state.isShining) return
        LensShine.submit(
            poseStack, collector,
            front = Vec3(HALF, HALF, HALF).add(forward.scale(HALF)),
            forward = forward,
            opened = state.slidOut.values.average().takeIf { !it.isNaN() } ?: 0.0,
            spread = state.spread,
            length = state.length,
            tint = state.tint,
            cameraFromOrigin = camera.pos.subtract(Vec3.atLowerCornerOf(state.blockPos)),
        )
    }

    /** Each set of petals slid out, drawn back into the lens by as much as it is still in; one wholly in is not drawn. */
    private fun submitPetals(state: DispersionLensRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, forward: Vec3) {
        for ((petals, model) in state.petals) {
            val slidOut = state.slidOut[petals] ?: continue
            if (slidOut <= 0f) continue
            val drawnBack = forward.scale(-(1.0 - slidOut) * RETRACTED_BY)
            poseStack.pushPose()
            poseStack.translate(drawnBack.x, drawnBack.y, drawnBack.z)
            model.submit(poseStack, collector, state.lightCoords, OverlayTexture.NO_OVERLAY, NO_OUTLINE)
            poseStack.popPose()
        }
    }

    /** A cone reaches well past its block, so it is drawn whether or not that block is in view. */
    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = BeamReach.viewDistance()

    override fun renderBounds(blockEntity: BlockEntity): AABB = BeamReach.boundsAround(blockEntity, Dispersion.FARTHEST_REACH)

    private companion object {
        const val HALF = 0.5

        /**
         * How far a petal wholly in is drawn back from where it is modelled, in blocks: far enough that all of it is
         * behind the front plate, which scripts/optics/lens_models.py checks against the model (its RETRACTED_BY).
         */
        const val RETRACTED_BY = 3.1 / 16.0
        const val NO_OUTLINE = 0
        val DISPLAY_CONTEXTS: Map<LensPiece, BlockDisplayContext> = LensPiece.PETALS.associateWith { BlockDisplayContext.create() }
    }
}

/** The light a shining lens shows, whichever way it faces: a glow over its glass, and the faint cone it throws. */
object LensShine {

    /**
     * Measured from the pose's origin, with [cameraFromOrigin] the camera from there: the middle of the lens's [front], the
     * way [forward] it faces, how far [opened] its petals are from none to all, how far its cone spreads for every block
     * of its [length], and its [tint].
     */
    fun submit(
        poseStack: PoseStack, collector: SubmitNodeCollector, front: Vec3, forward: Vec3, opened: Double, spread: Double, length: Double,
        tint: Int, cameraFromOrigin: Vec3,
    ) {
        glowOnTheFront(poseStack, collector, front, forward, opened, tint, cameraFromOrigin)
        if (length <= 0.0) return
        LightCones.submit(
            poseStack, collector, front, front.add(forward.scale(length)),
            radiusFrom = LENS_RADIUS, radiusTo = LENS_RADIUS + spread * length,
            tint = tint, brightness = BRIGHTNESS, lightAtTheEnd = LIGHT_AT_THE_END,
        )
    }

    /**
     * A glow spread over the glass, lifted off it by a hair, as wide as the petals slid out, and a flare held clear of
     * its middle, as a laser's end has.
     */
    private fun glowOnTheFront(
        poseStack: PoseStack, collector: SubmitNodeCollector, front: Vec3, forward: Vec3, opened: Double, tint: Int, cameraFromOrigin: Vec3,
    ) {
        val colour = Rgba.of(ARGB.opaque(tint))
        fun toward(whiteness: Float, alpha: Float) = colour.lerp(WHITE, whiteness).let { Rgba(it.red, it.green, it.blue, alpha) }
        fun haloAt(point: Vec3, facing: Vec3, light: Rgba, radius: Double) {
            poseStack.pushPose()
            poseStack.translate(point.x, point.y, point.z)
            AddedLight.halo(collector, poseStack, facing, light, radius, AgeRenderTypes.lightThroughFogOverWater)
            poseStack.popPose()
        }
        val spreadRadius = SPREAD_RADIUS_CLOSED + (SPREAD_RADIUS_OPEN - SPREAD_RADIUS_CLOSED) * opened
        haloAt(front.add(forward.scale(OFF_THE_FACE)), forward, toward(SPREAD_WHITENESS, SPREAD_ALPHA), spreadRadius)
        val lifted = front.add(forward.scale(FLARE_LIFTED))
        haloAt(lifted, cameraFromOrigin.subtract(lifted), toward(FLARE_WHITENESS, FLARE_ALPHA), FLARE_RADIUS)
    }

    private const val LENS_RADIUS = 0.3
    private const val BRIGHTNESS = 1.0f
    private const val LIGHT_AT_THE_END = 0.15f

    /** The glow over the glass, from the middle lens's width alone to the whole front's, and the flare off its middle. */
    private const val SPREAD_RADIUS_CLOSED = 0.3
    private const val SPREAD_RADIUS_OPEN = 0.6
    private const val SPREAD_ALPHA = 0.5f
    private const val SPREAD_WHITENESS = 0.4f
    private const val OFF_THE_FACE = 0.004
    private const val FLARE_RADIUS = 0.2
    private const val FLARE_ALPHA = 0.8f
    private const val FLARE_WHITENESS = 0.65f
    private const val FLARE_LIFTED = 0.12

    private val WHITE = Rgba(1f, 1f, 1f)
}
