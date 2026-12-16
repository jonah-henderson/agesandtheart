package co.voik.agesandtheart.client

import co.voik.agesandtheart.optics.Beam
import co.voik.agesandtheart.optics.AimedRun
import co.voik.agesandtheart.optics.BeamSegment
import co.voik.agesandtheart.optics.LightPulse
import co.voik.agesandtheart.optics.LightRun
import co.voik.agesandtheart.optics.CarriedLight
import co.voik.agesandtheart.optics.CarriesLight
import co.voik.agesandtheart.optics.OpticalConduitBlock
import co.voik.agesandtheart.optics.ShinesABeam
import co.voik.agesandtheart.optics.TakesBeams
import net.minecraft.core.BlockPos
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4fc
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

open class BeamRenderState : BlockEntityRenderState() {
    var segments: List<BeamSegment> = emptyList()
    var diffuseCones: List<DiffuseCone> = emptyList()
    var animationTime: Float = 0f
    var gameTime: Long = 0L

    /** The arms of the conduits carrying light this block draws, each from a conduit's centre to a side it joins. */
    var carriedArms: List<Pair<Vec3, Vec3>> = emptyList()
    var carriedColour: Int = 0
    var carriedStrength: Int = 1
}

/**
 * A run of diffuse light as a cone: from [from] to [to], from block corner it is drawn at, its radii, how it fades, and
 * how [bright] it is for the light it carries.
 */
class DiffuseCone(
    val from: Vec3, val to: Vec3, val radiusFrom: Double, val radiusTo: Double, val lightAtTheEnd: Float, val tint: Int,
    val bright: Float = 1f,
)

