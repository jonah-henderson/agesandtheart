package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.ball.GravityBall
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The arm that forms a crystal ball at a crystaliser and sweeps one away at a dismount station: a curved arm hung from a hub
 * over the ball's top, standing a little off its surface and reaching most of the way down its side, turned about the
 * upright line through its middle. Where it has gone round, the ball is whole, as [GravityBallRenderer] draws it.
 */
object BallArms {

    /** How far from the ball's middle the arm stands, how far down its side it reaches, as an angle from the top, and how thick it is. */
    const val RADIUS = GravityBall.RADIUS + 0.18
    private const val REACHES_DOWN_TO = PI * 0.8
    private const val THICK = 0.1
    private const val PIECES = 12

    /** The hub over the ball's top it turns on, as a box about it, and the nib at the arm's end. */
    private const val HUB_HALF = 0.16
    private const val NIB_HALF = 0.08

    private val COPPER: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")

    /** One turn of the arm, as an angle, at [share] of the way round from [from]. */
    fun angleAt(from: Double, share: Double): Double = from + 2 * PI * share

    /** The arm about a ball whose middle is [middle], from where the pose stack stands, turned to [angle] round from east toward south. */
    fun submit(middle: Vec3, angle: Double, light: Int, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val out = Vec3(cos(angle), 0.0, sin(angle))
        val round = Vec3(-sin(angle), 0.0, cos(angle))
        fun at(down: Double) = middle.add(out.scale(RADIUS * sin(down))).add(0.0, RADIUS * cos(down), 0.0)
        val points = (0..PIECES).map { at(REACHES_DOWN_TO * it / PIECES) }
        val top = middle.add(0.0, RADIUS, 0.0)
        val tip = points.last()
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(COPPER)) { pose, buffer ->
            Boxes.box(pose, buffer, light, AABB(top, top).inflate(HUB_HALF))
            for ((from, to) in points.zipWithNext()) Boxes.beam(pose, buffer, from, to, round, THICK, light, light)
            Boxes.box(pose, buffer, light, AABB(tip, tip).inflate(NIB_HALF))
        }
    }
}
