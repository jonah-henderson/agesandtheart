package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.BeamSegment
import co.voik.agesandtheart.optics.ShinesABeam
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4fc
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

open class BeamRenderState : BlockEntityRenderState() {
    var segments: List<BeamSegment> = emptyList()
    var animationTime: Float = 0f
    var gameTime: Long = 0L
}

/**
 * A beam, segment by segment, as light: ribbons turned to face the camera, bright down the middle and fading to nothing
 * at their edges, added over what is behind them ([AgeRenderTypes.lightThroughFog]).
 *
 * A laser is a white-hot core inside a glow of its colour, shimmering a little, with a flare where it leaves its source
 * and wherever it ends or turns. Armed by arc crystal it flickers harder, wavers along its length and now and then
 * throws an arc off its side; burning, it wavers more in a wider, whiter glow and arcs often. A collector's diffuse light
 * is a wide, faint shaft with no core, since it is not focused.
 */
object BeamDrawing {
    private const val MIDDLE = 0.5
    private const val ANIMATION_CYCLE = 40L

    private const val LASER_CORE_HALF_WIDTH = 0.035
    private const val LASER_GLOW_HALF_WIDTH = 0.16
    private const val LASER_CORE_ALPHA = 1.0f
    private const val LASER_GLOW_ALPHA = 0.6f

    /** How much of the way to white a laser's core is: hot at the middle, its colour in the glow. */
    private const val CORE_WHITENESS = 0.65f
    private const val FLARE_RADIUS = 0.22
    private const val FLARE_ALPHA = 0.8f

    /** A laser's shimmer: how far its brightness dips, and how fast it runs, in turns per animation cycle. */
    private const val SHIMMER_DEPTH = 0.15f
    private const val SHIMMER_TURNS = 3.0

    private const val DIFFUSE_HALF_WIDTH = 0.42
    private const val DIFFUSE_INNER_HALF_WIDTH = 0.2
    private const val DIFFUSE_ALPHA = 0.32f
    private const val DIFFUSE_INNER_ALPHA = 0.3f

    /** Below this the camera is looking straight along a segment, which then has no width to turn toward it. */
    private const val END_ON = 1.0e-6

    fun extract(shining: ShinesABeam, level: Level?, state: BeamRenderState, partialTicks: Float) {
        state.segments = shining.path.segments
        val gameTime = level?.gameTime ?: 0L
        state.animationTime = Math.floorMod(gameTime, ANIMATION_CYCLE).toFloat() + partialTicks
        state.gameTime = gameTime
    }

