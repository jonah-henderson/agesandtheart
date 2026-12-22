package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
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
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import kotlin.math.PI
import kotlin.math.ceil
import co.voik.agesandtheart.content.RimeColour
import net.minecraft.util.ARGB
import kotlin.math.cos
import kotlin.math.sin

class GravityBallRenderState : EntityRenderState() {
    var spin: Quaternionf = Quaternionf()
    var isShown = true

    /** The angles, round from east toward south, between which the sphere is whole: all of it unless an arm is at work on it. */
    var wholeFrom = 0.0
    var wholeTo = 2 * PI

    /** Whether it is drawn as it is turned by rolling: not while an arm forms or sweeps it away, which turns about the world's upright. */
    var isSpun = true
    var hasHarness = false
    var isHeld = false
    var harnessFacing = 0.0
    var tint = 0
}

/**
 * A crystal ball as a sphere of ice, seen through from outside and in, turned as far as it has rolled: whole only behind the arm
 * forming it at its crystaliser, and only ahead of the arm sweeping it away at a dismount station ([BallArms]). Within, a
 * ridden one holds a harness, a seat in a bracing ring that meets the sphere about its middle, turned the way it rolls; the
 * harness hangs alone beneath a mounted crystaliser before the ball forms about it.
 */
class GravityBallRenderer(context: EntityRendererProvider.Context) : EntityRenderer<GravityBall, GravityBallRenderState>(context) {

    override fun createRenderState() = GravityBallRenderState()

    override fun extractRenderState(entity: GravityBall, state: GravityBallRenderState, partialTicks: Float) {
        super.extractRenderState(entity, state, partialTicks)
        state.spin = Quaternionf(entity.spinBefore).slerp(entity.spin, partialTicks)
        state.isShown = !entity.hasShattered
        state.isHeld = entity.heldBy != null
        state.hasHarness = entity.hasHarness || state.isHeld
        state.harnessFacing = Mth.lerp(partialTicks.toDouble(), entity.harnessFacingBefore, entity.harnessFacing)
        state.tint = tintOf(entity.colour)
        val formed = entity.formedAt(partialTicks)
        val dissolved = entity.dissolvedAt(partialTicks)
        val station = entity.stationReached()
        when {
            state.isHeld -> wholeBetween(state, 0.0, 0.0)
            formed != null -> wholeBetween(state, FORMED_FROM, BallArms.angleAt(FORMED_FROM, formed))
            dissolved != null && station != null -> {
                val parked = DismountStationDrawing.armParkedAt(LinesSeen.networkIn(entity.level()), station)
                wholeBetween(state, BallArms.angleAt(parked, dissolved), BallArms.angleAt(parked, 1.0))
            }
            else -> {
                state.wholeFrom = 0.0
                state.wholeTo = 2 * PI
                state.isSpun = true
            }
        }
    }

    private fun wholeBetween(state: GravityBallRenderState, from: Double, to: Double) {
        state.wholeFrom = from
        state.wholeTo = to
        state.isSpun = false
    }

    override fun submit(state: GravityBallRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        if (!state.isShown) return
        val light = state.lightCoords
        if (state.hasHarness) submitHarness(state, poseStack, collector, light)
        if (state.wholeTo > state.wholeFrom) {
            poseStack.pushPose()
            poseStack.translate(0.0, GravityBall.RADIUS, 0.0)
            if (state.isSpun) poseStack.rotate(state.spin)
            submitSphere(state.wholeFrom, state.wholeTo, light, state.tint, poseStack, collector)
            poseStack.popPose()
        }
        super.submit(state, poseStack, collector, camera)
    }

