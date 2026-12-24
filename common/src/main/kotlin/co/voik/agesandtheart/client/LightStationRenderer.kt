package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.LightStationBlock
import co.voik.agesandtheart.optics.LightStationBlockEntity
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.Direction
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf

class LightStationRenderState : BlockEntityRenderState() {
    var facing: Direction = Direction.NORTH

    /** The colour of the light through it, or null while it is dark. */
    var tint: Int? = null
}

/**
 * The faint light a lit station throws off the astrite of its pad and wings, up from the one and in from the others, in
 * the colour of the light its conduits bring it.
 */
class LightStationRenderer : BlockEntityRenderer<LightStationBlockEntity, LightStationRenderState>, RendersBeyondItsBlock {

    override fun createRenderState(): LightStationRenderState = LightStationRenderState()

    override fun extractRenderState(
        station: LightStationBlockEntity,
        state: LightStationRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(station, state, partialTicks, cameraPosition, breakProgress)
        state.facing = station.blockState.getValue(LightStationBlock.FACING)
        state.tint = if (station.blockState.getValue(LightStationBlock.LIT)) colourThrough(station) else null
    }

    private fun colourThrough(station: LightStationBlockEntity): Int {
        val behind = station.blockPos.relative(LightStationBlock.conduitSide(station.blockState))
        val level = station.level ?: return WHITE
        return LightInConduits.colourAt(level, behind) ?: LightInConduits.colourAt(level, behind.above()) ?: WHITE
    }

    override fun submit(state: LightStationRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val tint = state.tint ?: return
        poseStack.pushPose()
        poseStack.translate(MIDDLE, 0.0, MIDDLE)
        poseStack.rotate(Quaternionf().rotationY(Math.toRadians((HALF_TURN - state.facing.toYRot()).toDouble()).toFloat()))
        poseStack.translate(-MIDDLE, 0.0, -MIDDLE)
        for (pad in PADS) LightCones.submitFromAPad(poseStack, collector, pad.middle, pad.half, pad.reach, pad.grows, tint, pad.brightness)
        poseStack.popPose()
    }

    /** Its upper half reaches past its block, so it is drawn whether or not that block is in view. */
    override fun shouldRenderOffScreen(): Boolean = true

    override fun renderBounds(blockEntity: BlockEntity): AABB = AABB(blockEntity.blockPos).inflate(REACHES_WITHIN)

    /** Some of its astrite, from its [middle] [half] its size either way, and the light off it. */
    private class Pad(val middle: Vec3, val half: Pair<Vec3, Vec3>, val reach: Vec3, val grows: Double, val brightness: Float)

    private companion object {
        const val MIDDLE = 0.5
        const val HALF_TURN = 180f
        const val WHITE = 0xFFFFFF
        const val PIXEL = 1.0 / 16.0

        /** How far the light starts off the astrite, which draws a glow of its own just over itself. */
        const val OFF_THE_FACE = 0.02

        /** How far from its lower block any of it, its upper half's light included, is drawn. */
        const val REACHES_WITHIN = 2.0

        const val FLOOR_REACHES = 1.5
        const val FLOOR_GROWS = 1.15
        const val FLOOR_BRIGHTNESS = 1.4f
        const val WING_REACHES = 0.5
        const val WING_GROWS = 1.5
        const val WING_BRIGHTNESS = 1.4f

        /** The astrite of the station as it is modelled, open to the north, in pixels: on the pad, and on two wings either side. */
        val PADS: List<Pad> = run {
            val floor = Pad(
                middle = Vec3(8.0, 1.0, 6.5).scale(PIXEL).add(0.0, OFF_THE_FACE, 0.0),
                half = Vec3(6.0, 0.0, 0.0).scale(PIXEL) to Vec3(0.0, 0.0, 4.5).scale(PIXEL),
                reach = Vec3(0.0, FLOOR_REACHES, 0.0), grows = FLOOR_GROWS, brightness = FLOOR_BRIGHTNESS,
            )
            fun wing(x: Double, y: Double, inward: Double) = Pad(
                middle = Vec3(x, y, 9.0).scale(PIXEL).add(inward * OFF_THE_FACE, 0.0, 0.0),
                half = Vec3(0.0, 0.0, 2.0).scale(PIXEL) to Vec3(0.0, 3.0, 0.0).scale(PIXEL),
                reach = Vec3(inward * WING_REACHES, 0.0, 0.0), grows = WING_GROWS, brightness = WING_BRIGHTNESS,
            )
            val wings = listOf(8.0, 24.0).flatMap { y -> listOf(wing(x = 1.0, y, inward = 1.0), wing(x = 15.0, y, inward = -1.0)) }
            listOf(floor) + wings
        }
    }
}