/**
 * A beam, segment by segment, as light added over what is behind it ([AgeRenderTypes.lightThroughFogOverWater]).
 *
 * A laser is a white-hot core inside a glow of its colour, each a tube whose faces fade as they turn edge-on to the
 * camera, so it is soft-edged and the same from every side; it shimmers a little, glows flat on a face it leaves or
 * meets, and flares wherever it turns. Armed by arc crystal it flickers harder, wavers along its length and now and then
 * throws an arc off its side; burning, it wavers more in a wider, whiter glow and arcs often. A collector's diffuse light
 * is a faint cone, as a slide carousel's throw is: spreading and fading where it reaches nothing that takes it, drawn in
 * onto what does, and a straight shaft where it is turned on its way. Light carried through conduits is a plain laser down
 * each, however it was armed, drawn before the conduits' glass so the glass lies over it; a network's conduits flicker
 * together.
 *
 * How strong a beam is shows too ([Strength]): below a full light it is faint and flickers, and each full light more,
 * up to five, draws it wider, brighter and whiter.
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

    /** Diffuse light: how wide it leaves the dish, how much it spreads a block, what it is drawn in to, and how far it reaches. */
    private const val DIFFUSE_LEAVES_AT = 0.35
    private const val DIFFUSE_SPREADS = 0.08
    private const val DIFFUSE_DRAWN_IN_TO = 0.18
    private const val DIFFUSE_REACH = 16.0
    private const val DIFFUSE_BRIGHTNESS = 1.5f
    private const val DIFFUSE_KEPT_AT_A_TAKER = 0.8f

    /** Below this the camera is looking straight along a segment, which then has no width to turn toward it. */
    private const val END_ON = 1.0e-6

    fun extract(shining: ShinesABeam, level: Level?, state: BeamRenderState, partialTicks: Float) {
        // A beam is kept by where it is in the world, so one saved on a block since carried off, as a contraption of
        // Create's carries it, is not this block's to draw.
        val startsHere = shining.path.segments.firstOrNull()?.from == state.blockPos
        state.segments = if (startsHere) shining.path.segments else emptyList()
        val gameTime = level?.gameTime ?: 0L
        state.animationTime = Math.floorMod(gameTime, ANIMATION_CYCLE).toFloat() + partialTicks
        state.gameTime = gameTime
        state.diffuseCones = level?.let { diffuseConesOf(state.segments, it, state.blockPos, gameTime) }.orEmpty()
    }

    /**
     * Each diffuse run as a cone. A run that another carries on from is a straight shaft; the last spreads and fades where
     * what it ends against takes no light, and is drawn in onto what does.
     */
    private fun diffuseConesOf(
        segments: List<BeamSegment>, level: Level, drawnAt: BlockPos, gameTime: Long,
    ): List<DiffuseCone> {
        val origin = Vec3.atLowerCornerOf(drawnAt)
        val diffuse = segments.filter { it.diffuse }
        val starts = diffuse.map { endsOf(it, origin).first }
        return diffuse.map { segment ->
            val (start, end) = endsOf(segment, origin)
            val isCarriedOn = starts.any { it.distanceToSqr(end) < END_ON }
            val beyond = BlockPos.containing(origin.add(end).add(Vec3.atLowerCornerOf(segment.direction.unitVec3i).scale(MIDDLE)))
            val endsAtATaker = level.getBlockEntity(beyond) is TakesBeams
            val strength = Strength.of(segment)
            val bright = strength.brightness * (1f - strength.flickerAt(gameTime, segmentSeed(segment)))
            val leavesAt = DIFFUSE_LEAVES_AT * strength.widthScale
            when {
                isCarriedOn -> DiffuseCone(start, end, leavesAt, leavesAt, 1f, segment.colour, bright)
                endsAtATaker -> DiffuseCone(
                    start, end, leavesAt, DIFFUSE_DRAWN_IN_TO, DIFFUSE_KEPT_AT_A_TAKER, segment.colour, bright,
                )
                else -> {
                    val spread = leavesAt + segment.length * DIFFUSE_SPREADS
                    val fading = (1.0 - segment.length / DIFFUSE_REACH).coerceAtLeast(0.0).toFloat()
                    DiffuseCone(start, end, leavesAt, spread, fading, segment.colour, bright)
                }
            }
        }
    }

    fun submit(state: BeamRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, cameraPosition: Vec3) {
        if (state.segments.isEmpty()) return
        val origin = Vec3.atLowerCornerOf(state.blockPos)
        val cameraFromOrigin = cameraPosition.subtract(origin)
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFogOverWater) { pose, buffer ->
            for (segment in state.segments) {
                val (start, end) = endsOf(segment, origin)
                val colour = Rgba.of(segment.colour)
                if (!segment.diffuse) {
                    val temper = Temper.of(segment)
                    val strength = Strength.of(segment)
                    val wavering = segmentSeed(segment)
                    val flicker = strength.flickerAt(state.gameTime, wavering)
                    val shimmer = shimmerAt(state.animationTime, temper, state.gameTime) - flicker
                    laserBody(
                        pose.pose(), buffer, start, end, colour, shimmer, temper, wavering, state.gameTime, cameraFromOrigin,
                        strength,
                    )
                    arcs(pose.pose(), buffer, start, end, colour, temper, wavering, state.gameTime, cameraFromOrigin)
                }
            }
        }
        for (cone in state.diffuseCones) {
            LightCones.submit(
                poseStack, collector, cone.from, cone.to, cone.radiusFrom, cone.radiusTo, cone.tint,
                DIFFUSE_BRIGHTNESS * cone.bright, cone.lightAtTheEnd,
            )
        }
        for (segment in state.segments.filterNot { it.diffuse }) {
            val (start, end) = endsOf(segment, origin)
            val travelling = Vec3.atLowerCornerOf(segment.direction.unitVec3i)
            val strength = Strength.of(segment)
            val flicker = strength.flickerAt(state.gameTime, segmentSeed(segment))
            val shimmer = shimmerAt(state.animationTime, Temper.of(segment), state.gameTime) - flicker
            val ends = listOf(
                LaserEnd(start, travelling.takeIf { liesOnASurface(start, segment.direction) }),
                LaserEnd(end, travelling.reverse().takeIf { liesOnASurface(end, segment.direction) }),
            )
            endGlows(poseStack, collector, ends, Rgba.of(segment.colour), shimmer, cameraFromOrigin, strength)
        }
    }

    fun extractCarried(carrying: CarriesLight, level: Level?, state: BeamRenderState, partialTicks: Float) {
        val gameTime = level?.gameTime ?: 0L
        state.animationTime = Math.floorMod(gameTime, ANIMATION_CYCLE).toFloat() + partialTicks
        state.gameTime = gameTime
        val carried = carrying.carried
        state.carriedColour = carried?.colour ?: 0
        state.carriedStrength = carried?.strength ?: 1
        state.carriedArms = if (carried == null || level == null) emptyList() else carriedArmsOf(carried, level, state.blockPos)
    }

    private fun carriedArmsOf(carried: CarriedLight, level: Level, drawnAt: BlockPos): List<Pair<Vec3, Vec3>> {
        val origin = Vec3.atLowerCornerOf(drawnAt)
        return carried.conduits.flatMap { conduit ->
            val conduitState = level.getBlockState(conduit)
            if (conduitState.block !is OpticalConduitBlock) return@flatMap emptyList()
            val centre = Vec3.atCenterOf(conduit).subtract(origin)
            Direction.entries.filter { conduitState.getValue(OpticalConduitBlock.joinedProperty(it)) }
                .map { joined -> centre to centre.add(Vec3.atLowerCornerOf(joined.unitVec3i).scale(MIDDLE)) }
        }
    }

    /** The light [state]'s block draws in the conduits it carries through, as a plain laser down each arm. */
    fun submitCarried(state: BeamRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, cameraPosition: Vec3) {
        if (state.carriedArms.isEmpty()) return
        val cameraFromOrigin = cameraPosition.subtract(Vec3.atLowerCornerOf(state.blockPos))
        val colour = Rgba.of(state.carriedColour)
        val strength = Strength.of(state.carriedStrength)
        val flicker = strength.flickerAt(state.gameTime, state.blockPos.asLong())
        val shimmer = shimmerAt(state.animationTime, Temper.PLAIN, state.gameTime) - flicker
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFog) { pose, buffer ->
            for ((from, to) in state.carriedArms) {
                laserBody(
                    pose.pose(), buffer, from, to, colour, shimmer, Temper.PLAIN, wavering = 0L, state.gameTime, cameraFromOrigin,
                    strength,
                )
            }
        }
    }

    /**
     * A pulse of light in a beam or a conduit, as whoever rides one is seen ([LightPulseRenderer]): a thick bright length
     * of laser [along] the way it is going and behind it, flaring at its head, with [cameraFromIt] the camera from there.
     */
    fun submitPulse(poseStack: PoseStack, collector: SubmitNodeCollector, along: Vec3, colour: Rgba, cameraFromIt: Vec3) {
        val head = along.scale(PULSE_LENGTH * MIDDLE)
        val tail = head.reverse()
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFogOverWater) { pose, buffer ->
            laserBody(pose.pose(), buffer, tail, head, colour, 1f, Temper.PLAIN, wavering = 0L, gameTime = 0L, cameraFromIt, PULSE)
        }
        val ends = listOf(LaserEnd(head, null), LaserEnd(Vec3.ZERO, null))
        endGlows(poseStack, collector, ends, colour, shimmer = 1f, cameraFromIt, PULSE)
    }

    /**
     * The way whoever rides light would take where it divides at [at], lit up from there toward [way]: a bright length of
     * laser, and a flare leaning into it, which is seen from inside a conduit too. The nearer it is, the brighter.
     */
    fun submitWayAhead(
        poseStack: PoseStack, collector: SubmitNodeCollector, at: Vec3, way: Direction, colour: Rgba, cameraFromOrigin: Vec3,
    ) {
        val farOff = (at.length() / LightPulse.SHOWN_WITHIN).coerceIn(0.0, 1.0).toFloat()
        val strength = Strength(WAY_WIDTH, brightness = WAY_BRIGHTNESS * (1f - farOff * WAY_DIMS_BY), WAY_WHITENESS, flicker = 0f)
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFogOverWater) { pose, buffer ->
            laserBody(
                pose.pose(), buffer, at, at.add(way.unitVec3), colour, 1f, Temper.PLAIN, wavering = 0L, gameTime = 0L, cameraFromOrigin,
                strength,
            )
        }
        endGlows(poseStack, collector, listOf(LaserEnd(at.add(way.unitVec3.scale(WAY_LEANS)), null)), colour, shimmer = 1f, cameraFromOrigin, strength)
    }

    private const val WAY_WIDTH = 1.6
    private const val WAY_BRIGHTNESS = 1.8f
    private const val WAY_WHITENESS = 0.3f

    /** How much of its brightness it lacks when first shown, and how far its flare leans, in blocks: within a conduit's walls. */
    private const val WAY_DIMS_BY = 0.85f
    private const val WAY_LEANS = 0.2

    private val PULSE = Strength(widthScale = 1.9, brightness = 1.6f, extraWhiteness = 0.2f, flicker = 0f)
    private const val PULSE_LENGTH = 1.1

    /** One end of a laser, and the way out of the face it lies on, where it lies on one. */
    private class LaserEnd(val at: Vec3, val outOfTheFace: Vec3?)

    /**
     * Whether [point], travelled along [direction], lies on a surface rather than in the open: a block's face, or a
     * receiver's inner surface, set in from its receiving face.
     */
    private fun liesOnASurface(point: Vec3, direction: Direction): Boolean {
        val along = when (direction.axis) {
            Direction.Axis.X -> point.x
            Direction.Axis.Y -> point.y
            Direction.Axis.Z -> point.z
        }
        val travelled = along * direction.axisDirection.step
        val pastTheLastFace = travelled - floor(travelled)
        val isOnAFace = abs(along - Math.round(along)) < ON_A_FACE
        val isOnAReceiversSurface = abs(pastTheLastFace - Beam.RECEIVER_SURFACE_INSET) < ON_A_FACE
        return isOnAFace || isOnAReceiversSurface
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
            fun of(run: LightRun): Temper = when {
                run.burns -> BURNING
                run.harm > 0f -> ARMED
                else -> PLAIN
            }
        }
    }

    /**
     * How strong a beam shows: drawn [widthScale] as wide, [brightness] as bright, [extraWhiteness] nearer white at its
     * core, and dimming by up to [flicker] at random.
     */
    private class Strength(
        val widthScale: Double,
        val brightness: Float,
        val extraWhiteness: Float,
        val flicker: Float,
    ) {
        /** How far it dims at [gameTime], held for [FLICKERS_EVERY] ticks, apart from other beams by [seed]. */
        fun flickerAt(gameTime: Long, seed: Long): Float {
            if (flicker == 0f) return 0f
            return flicker * Random(seed xor (gameTime / FLICKERS_EVERY) * WEAK_FLICKER_MIXER).nextFloat()
        }

        companion object {
            /** Below a full light: faint, thin, and flickering. */
            private val WEAK = Strength(widthScale = 0.75, brightness = 0.45f, extraWhiteness = 0f, flicker = 0.35f)

            /** One for each full light, from one to [BeamSegment.MOST_STRENGTH_SHOWN]. */
            private val STAGES = (1..BeamSegment.MOST_STRENGTH_SHOWN).map { fullLights ->
                val above = fullLights - 1
                Strength(
                    widthScale = 1.0 + WIDER_A_STAGE * above,
                    brightness = 1f + BRIGHTER_A_STAGE * above,
                    extraWhiteness = WHITER_A_STAGE * above,
                    flicker = 0f,
                )
            }

            val FULL: Strength = STAGES.first()

            fun of(run: LightRun): Strength = of(run.strength)

            fun of(fullLights: Int): Strength = if (fullLights <= 0) WEAK else STAGES[fullLights.coerceAtMost(STAGES.size) - 1]

            private const val WIDER_A_STAGE = 0.25
            private const val BRIGHTER_A_STAGE = 0.15f
            private const val WHITER_A_STAGE = 0.06f
            private const val FLICKERS_EVERY = 2L
            private const val WEAK_FLICKER_MIXER = 0x2545_f491_4f6c_dd1dL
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
        if (start.distanceToSqr(end) < END_ON) return
        val shimmer = shimmerAt(animationTime, Temper.PLAIN, gameTime = 0L)
        collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFogOverWater) { pose, buffer ->
            laserBody(pose.pose(), buffer, start, end, colour, shimmer, Temper.PLAIN, wavering = 0L, gameTime = 0L, cameraFromOrigin)
        }
        endGlows(poseStack, collector, listOf(LaserEnd(start, null), LaserEnd(end, null)), colour, shimmer, cameraFromOrigin)
    }

    /**
     * Lasers lying any way, as [runs] in the world, drawn as a beam's segments are: the pose is the camera's, at [camera],
     * [partialTicks] into the tick at [gameTime]. [seed] keeps one laser's waver and arcs apart from another's.
     */
    fun submitAimed(
        poseStack: PoseStack, collector: SubmitNodeCollector, runs: List<AimedRun>, camera: Vec3, gameTime: Long, partialTicks: Float, seed: Long,
    ) {
        val animationTime = Math.floorMod(gameTime, ANIMATION_CYCLE).toFloat() + partialTicks
        for ((place, run) in runs.withIndex()) {
            val start = run.start.subtract(camera)
            val end = run.end.subtract(camera)
            if (start.distanceToSqr(end) < END_ON) continue
            val colour = Rgba.of(run.colour)
            val temper = Temper.of(run)
            val strength = Strength.of(run)
            val wavering = (seed + place) * SEGMENT_MIXER
            val shimmer = shimmerAt(animationTime, temper, gameTime) - strength.flickerAt(gameTime, wavering)
            collector.submitCustomGeometry(poseStack, AgeRenderTypes.lightThroughFogOverWater) { pose, buffer ->
                laserBody(pose.pose(), buffer, start, end, colour, shimmer, temper, wavering, gameTime, Vec3.ZERO, strength)
                arcs(pose.pose(), buffer, start, end, colour, temper, wavering, gameTime, Vec3.ZERO)
            }
            endGlows(poseStack, collector, listOf(LaserEnd(start, run.leaves), LaserEnd(end, run.meets)), colour, shimmer, Vec3.ZERO, strength)
        }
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
     * A laser's glow and core from [start] to [end], as [tube]s. An armed one is drawn in short pieces, each joint pushed
     * off the line by up to its [Temper.waver] and moved afresh every [WAVERS_EVERY] ticks, its ends held where it leaves
     * and lands.
     */
    private fun laserBody(
        pose: Matrix4fc, buffer: VertexConsumer, start: Vec3, end: Vec3, colour: Rgba, shimmer: Float,
        temper: Temper, wavering: Long, gameTime: Long, cameraFromOrigin: Vec3, strength: Strength = Strength.FULL,
    ) {
        val (right, up) = acrossOf(end.subtract(start).normalize())
        val core = colour.lerp(WHITE, (temper.coreWhiteness + strength.extraWhiteness).coerceAtMost(MOST_WHITENESS))
        val glowHalfWidth = temper.glowHalfWidth * strength.widthScale
        val coreHalfWidth = LASER_CORE_HALF_WIDTH * strength.widthScale
        val glowAlpha = (LASER_GLOW_ALPHA * shimmer * strength.brightness).coerceIn(0f, 1f)
        val coreAlpha = (LASER_CORE_ALPHA * strength.brightness).coerceAtMost(1f)
        val joints = if (temper.waver == 0.0) listOf(start, end) else {
            val pieces = ceil(start.distanceTo(end) / WAVER_PIECE).toInt().coerceAtLeast(1)
            val random = Random(wavering xor (gameTime / WAVERS_EVERY) * WAVER_MIXER)
            List(pieces + 1) { joint ->
                val onTheLine = start.lerp(end, joint.toDouble() / pieces)
                val isAnEnd = joint == 0 || joint == pieces
                val pushed = right.scale(random.nextDouble() * 2.0 - 1.0).add(up.scale(random.nextDouble() * 2.0 - 1.0))
                if (isAnEnd) onTheLine else onTheLine.add(pushed.scale(temper.waver))
            }
        }
        for ((from, to) in joints.zipWithNext()) {
            tube(pose, buffer, from, to, right, up, glowHalfWidth, colour, glowAlpha, cameraFromOrigin)
            tube(pose, buffer, from, to, right, up, coreHalfWidth, core, coreAlpha, cameraFromOrigin)
        }
    }

    /**
     * A tube of light from [from] to [to], [radius] round, its rings laid on [right] and [up]: each face as bright as it
     * is square to the camera and fading toward edge-on, seen from inside and out, so the two walls a sightline crosses
     * add to [alpha] down the middle and nothing at the edge. From inside it, where only whoever rides it looks from, it
     * is a faint haze, or it would be all they saw.
     */
    private fun tube(
        pose: Matrix4fc, buffer: VertexConsumer, from: Vec3, to: Vec3, right: Vec3, up: Vec3, radius: Double,
        colour: Rgba, alpha: Float, cameraFromOrigin: Vec3,
    ) {
        val seen = if (isAround(cameraFromOrigin, from, to, radius)) alpha * KEPT_FROM_INSIDE else alpha
        fun outward(step: Int): Vec3 {
            val angle = TURN * step / TUBE_SIDES
            return right.scale(cos(angle)).add(up.scale(sin(angle)))
        }
        fun vertex(centre: Vec3, normal: Vec3) {
            val at = centre.add(normal.scale(radius))
            val toCamera = cameraFromOrigin.subtract(at).normalize()
            val facing = abs(normal.dot(toCamera)).toFloat()
            val vertexAlpha = seen * EACH_WALL * (EDGE_ON_KEEPS + (1f - EDGE_ON_KEEPS) * facing)
            buffer.addVertex(pose, at.x.toFloat(), at.y.toFloat(), at.z.toFloat()).setColor(colour.red, colour.green, colour.blue, vertexAlpha)
        }
        for (step in 0..<TUBE_SIDES) {
            val one = outward(step)
            val next = outward(step + 1)
            vertex(from, one); vertex(to, one); vertex(to, next)
            vertex(from, one); vertex(to, next); vertex(from, next)
            vertex(to, next); vertex(to, one); vertex(from, one)
            vertex(from, next); vertex(to, next); vertex(from, one)
        }
    }

    /** Whether a tube from [from] to [to], [radius] round, is around [point] or as good as. */
    private fun isAround(point: Vec3, from: Vec3, to: Vec3, radius: Double): Boolean {
        val run = to.subtract(from)
        val along = (point.subtract(from).dot(run) / run.lengthSqr()).coerceIn(0.0, 1.0)
        return point.distanceToSqr(from.add(run.scale(along))) < (radius + AROUND_WITHIN) * (radius + AROUND_WITHIN)
    }

    /** Two directions square to [along] and to each other. */
    private fun acrossOf(along: Vec3): Pair<Vec3, Vec3> {
        val across = if (abs(along.y) < MOSTLY_UPRIGHT) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
        val right = along.cross(across).normalize()
        return right to right.cross(along).normalize()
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
        val (right, up) = acrossOf(along)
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

    /**
     * The light at a laser's ends: where one lies on a face, a glow spread flat on it and a small flare lifted clear of
     * it, so the block cuts neither; elsewhere, where it turns, a flare.
     */
    private fun endGlows(
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        ends: List<LaserEnd>,
        colour: Rgba,
        shimmer: Float,
        cameraFromOrigin: Vec3,
        strength: Strength = Strength.FULL,
    ) {
        fun lit(alpha: Float) = (alpha * shimmer * strength.brightness).coerceIn(0f, 1f)
        fun toward(whiteness: Float, alpha: Float) =
            colour.lerp(WHITE, whiteness + strength.extraWhiteness).let { Rgba(it.red, it.green, it.blue, lit(alpha)) }
        val flare = toward(CORE_WHITENESS, FLARE_ALPHA)
        val spread = toward(SPLASH_WHITENESS, SPLASH_ALPHA)
        val sized = strength.widthScale
        fun haloAt(point: Vec3, facing: Vec3, light: Rgba, radius: Double) {
            poseStack.pushPose()
            poseStack.translate(point.x, point.y, point.z)
            AddedLight.halo(collector, poseStack, facing, light, radius, AgeRenderTypes.lightThroughFogOverWater)
            poseStack.popPose()
        }
        for (end in ends) {
            val outOfTheFace = end.outOfTheFace
            if (outOfTheFace == null) {
                haloAt(end.at, cameraFromOrigin.subtract(end.at), flare, FLARE_RADIUS * sized)
            } else {
                haloAt(end.at.add(outOfTheFace.scale(OFF_THE_FACE)), outOfTheFace, spread, SPLASH_RADIUS * sized)
                val lifted = end.at.add(outOfTheFace.scale(LIFTED_FLARE_RADIUS * sized))
                haloAt(lifted, cameraFromOrigin.subtract(lifted), flare, LIFTED_FLARE_RADIUS * sized)
            }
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

    /** The whitest a laser's core gets, so even the strongest keeps a trace of its colour. */
    private const val MOST_WHITENESS = 0.95f
    private const val TURN = 2.0 * Math.PI

    /** A laser's tube: its sides, each wall's share of its light, and what a wall edge-on to the camera keeps. */
    private const val TUBE_SIDES = 12
    private const val EACH_WALL = 0.5f
    private const val EDGE_ON_KEEPS = 0.1f

    /** What a tube keeps of its light to whoever looks from inside it, and how near one counts as inside, in blocks. */
    private const val KEPT_FROM_INSIDE = 0.12f
    private const val AROUND_WITHIN = 0.1

    /** The glow a laser spreads on a face it lies on, lifted off it by a hair, and the smaller flare held clear of it. */
    private const val SPLASH_RADIUS = 0.34
    private const val SPLASH_ALPHA = 0.55f
    private const val SPLASH_WHITENESS = 0.4f
    private const val OFF_THE_FACE = 0.004
    private const val LIFTED_FLARE_RADIUS = 0.12

    /** How near a block boundary an end is to lie on its face. */
    private const val ON_A_FACE = 1.0e-3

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
        if (shining is CarriesLight) BeamDrawing.extractCarried(shining, shining.level, state, partialTicks)
    }

    override fun submit(state: BeamRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        BeamDrawing.submit(state, poseStack, collector, camera.pos)
        BeamDrawing.submitCarried(state, poseStack, collector, camera.pos)
    }

    /** A beam reaches well past its block, so it is drawn whether or not that block is in view. */
    override fun shouldRenderOffScreen(): Boolean = true
}

/** What a receiver or capacitor draws: the light its network carries, where it is the one drawing it. */
class CarriedLightRenderer<T> : BlockEntityRenderer<T, BeamRenderState> where T : BlockEntity, T : CarriesLight {

    override fun createRenderState(): BeamRenderState = BeamRenderState()

    override fun extractRenderState(
        carrying: T,
        state: BeamRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(carrying, state, partialTicks, cameraPosition, breakProgress)
        BeamDrawing.extractCarried(carrying, carrying.level, state, partialTicks)
    }

    override fun submit(state: BeamRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        BeamDrawing.submitCarried(state, poseStack, collector, camera.pos)
    }

    /** The conduits it draws in reach well past its block. */
    override fun shouldRenderOffScreen(): Boolean = true
}
