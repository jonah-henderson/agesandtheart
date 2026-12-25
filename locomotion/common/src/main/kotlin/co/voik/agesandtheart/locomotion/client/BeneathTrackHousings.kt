package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.ball.DetectedBall
import co.voik.agesandtheart.locomotion.ball.DetectorBlock
import co.voik.agesandtheart.locomotion.ball.GravityBall
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.optics.SlottedCrystal
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A length of a housing as drawn, in world coordinates, [thick] square to [across]. */
class HousingBar(val from: Vec3, val to: Vec3, val across: Vec3, val thick: Double)

/**
 * A booster's or detector's housing about the ball's track, in world coordinates: its frame, in [frameTexture]; its marks, a
 * booster's strips, in [marksTexture]; and a detector's lamp, lit or not and tinted [lampColour].
 */
class HousingShown(
    val frame: List<HousingBar>,
    val frameTexture: Identifier,
    val marks: List<HousingBar>,
    val marksTexture: Identifier,
    val areMarksLit: Boolean,
    val lamp: AABB?,
    val lampTexture: Identifier,
    val lampColour: Int,
    val isLampLit: Boolean,
    val light: Int,
)

/**
 * The housings of the boosters and detectors set beneath gravity track, drawn about the track itself at the ball's own size, the
 * block beneath only what redstone meets: a booster is a pair of collars under the ball at either end of the stretch it works,
 * joined along, in gold, with strips across it, lit while it pushes; a detector is a hoop right round the ball, in iron,
 * with a lamp at its top, lit while a ball is felt, in the colour of any crystal in its slot. A stem joins each to its block.
 */
object BeneathTrackHousings {

    private const val COLLAR_RADIUS = GravityBall.RADIUS + 0.28
    private const val COLLAR_REACH = PI * 0.4
    private const val COLLAR_PIECES = 10
    private const val HOOP_RADIUS = GravityBall.RADIUS + 0.32
    private const val HOOP_PIECES = 28
    private const val FRAME_THICK = 0.14
    private const val MARK_THICK = 0.1
    private const val STRIPS = 3
    private const val STRIP_REACH = PI * 0.3
    private const val STRIP_PIECES = 6
    private const val LAMP_HALF = 0.22
    private const val STEM_THICK = 0.18

    private val GOLD: Identifier = Identifier.withDefaultNamespace("textures/block/gold_block.png")
    private val IRON: Identifier = Identifier.withDefaultNamespace("textures/block/iron_block.png")
    private val LIT_MARKS: Identifier = Identifier.withDefaultNamespace("textures/block/redstone_block.png")
    private val UNLIT_MARKS: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")
    private val LIT_LAMP: Identifier = Identifier.withDefaultNamespace("textures/block/redstone_lamp_on.png")
    private val UNLIT_LAMP: Identifier = Identifier.withDefaultNamespace("textures/block/redstone_lamp.png")
    private const val UNTINTED = -1

    /** How the track lies at a place along it: where its line is, its right and its up, rolled as it is. */
    private class Frame(val at: Vec3, val right: Vec3, val up: Vec3) {
        val ballMiddle: Vec3 get() = at.add(up.scale(Gauge.BALL_DIAMETER / 2))

        /** The way the track runs here. */
        val along: Vec3 get() = up.cross(right).normalize()

        /** The points of an arc [radius] from the ball's middle, reaching [reach] round either way from straight down. */
        fun arc(radius: Double, reach: Double, pieces: Int): List<Vec3> = (0..pieces).map { round(radius, -reach + 2 * reach * it / pieces) }

        /** The point [radius] from the ball's middle, [angle] round from straight down toward the right. */
        fun round(radius: Double, angle: Double): Vec3 = ballMiddle.add(right.scale(radius * sin(angle))).subtract(up.scale(radius * cos(angle)))
    }

    private fun frameAt(track: Track, along: Double, level: Level): Frame {
        val piece = TrackDrawing.pieceAt(track, along.coerceIn(0.0, track.length), level)
        return Frame(piece.at, piece.right, piece.up)
    }

    /** The housings of every booster and detector working gravity track [link], whose track is [track]. */
    fun shownOn(link: Link, track: Track, network: TrackNetwork, level: Level): List<HousingShown> {
        if (!link.gauge.isGravity) return emptyList()
        val boosters = network.boosterStretchesOn(link).map { stretch ->
            boosterShown(track, stretch.cell, stretch.from, stretch.to, stretch.booster.isPushing, level)
        }
        val detectors = network.detectorStretchesOn(link).map { (cell, stretch) -> detectorShown(track, cell, (stretch.start + stretch.endInclusive) / 2, level) }
        return boosters + detectors
    }

