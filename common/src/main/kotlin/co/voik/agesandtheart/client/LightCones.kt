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
 * tint, fading toward its far end and added to what is behind it ([AgeRenderTypes.addedLight], which writes no depth, so
 * it hides nothing translucent drawn after it). The slide carousel's throw drawn steady.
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
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.addedLight) { pose, buffer ->
            for (layer in LAYERS) {
                val near = layer.light * brightness
                side(pose, buffer, from, to, right, up, radiusFrom * layer.radius, radiusTo * layer.radius, tint, near, near * lightAtTheEnd)
            }
        }
    }

    /** One layer's side, from its near ring round [from] to its far ring round [to], seen from inside and out. */
    private fun side(
        pose: PoseStack.Pose, buffer: VertexConsumer, from: Vec3, to: Vec3, right: Vec3, up: Vec3,
        radiusFrom: Double, radiusTo: Double, tint: Int, near: Float, far: Float,
    ) {
        val red = (tint shr 16 and 0xFF) / 255.0f
        val green = (tint shr 8 and 0xFF) / 255.0f
        val blue = (tint and 0xFF) / 255.0f
        fun ring(centre: Vec3, radius: Double, step: Int): Vec3 {
            val angle = step * Mth.TWO_PI.toDouble() / SIDES
            return centre.add(right.scale(cos(angle) * radius)).add(up.scale(sin(angle) * radius))
        }
        fun corner(at: Vec3, light: Float) {
            buffer.addVertex(pose, at.x.toFloat(), at.y.toFloat(), at.z.toFloat()).setColor(red * light, green * light, blue * light, 1.0f)
        }
        for (step in 0..<SIDES) {
            val nearA = ring(from, radiusFrom, step)
            val nearB = ring(from, radiusFrom, step + 1)
            val farA = ring(to, radiusTo, step)
            val farB = ring(to, radiusTo, step + 1)
            // Two triangles a side, each way round, since the render type draws triangles and culls their backs.
            corner(nearA, near); corner(nearB, near); corner(farB, far)
            corner(nearA, near); corner(farB, far); corner(farA, far)
            corner(farB, far); corner(nearB, near); corner(nearA, near)
            corner(farA, far); corner(farB, far); corner(nearA, near)
        }
    }
}
