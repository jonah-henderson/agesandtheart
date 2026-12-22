package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.ball.GravityBall
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.resources.Identifier
import org.joml.Quaternionf
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class GravityBallRenderState : EntityRenderState() {
    var spin: Quaternionf = Quaternionf()
    var isShown = true
}

/** A crystal ball as a sphere of ice, seen through, turned as far as it has rolled. */
class GravityBallRenderer(context: EntityRendererProvider.Context) : EntityRenderer<GravityBall, GravityBallRenderState>(context) {

    override fun createRenderState() = GravityBallRenderState()

    override fun extractRenderState(entity: GravityBall, state: GravityBallRenderState, partialTicks: Float) {
        super.extractRenderState(entity, state, partialTicks)
        state.spin = Quaternionf(entity.spinBefore).slerp(entity.spin, partialTicks)
        state.isShown = !entity.hasShattered
    }

    override fun submit(state: GravityBallRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        if (!state.isShown) return
        poseStack.pushPose()
        poseStack.translate(0.0, GravityBall.RADIUS, 0.0)
        poseStack.rotate(state.spin)
        val light = state.lightCoords
        collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucent(CRYSTAL)) { pose, buffer ->
            for (band in 0..<BANDS) {
                for (slice in 0..<SLICES) {
                    for ((alongBand, alongSlice) in QUAD_CORNERS) {
                        corner(pose, buffer, band + alongBand, slice + alongSlice, light)
                    }
                }
            }
        }
        poseStack.popPose()
        super.submit(state, poseStack, collector, camera)
    }

    /** The point of the sphere at [band] down from the top and [slice] round, with its normal straight out. */
    private fun corner(pose: PoseStack.Pose, buffer: VertexConsumer, band: Int, slice: Int, light: Int) {
        val down = PI * band / BANDS
        val round = 2 * PI * slice / SLICES
        val x = (sin(down) * cos(round)).toFloat()
        val y = cos(down).toFloat()
        val z = (sin(down) * sin(round)).toFloat()
        val radius = GravityBall.RADIUS.toFloat()
        buffer.addVertex(pose, x * radius, y * radius, z * radius)
            .setColor(TINT)
            .setUv(slice.toFloat() * TEXTURE_REPEATS / SLICES, band.toFloat() * TEXTURE_REPEATS / BANDS)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, x, y, z)
    }

    private companion object {
        val CRYSTAL: Identifier = Identifier.withDefaultNamespace("textures/block/ice.png")

        const val BANDS = 12
        const val SLICES = 24

        /** How many times the texture runs round the sphere, so a block's worth of it covers about a block. */
        const val TEXTURE_REPEATS = 4f

        const val TINT = 0xD0FFFFFF.toInt()

        /** The corners of a band's slice, in the order a quad is drawn facing out. */
        val QUAD_CORNERS = listOf(0 to 0, 0 to 1, 1 to 1, 1 to 0)
    }
}