    fun submit(state: BeamRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, cameraPosition: Vec3) {
        if (state.segments.isEmpty()) return
        val origin = Vec3.atLowerCornerOf(state.blockPos)
        val cameraFromOrigin = cameraPosition.subtract(origin)
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFog) { pose, buffer ->
            for (segment in state.segments) {
                val (start, end) = endsOf(segment, origin)
                val side = sideFacing(start, end, cameraFromOrigin) ?: continue
                val colour = Rgba.of(segment.colour)
                if (segment.diffuse) {
                    ribbon(pose.pose(), buffer, start, end, side.scale(DIFFUSE_HALF_WIDTH), colour, DIFFUSE_ALPHA)
                    ribbon(pose.pose(), buffer, start, end, side.scale(DIFFUSE_INNER_HALF_WIDTH), colour, DIFFUSE_INNER_ALPHA)
                } else {
                    val temper = Temper.of(segment)
                    val shimmer = shimmerAt(state.animationTime, temper, state.gameTime)
                    val wavering = segmentSeed(segment)
                    laserRibbons(pose.pose(), buffer, start, end, side, colour, shimmer, temper, wavering, state.gameTime)
                    arcs(pose.pose(), buffer, start, end, colour, temper, wavering, state.gameTime, cameraFromOrigin)
                }
            }
        }
        for (segment in state.segments.filterNot { it.diffuse }) {
            val (start, end) = endsOf(segment, origin)
            val temper = Temper.of(segment)
            flares(poseStack, collector, listOf(start, end), Rgba.of(segment.colour), shimmerAt(state.animationTime, temper, state.gameTime), cameraFromOrigin)
        }
    }

    /**
     * How dangerous a laser is, and how that shows: how far and fast it shimmers, how far it wavers from its line, how
     * wide and white it glows, and how often and how far it arcs.
     */
    private enum class Temper(
        val shimmerDepth: Float,
        val shimmerTurns: Double,
        val flicker: Float,
        val waver: Double,
        val glowHalfWidth: Double,
        val coreWhiteness: Float,
        val arcsABlock: Double,
        val arcReach: Double,
    ) {
        PLAIN(SHIMMER_DEPTH, SHIMMER_TURNS, flicker = 0f, waver = 0.0, LASER_GLOW_HALF_WIDTH, CORE_WHITENESS, arcsABlock = 0.0, arcReach = 0.0),
        ARMED(0.25f, 7.0, flicker = 0.2f, waver = 0.02, 0.19, 0.7f, arcsABlock = 0.06, arcReach = 0.5),
        BURNING(0.35f, 13.0, flicker = 0.35f, waver = 0.045, 0.24, 0.82f, arcsABlock = 0.2, arcReach = 0.9),
        ;

        companion object {
            fun of(segment: BeamSegment): Temper = when {
                segment.burns -> BURNING
                segment.harm > 0f -> ARMED
                else -> PLAIN
            }
        }
    }

    /**
     * One laser from [start] to [end], neither on a block's axis: both measured from the pose's origin, with
     * [cameraFromOrigin] the camera from there.
     */
    fun submitLaser(
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        start: Vec3,
        end: Vec3,
        colour: Rgba,
        animationTime: Float,
        cameraFromOrigin: Vec3,
    ) {
        val side = sideFacing(start, end, cameraFromOrigin) ?: return
        val shimmer = shimmerAt(animationTime, Temper.PLAIN, gameTime = 0L)
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFog) { pose, buffer ->
            laserRibbons(pose.pose(), buffer, start, end, side, colour, shimmer, Temper.PLAIN, wavering = 0L, gameTime = 0L)
        }
        flares(poseStack, collector, listOf(start, end), colour, shimmer, cameraFromOrigin)
    }

    /** A laser's brightness now: its shimmer, and for an armed one a flicker drawn afresh each tick. */
    private fun shimmerAt(animationTime: Float, temper: Temper, gameTime: Long): Float {
        val wave = 0.5f + 0.5f * sin(animationTime / ANIMATION_CYCLE * temper.shimmerTurns * TURN).toFloat()
        val flicker = if (temper.flicker == 0f) 0f else temper.flicker * Random(gameTime * FLICKER_MIXER).nextFloat()
        return (1f - temper.shimmerDepth * wave - flicker).coerceAtLeast(0f)
    }

    /** A segment's own seed, so two lasers side by side waver and arc apart. */
    private fun segmentSeed(segment: BeamSegment): Long = segment.from.asLong() * SEGMENT_MIXER + segment.direction.ordinal

    /** The unit sideways from a run, square to it and to the camera, or null where the camera looks straight along it. */
    private fun sideFacing(start: Vec3, end: Vec3, cameraFromOrigin: Vec3): Vec3? {
        val towardCamera = cameraFromOrigin.subtract(start.add(end).scale(MIDDLE))
        val across = end.subtract(start).cross(towardCamera)
        return if (across.lengthSqr() < END_ON) null else across.normalize()
    }

    /**
     * A laser's glow and core from [start] to [end]. An armed one is drawn in short pieces, each joint pushed off the line
     * by up to its [Temper.waver] and moved afresh every [WAVERS_EVERY] ticks, its ends held where it leaves and lands.
     */
    private fun laserRibbons(
        pose: Matrix4fc, buffer: VertexConsumer, start: Vec3, end: Vec3, side: Vec3, colour: Rgba, shimmer: Float,
        temper: Temper, wavering: Long, gameTime: Long,
    ) {
        val core = colour.lerp(WHITE, temper.coreWhiteness)
        val joints = if (temper.waver == 0.0) listOf(start, end) else {
            val pieces = ceil(start.distanceTo(end) / WAVER_PIECE).toInt().coerceAtLeast(1)
            val random = Random(wavering xor (gameTime / WAVERS_EVERY) * WAVER_MIXER)
            List(pieces + 1) { joint ->
                val onTheLine = start.lerp(end, joint.toDouble() / pieces)
                val isAnEnd = joint == 0 || joint == pieces
                if (isAnEnd) onTheLine else onTheLine.add(side.scale((random.nextDouble() * 2.0 - 1.0) * temper.waver))
            }
        }
        for ((from, to) in joints.zipWithNext()) {
            ribbon(pose, buffer, from, to, side.scale(temper.glowHalfWidth), colour, LASER_GLOW_ALPHA * shimmer)
            ribbon(pose, buffer, from, to, side.scale(LASER_CORE_HALF_WIDTH), core, LASER_CORE_ALPHA)
        }
    }

    /**
     * The arcs an armed laser throws off its side: each a jagged thread from a point along it out to up to its
     * [Temper.arcReach], lasting [ARC_LASTS] ticks, as many as its length and [Temper.arcsABlock] make.
     */
    private fun arcs(
        pose: Matrix4fc, buffer: VertexConsumer, start: Vec3, end: Vec3, colour: Rgba, temper: Temper, wavering: Long,
        gameTime: Long, cameraFromOrigin: Vec3,
    ) {
        if (temper.arcsABlock == 0.0) return
        val random = Random(wavering xor (gameTime / ARC_LASTS) * ARC_MIXER)
        val expected = start.distanceTo(end) * temper.arcsABlock
        val count = expected.toInt() + if (random.nextDouble() < expected % 1.0) 1 else 0
        val along = end.subtract(start).normalize()
        val across = if (abs(along.y) < MOSTLY_UPRIGHT) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
        val right = along.cross(across).normalize()
        val up = right.cross(along).normalize()
        val thread = colour.lerp(WHITE, ARC_WHITENESS)
        repeat(count) {
            val root = start.lerp(end, random.nextDouble())
            val angle = random.nextDouble() * TURN
            val outward = right.scale(cos(angle)).add(up.scale(sin(angle)))
            val reach = temper.arcReach * (ARC_SHORTEST + (1.0 - ARC_SHORTEST) * random.nextDouble())
            val points = List(ARC_KINKS + 1) { kink ->
                val share = kink.toDouble() / ARC_KINKS
                val jag = if (kink == 0) Vec3.ZERO else Vec3(random.nextDouble() - 0.5, random.nextDouble() - 0.5, random.nextDouble() - 0.5).scale(reach * ARC_JAG)
                root.add(outward.scale(reach * share)).add(along.scale((random.nextDouble() - 0.5) * reach * ARC_DRIFT * share)).add(jag)
            }
            for ((from, to) in points.zipWithNext()) {
                val threadSide = sideFacing(from, to, cameraFromOrigin) ?: continue
                ribbon(pose, buffer, from, to, threadSide.scale(ARC_GLOW_HALF_WIDTH), colour, ARC_GLOW_ALPHA)
                ribbon(pose, buffer, from, to, threadSide.scale(ARC_CORE_HALF_WIDTH), thread, ARC_CORE_ALPHA)
            }
        }
    }

    private fun flares(
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        points: List<Vec3>,
        colour: Rgba,
        shimmer: Float,
        cameraFromOrigin: Vec3,
    ) {
        val flare = colour.lerp(WHITE, CORE_WHITENESS).let { Rgba(it.red, it.green, it.blue, FLARE_ALPHA * shimmer) }
        for (point in points) {
            poseStack.pushPose()
            poseStack.translate(point.x, point.y, point.z)
            AddedLight.halo(collector, poseStack, cameraFromOrigin.subtract(point), flare, FLARE_RADIUS, AgeRenderTypes.lightThroughFog)
            poseStack.popPose()
        }
    }

    /** Where [segment] starts and ends, from the corner of the block drawing it at [origin]. */
    private fun endsOf(segment: BeamSegment, origin: Vec3): Pair<Vec3, Vec3> {
        val direction = Vec3(segment.direction.stepX.toDouble(), segment.direction.stepY.toDouble(), segment.direction.stepZ.toDouble())
        val start = Vec3.atCenterOf(segment.from).subtract(origin).add(direction.scale(segment.shiftedStart.toDouble()))
        return start to start.add(direction.scale(segment.length.toDouble()))
    }

    /**
     * A ribbon from [start] to [end], [halfWidth] out each side: [alpha] down the middle and none at the edges, wound
     * both ways so it shows from either side.
     */
    private fun ribbon(pose: Matrix4fc, buffer: VertexConsumer, start: Vec3, end: Vec3, halfWidth: Vec3, colour: Rgba, alpha: Float) {
        fun vertex(at: Vec3, vertexAlpha: Float) {
            buffer.addVertex(pose, at.x.toFloat(), at.y.toFloat(), at.z.toFloat()).setColor(colour.red, colour.green, colour.blue, vertexAlpha)
        }
        fun quad(nearSide: Vec3, farSide: Vec3) {
            val corners = listOf(start.add(nearSide) to 0f, end.add(nearSide) to 0f, end.add(farSide) to alpha, start.add(farSide) to alpha)
            for (winding in listOf(corners, corners.reversed())) {
                vertex(winding[0].first, winding[0].second); vertex(winding[1].first, winding[1].second); vertex(winding[2].first, winding[2].second)
                vertex(winding[0].first, winding[0].second); vertex(winding[2].first, winding[2].second); vertex(winding[3].first, winding[3].second)
            }
        }
        quad(halfWidth, Vec3.ZERO)
        quad(halfWidth.reverse(), Vec3.ZERO)
    }

    private val WHITE = Rgba(1f, 1f, 1f)
    private const val TURN = 2.0 * Math.PI

    /** How long a laser's waver holds before it moves, and how long the pieces it is drawn in are. */
    private const val WAVERS_EVERY = 2L
    private const val WAVER_PIECE = 0.5

    /** An arc: how long it lasts, its kinks, how much of its reach its shortest takes, and how it jags and drifts. */
    private const val ARC_LASTS = 2L
    private const val ARC_KINKS = 4
    private const val ARC_SHORTEST = 0.4
    private const val ARC_JAG = 0.35
    private const val ARC_DRIFT = 0.6
    private const val ARC_WHITENESS = 0.75f
    private const val ARC_CORE_HALF_WIDTH = 0.012
    private const val ARC_CORE_ALPHA = 0.9f
    private const val ARC_GLOW_HALF_WIDTH = 0.045
    private const val ARC_GLOW_ALPHA = 0.4f

    private const val MOSTLY_UPRIGHT = 0.9
    private const val FLICKER_MIXER = -0x61c8_8646_80b5_83ebL
    private const val SEGMENT_MIXER = 0x5851_f42d_4c95_7f2dL
    private const val WAVER_MIXER = 0x1405_7b7e_f767_814fL
    private const val ARC_MIXER = -0x3c1c_9e1d_3c4b_6a51L
}

/** A block entity's beam and nothing else: the emitter's laser. */
class BeamRenderer<T> : BlockEntityRenderer<T, BeamRenderState> where T : BlockEntity, T : ShinesABeam {

    override fun createRenderState(): BeamRenderState = BeamRenderState()

    override fun extractRenderState(
        shining: T,
        state: BeamRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(shining, state, partialTicks, cameraPosition, breakProgress)
        BeamDrawing.extract(shining, shining.level, state, partialTicks)
    }

    override fun submit(state: BeamRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        BeamDrawing.submit(state, poseStack, collector, camera.pos)
    }

    /** A beam reaches well past its block, so it is drawn whether or not that block is in view. */
    override fun shouldRenderOffScreen(): Boolean = true
}
