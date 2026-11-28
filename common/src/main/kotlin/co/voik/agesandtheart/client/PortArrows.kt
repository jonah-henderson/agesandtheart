package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.OpticPorts
import net.minecraft.core.Direction
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4fc

/**
 * Small arrows at the faces of a splitter or merger that light works through ([OpticPorts]), just outside each at the
 * height a beam runs: pale blue and pointing in where it takes light, amber and pointing out where it sends it. Each lies
 * in the plane the block turns light in, so a level one's arrows lie flat and a vertical one's stand up, and is drawn
 * as faint added light seen from either side.
 */
object PortArrows {

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, ports: List<OpticPorts.Port>) {
        if (ports.isEmpty()) return
        val axes = ports.map { it.face.axis }.distinct()
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFog) { pose, buffer ->
            for (port in ports) {
                val out = Vec3.atLowerCornerOf(port.face.unitVec3i)
                val acrossAxis = axes.firstOrNull { it != port.face.axis } ?: continue
                val across = when (acrossAxis) {
                    Direction.Axis.X -> Vec3(1.0, 0.0, 0.0)
                    Direction.Axis.Y -> Vec3(0.0, 1.0, 0.0)
                    Direction.Axis.Z -> Vec3(0.0, 0.0, 1.0)
                }
                val atTheFace = MIDDLE.add(out.scale(HALF))
                val (tail, tip) = if (port.takesIn) {
                    atTheFace.add(out.scale(FAR_FROM_THE_FACE)) to atTheFace.add(out.scale(NEAR_THE_FACE))
                } else {
                    atTheFace.add(out.scale(NEAR_THE_FACE)) to atTheFace.add(out.scale(FAR_FROM_THE_FACE))
                }
                val (red, green, blue) = if (port.takesIn) IN else OUT
                arrow(pose.pose(), buffer, tail, tip, across, red, green, blue)
            }
        }
    }

    /** An arrow from [tail] to [tip], [across] its width: a shaft and a head, wound both ways. */
    private fun arrow(pose: Matrix4fc, buffer: VertexConsumer, tail: Vec3, tip: Vec3, across: Vec3, red: Float, green: Float, blue: Float) {
        val along = tip.subtract(tail).normalize()
        val headBase = tip.subtract(along.scale(HEAD_LENGTH))
        fun vertex(at: Vec3) {
            buffer.addVertex(pose, at.x.toFloat(), at.y.toFloat(), at.z.toFloat()).setColor(red, green, blue, ALPHA)
        }
        fun triangle(a: Vec3, b: Vec3, c: Vec3) {
            vertex(a); vertex(b); vertex(c)
            vertex(c); vertex(b); vertex(a)
        }
        val shaft = across.scale(SHAFT_HALF_WIDTH)
        triangle(tail.add(shaft), tail.subtract(shaft), headBase.subtract(shaft))
        triangle(tail.add(shaft), headBase.subtract(shaft), headBase.add(shaft))
        val head = across.scale(HEAD_HALF_WIDTH)
        triangle(headBase.add(head), headBase.subtract(head), tip)
    }

    private val MIDDLE = Vec3(0.5, 0.5, 0.5)
    private const val HALF = 0.5
    private const val NEAR_THE_FACE = 0.06
    private const val FAR_FROM_THE_FACE = 0.36
    private const val HEAD_LENGTH = 0.11
    private const val SHAFT_HALF_WIDTH = 0.025
    private const val HEAD_HALF_WIDTH = 0.08
    private const val ALPHA = 0.55f
    private val IN = Triple(0.55f, 0.85f, 1.0f)
    private val OUT = Triple(1.0f, 0.72f, 0.3f)
}