    private fun boosterShown(track: Track, cell: BlockPos, from: Double, to: Double, isPushing: Boolean, level: Level): HousingShown {
        val start = frameAt(track, from, level)
        val end = frameAt(track, to, level)
        val frame = mutableListOf<HousingBar>()
        for (collar in listOf(start, end)) {
            val toward = end.at.subtract(start.at).normalize()
            collar.arc(COLLAR_RADIUS, COLLAR_REACH, COLLAR_PIECES).zipWithNext().forEach { (a, b) -> frame += HousingBar(a, b, toward, FRAME_THICK) }
        }
        for (angle in listOf(-COLLAR_REACH, 0.0, COLLAR_REACH)) frame += HousingBar(start.round(COLLAR_RADIUS, angle), end.round(COLLAR_RADIUS, angle), start.right, FRAME_THICK)
        val middle = frameAt(track, (from + to) / 2, level)
        stemTo(cell, middle.round(COLLAR_RADIUS, 0.0))?.let(frame::add)
        val marks = (1..STRIPS).flatMap { strip ->
            val at = frameAt(track, from + (to - from) * strip / (STRIPS + 1), level)
            at.arc(COLLAR_RADIUS + MARK_THICK, STRIP_REACH, STRIP_PIECES).zipWithNext().map { (a, b) -> HousingBar(a, b, at.along, MARK_THICK) }
        }
        val light = LightCoordsUtil.getLightCoords(level, BlockPos.containing(middle.ballMiddle))
        return HousingShown(frame, GOLD, marks, if (isPushing) LIT_MARKS else UNLIT_MARKS, isPushing, null, UNLIT_LAMP, UNTINTED, false, light)
    }

    private fun detectorShown(track: Track, cell: BlockPos, along: Double, level: Level): HousingShown {
        val at = frameAt(track, along, level)
        val hoop = (0..HOOP_PIECES).map { at.round(HOOP_RADIUS, 2 * PI * it / HOOP_PIECES) }
        val frame = hoop.zipWithNext().map { (a, b) -> HousingBar(a, b, at.along, FRAME_THICK) }.toMutableList()
        stemTo(cell, at.round(HOOP_RADIUS, 0.0))?.let(frame::add)
        val lampAt = at.ballMiddle.add(at.up.scale(HOOP_RADIUS + LAMP_HALF))
        val state = level.getBlockState(cell)
        val isADetector = state.block is DetectorBlock
        val isLit = isADetector && state.getValue(DetectorBlock.BALL) != DetectedBall.NONE
        val colour = if (isADetector) state.getValue(SlottedCrystal.CRYSTAL).colour?.tint?.let { it or OPAQUE } ?: UNTINTED else UNTINTED
        val light = LightCoordsUtil.getLightCoords(level, BlockPos.containing(at.ballMiddle))
        return HousingShown(frame, IRON, emptyList(), UNLIT_MARKS, false, AABB(lampAt, lampAt).inflate(LAMP_HALF), if (isLit) LIT_LAMP else UNLIT_LAMP, colour, isLit, light)
    }

    /** A stem from [bottom], the housing's lowest point, down to the top of its block in [cell], where that lies below it. */
    private fun stemTo(cell: BlockPos, bottom: Vec3): HousingBar? {
        val blockTop = Vec3.atCenterOf(cell).add(0.0, 0.5, 0.0)
        if (blockTop.y >= bottom.y) return null
        return HousingBar(bottom, blockTop, Vec3(1.0, 0.0, 0.0), STEM_THICK)
    }

    fun submit(shown: List<HousingShown>, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        if (shown.isEmpty()) return
        fun bar(pose: PoseStack.Pose, buffer: com.mojang.blaze3d.vertex.VertexConsumer, bar: HousingBar, light: Int) =
            Boxes.beam(pose, buffer, bar.from.subtract(origin), bar.to.subtract(origin), bar.across, bar.thick, light, light)
        for ((texture, housings) in shown.groupBy(HousingShown::frameTexture)) {
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(texture)) { pose, buffer ->
                for (housing in housings) for (frame in housing.frame) bar(pose, buffer, frame, housing.light)
            }
        }
        for (housing in shown) {
            if (housing.marks.isNotEmpty()) {
                val light = if (housing.areMarksLit) LightCoordsUtil.FULL_BRIGHT else housing.light
                collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(housing.marksTexture)) { pose, buffer ->
                    for (mark in housing.marks) bar(pose, buffer, mark, light)
                }
            }
            val lamp = housing.lamp ?: continue
            val light = if (housing.isLampLit) LightCoordsUtil.FULL_BRIGHT else housing.light
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(housing.lampTexture)) { pose, buffer ->
                Boxes.box(pose, buffer, light, lamp.move(origin.reverse()), housing.lampColour)
            }
        }
    }

    private const val OPAQUE = 0xFF shl 24
}
