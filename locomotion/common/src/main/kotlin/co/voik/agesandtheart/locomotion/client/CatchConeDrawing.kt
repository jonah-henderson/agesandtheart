package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.ball.ConeMouth
import co.voik.agesandtheart.locomotion.track.Gauge
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A catch cone: hoops as a gravity track's ribs are, widening from its track out to its mouth, joined by staves along them. */
object CatchConeDrawing {
    private const val NARROW_RADIUS = Gauge.BALL_DIAMETER / 2 + 0.15
    private const val HOOPS = 4
    private const val HOOP_PIECES = 24
    private const val STAVES = 8
    private const val HOOP_THICK = 0.12
    private const val STAVE_THICK = 0.08

    fun submit(
        mouth: ConeMouth,
        origin: Vec3,
        light: Int,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        look: TrackLook = TrackLook.LAID,
    ) {
        val outward = mouth.inward.reverse()
        val right = mouth.inward.cross(mouth.up).normalize()
        val middle = mouth.middle.subtract(origin)
        fun aside(angle: Double) = right.scale(cos(angle)).add(mouth.up.scale(sin(angle)))
        fun at(hoop: Int, angle: Double): Vec3 {
            val share = hoop.toDouble() / (HOOPS - 1)
            // Flared: it widens faster the nearer its mouth.
            val radius = NARROW_RADIUS + (ConeMouth.CATCHES_WITHIN - NARROW_RADIUS) * (share + share * share) / 2
            return middle.add(outward.scale(ConeMouth.DEPTH * share)).add(aside(angle).scale(radius))
        }
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look, Gauge.GRAVITY)) { pose, buffer ->
            for (hoop in 0..<HOOPS) {
                for ((from, to) in (0..HOOP_PIECES).map { at(hoop, 2 * PI * it / HOOP_PIECES) }.zipWithNext()) {
                    Boxes.beam(pose, buffer, from, to, outward, HOOP_THICK, light, light, look.colour)
                }
            }
            for (stave in 0..<STAVES) {
                val angle = 2 * PI * (stave + 0.5) / STAVES
                val round = aside(angle + PI / 2)
                for ((from, to) in (0..<HOOPS).map { at(it, angle) }.zipWithNext()) {
                    Boxes.beam(pose, buffer, from, to, round, STAVE_THICK, light, light, look.colour)
                }
            }
        }
    }
}