    /** The sphere between [from] and [to] round, in slices no wider than its own. */
    private fun submitSphere(from: Double, to: Double, light: Int, tint: Int, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val slices = ceil(SLICES * (to - from) / (2 * PI)).toInt().coerceAtLeast(1)
        val rounds = (0..slices).map { from + (to - from) * it / slices }
        collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucent(CRYSTAL)) { pose, buffer ->
            for (isInside in listOf(true, false)) {
                for (band in 0..<BANDS) {
                    for ((first, second) in rounds.zipWithNext()) {
                        val corners = listOf(band to first, band to second, band + 1 to second, band + 1 to first)
                        for ((down, round) in if (isInside) corners.reversed() else corners) corner(pose, buffer, down, round, light, tint, isInside)
                    }
                }
            }
        }
    }

    /** The point of the sphere at [band] down from the top and [round] about, with its normal straight out, or in from [isInside]. */
    private fun corner(pose: PoseStack.Pose, buffer: VertexConsumer, band: Int, round: Double, light: Int, tint: Int, isInside: Boolean) {
        val down = PI * band / BANDS
        val x = (sin(down) * cos(round)).toFloat()
        val y = cos(down).toFloat()
        val z = (sin(down) * sin(round)).toFloat()
        val radius = GravityBall.RADIUS.toFloat() * if (isInside) INSIDE_SHRUNK_TO else 1f
        val facing = if (isInside) -1f else 1f
        buffer.addVertex(pose, x * radius, y * radius, z * radius)
            .setColor(tint)
            .setUv((round / (2 * PI) * TEXTURE_REPEATS).toFloat(), band.toFloat() * TEXTURE_REPEATS / BANDS)
            .setOverlay(OverlayTexture.NO_OVERLAY)
            .setLight(light)
            .setNormal(pose, x * facing, y * facing, z * facing)
    }

    /**
     * The harness, from the ball's bottom: a seat with a back, its pan [SEAT_TOP] up, in a level ring that meets the sphere
     * about its middle, braced to it at either side and behind; and while it waits beneath its crystaliser, the rod it hangs by.
     */
    private fun submitHarness(state: GravityBallRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, light: Int) {
        val forward = Vec3(cos(state.harnessFacing), 0.0, sin(state.harnessFacing))
        val side = Vec3(-forward.z, 0.0, forward.x)
        val upright = Vec3(0.0, 1.0, 0.0)
        val middle = Vec3(0.0, GravityBall.RADIUS, 0.0)
        fun at(ahead: Double, across: Double, up: Double) = forward.scale(ahead).add(side.scale(across)).add(0.0, up, 0.0)
        val ring = (0..RING_PIECES).map { piece ->
            val angle = 2 * PI * piece / RING_PIECES
            middle.add(forward.scale(RING_RADIUS * cos(angle))).add(side.scale(RING_RADIUS * sin(angle)))
        }
        val seatBack = -SEAT_DEPTH / 2
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(RING_TEXTURE)) { pose, buffer ->
            for ((from, to) in ring.zipWithNext()) Boxes.beam(pose, buffer, from, to, upright.cross(to.subtract(from)).normalize(), BRACE_THICK, light, light)
            for (outward in listOf(side, side.reverse())) {
                val underTheSeat = at(0.0, 0.0, SEAT_TOP - SEAT_THICK).add(outward.scale(SEAT_WIDTH / 2))
                Boxes.beam(pose, buffer, underTheSeat, middle.add(outward.scale(RING_RADIUS)), forward, BRACE_THICK, light, light)
            }
            Boxes.beam(pose, buffer, at(seatBack, 0.0, GravityBall.RADIUS), middle.subtract(forward.scale(RING_RADIUS)), side, BRACE_THICK, light, light)
            if (state.isHeld) {
                val hub = Vec3(0.0, 2 * GravityBall.RADIUS + HANGS_INTO_THE_HUB, 0.0)
                Boxes.beam(pose, buffer, at(seatBack, 0.0, SEAT_TOP + BACK_HEIGHT), hub, side, BRACE_THICK, light, light)
            }
        }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(SEAT_TEXTURE)) { pose, buffer ->
            Boxes.solid(pose, buffer, light, light, plate(at(0.0, 0.0, SEAT_TOP - SEAT_THICK / 2), forward, side, SEAT_DEPTH / 2, SEAT_WIDTH / 2, SEAT_THICK / 2))
            Boxes.solid(pose, buffer, light, light, plate(at(seatBack, 0.0, SEAT_TOP + BACK_HEIGHT / 2), forward, side, SEAT_THICK / 2, SEAT_WIDTH / 2, BACK_HEIGHT / 2))
        }
    }

    /** The eight corners of a box about [middle], [halfAhead] along [forward], [halfAcross] along [side] and [halfUp] upright, as [Boxes.solid] takes them. */
    private fun plate(middle: Vec3, forward: Vec3, side: Vec3, halfAhead: Double, halfAcross: Double, halfUp: Double): List<Vec3> {
        fun corner(ahead: Double, across: Double, up: Double) =
            middle.add(forward.scale(ahead * halfAhead)).add(side.scale(across * halfAcross)).add(0.0, up * halfUp, 0.0)
        return listOf(-1.0, 1.0).flatMap { up ->
            listOf(corner(-1.0, -1.0, up), corner(-1.0, 1.0, up), corner(1.0, 1.0, up), corner(1.0, -1.0, up))
        }
    }

    private companion object {
        val CRYSTAL: Identifier = Identifier.withDefaultNamespace("textures/block/ice.png")
        val RING_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")
        val SEAT_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/dark_oak_planks.png")

        const val BANDS = 12
        const val SLICES = 24

        /** How many times the texture runs round the sphere, so a block's worth of it covers about a block. */
        const val TEXTURE_REPEATS = 4f

        const val TINT = 0x70FFFFFF

        /** How far in the inside of the sphere is drawn, so it never lies on its outside and the two flicker over each other. */
        private const val INSIDE_SHRUNK_TO = 0.97f

        /** How far toward its crystal's colour a coloured ball is tinted from clear. */
        private const val COLOURED_BY = 0.6f
        private const val SEEN_THROUGH = 0x70

        /** The sphere's tint: clear, or toward the colour of the rime crystal it was formed with. */
        fun tintOf(colour: RimeColour?): Int {
            if (colour == null) return TINT
            val opaque = ARGB.srgbLerp(COLOURED_BY, ARGB.color(0xFF, 0xFFFFFF), ARGB.color(0xFF, colour.tint))
            return ARGB.color(SEEN_THROUGH, opaque)
        }

        /** Where a crystaliser's arm begins forming a ball, as [CrystaliserRenderer] rests it: east. */
        const val FORMED_FROM = 0.0

        /** The harness's ring, just inside the sphere, its braces, and its seat, sized for a rider sitting with their feet just off the bottom. */
        const val RING_RADIUS = GravityBall.RADIUS - 0.06
        const val RING_PIECES = 32
        const val BRACE_THICK = 0.08
        const val SEAT_TOP = 0.65
        const val SEAT_WIDTH = 0.6
        const val SEAT_DEPTH = 0.5
        const val SEAT_THICK = 0.08
        const val BACK_HEIGHT = 0.6
        const val HANGS_INTO_THE_HUB = 0.18
    }
}
