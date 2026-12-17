package co.voik.agesandtheart.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Light spreading through the air as a faint cone: a broad layer round a narrower brighter one, in the light's own
 * tint, fading toward its far end and added to what is behind it ([AgeRenderTypes.addedLightOverWater], drawn after
 * water and writing no depth). The slide carousel's throw drawn steady.
 */
object LightCones {

    private class Layer(val radius: Double, val light: Float)

    /** A cone's two layers, as shares of its radii: a broad faint one round a narrower brighter one. */
    private val LAYERS = listOf(Layer(1.0, 0.05f), Layer(0.6, 0.07f))
    private const val SIDES = 24
    private const val MOSTLY_UPRIGHT = 0.9

    /**
     * A cone from [from] to [to] (measured from the pose's origin), [radiusFrom] across at its near end and [radiusTo]
     * at its far one, tinted [tint] at [brightness], its far end keeping [lightAtTheEnd] of that.
     */
    fun submit(
        poseStack: PoseStack, collector: SubmitNodeCollector, from: Vec3, to: Vec3,
        radiusFrom: Double, radiusTo: Double, tint: Int, brightness: Float, lightAtTheEnd: Float,
    ) {
        val along = to.subtract(from).normalize()
        val across = if (abs(along.y) < MOSTLY_UPRIGHT) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
        val right = along.cross(across).normalize()
        val up = right.cross(along).normalize()
        fun ring(radius: Double): List<Vec3> = List(SIDES) { step ->
            val angle = step * Mth.TWO_PI.toDouble() / SIDES
            right.scale(cos(angle) * radius).add(up.scale(sin(angle) * radius))
        }
        submit(poseStack, collector, from, to, ring(radiusFrom), ring(radiusTo), tint, brightness, lightAtTheEnd)
    }

    /**
     * Light rising from a four-cornered pad, reaching [half] its width and height either way from its [middle], along
     * [reach] and growing to [grows] times the pad's size as it fades to nothing.
     */
    fun submitFromAPad(
        poseStack: PoseStack, collector: SubmitNodeCollector, middle: Vec3, half: Pair<Vec3, Vec3>, reach: Vec3, grows: Double,
        tint: Int, brightness: Float,
    ) {
        val (across, up) = half
        val corners = listOf(across.add(up), across.subtract(up), across.add(up).reverse(), up.subtract(across))
        submit(poseStack, collector, middle, middle.add(reach), corners, corners.map { it.scale(grows) }, tint, brightness, lightAtTheEnd = 0f)
    }

    /** A cone from the ring [near] round [from] to the ring [far] round [to], each given about its own middle. */
    private fun submit(
        poseStack: PoseStack, collector: SubmitNodeCollector, from: Vec3, to: Vec3, near: List<Vec3>, far: List<Vec3>,
        tint: Int, brightness: Float, lightAtTheEnd: Float,
    ) {
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.addedLightOverWater) { pose, buffer ->
            for (layer in LAYERS) {
                val light = layer.light * brightness
                side(
                    pose, buffer, near.map { from.add(it.scale(layer.radius)) }, far.map { to.add(it.scale(layer.radius)) },
                    tint, light, light * lightAtTheEnd,
                )
            }
        }
    }

    /** One layer's side, from its near ring to its far ring, seen from inside and out. */
    private fun side(
        pose: PoseStack.Pose, buffer: VertexConsumer, nearRing: List<Vec3>, farRing: List<Vec3>, tint: Int, near: Float, far: Float,
    ) {
        val red = (tint shr 16 and 0xFF) / 255.0f
        val green = (tint shr 8 and 0xFF) / 255.0f
        val blue = (tint and 0xFF) / 255.0f
        fun corner(at: Vec3, light: Float) {
            buffer.addVertex(pose, at.x.toFloat(), at.y.toFloat(), at.z.toFloat()).setColor(red * light, green * light, blue * light, 1.0f)
        }
        for (step in nearRing.indices) {
            val next = (step + 1) % nearRing.size
            val nearA = nearRing[step]
            val nearB = nearRing[next]
            val farA = farRing[step]
            val farB = farRing[next]
            // Two triangles a side, each way round, since the render type draws triangles and culls their backs.
            corner(nearA, near); corner(nearB, near); corner(farB, far)
            corner(nearA, near); corner(farB, far); corner(farA, far)
            corner(farB, far); corner(nearB, near); corner(nearA, near)
            corner(farA, far); corner(farB, far); corner(nearA, near)
        }
    }
}
