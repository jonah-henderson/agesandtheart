package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.RailSpot
import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.renderer.SubmitNodeCollection
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.feature.CustomFeatureRenderer
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.resources.model.ModelBakery
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/** A joint of a track as it is drawn: where its middle is, which way is right and up there, and the light on it. */
class TrackPiece(val at: Vec3, val right: Vec3, val up: Vec3, val light: Int)

/** How track is drawn: laid or a ghost of track to be laid, and whether something about it is wrong. */
enum class TrackLook(val colour: Int, val isGhost: Boolean) {
    LAID(Boxes.WHITE, false),
    LAID_WRONG(0xFFFF6060.toInt(), false),
    GHOST(0x90FFFFFF.toInt(), true),
    GHOST_WRONG(0x90FF4040.toInt(), true),

    /** A transfer: a logical joining of two ends of track, not rails. */
    TRANSFER(0x80B060FF.toInt(), true),

    /** The branch a ball's rider will take at the next switch. */
    WAY_AHEAD(0xC0FFD24A.toInt(), true),

    /** The way the last ball off its track flew, and that way where a held catch cone would catch it. */
    FLIGHT(0xA0FFFFFF.toInt(), true),
    FLIGHT_CAUGHT(0xC040FF60.toInt(), true),
    ;

    companion object {
        fun of(isGhost: Boolean, isWrong: Boolean): TrackLook = when {
            isGhost && isWrong -> GHOST_WRONG
            isGhost -> GHOST
            isWrong -> LAID_WRONG
            else -> LAID
        }
    }
}

/**
 * Track drawn as its rails, thicker for a short way at each anchor, where they are clamped; and between two of them a tie
 * every few pieces: through them where a car hangs, beneath where one stands, and through them where no car rides yet.
 * Gravity track has a rib about its ball instead, from rail to rail around the outside.
 */
object TrackDrawing {

    fun piecesOf(track: Track, level: Level): List<TrackPiece> {
        val count = ceil(track.length / PIECE_LENGTH).toInt().coerceAtLeast(1)
        return (0..count).map { piece -> pieceAt(track, track.length * piece / count, level) }
    }

    /** [track] as it is drawn [along] it. */
    fun pieceAt(track: Track, along: Double, level: Level): TrackPiece {
        val at = track.pointAt(along)
        val toward = track.towardAt(along)
        val levelRight = track.rightAt(along)
        val levelUp = levelRight.cross(toward)
        val roll = track.rollAt(along)
        val right = levelRight.scale(cos(roll)).subtract(levelUp.scale(sin(roll)))
        val up = levelUp.scale(cos(roll)).add(levelRight.scale(sin(roll)))
        return TrackPiece(at, right, up, LightCoordsUtil.getLightCoords(level, BlockPos.containing(at)))
    }

    /** How far below the track's line the middles of rails at [gauge] are drawn, for a car held as [hold] or none. */
    fun railDropOf(gauge: Gauge, hold: Hold?): Double = RailsDrawn.of(gauge, hold).drop

    /**
     * [pieces] turned so their rails lie flat against a car held beside them as [mounting] holds it, facing [besideFacing]
     * as its pose does, rather than as the track's right was carried up to them.
     */
    fun facingACarBeside(pieces: List<TrackPiece>, mounting: Mounting, besideFacing: Direction?): List<TrackPiece> = pieces.map { piece ->
        val toward = piece.up.cross(piece.right)
        val carUp = if (toward.y >= 0) toward else toward.reverse()
        val carFacing = Track.perpendicularTo(carUp, besideFacing?.unitVec3 ?: piece.right)
        val carRight = carFacing.cross(carUp)
        val rail = mounting.rail
        // The car's own x is its right, y its up and z its back.
        val towardTheRails = carRight.scale(rail.stepX.toDouble()).add(carUp.scale(rail.stepY.toDouble())).subtract(carFacing.scale(rail.stepZ.toDouble()))
        val across = Track.perpendicularTo(toward, toward.cross(towardTheRails))
        TrackPiece(piece.at, across, towardTheRails.reverse(), piece.light)
    }

    /**
     * [pieces] with rails at [gauge], ridden by a car held as [hold] if any is, drawn from [origin], where the pose stack stands,
     * looking as [look] says, and where laid in [texture] if one is given.
     */
    fun submit(
        pieces: List<TrackPiece>,
        gauge: Gauge,
        hold: Hold?,
        origin: Vec3,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        look: TrackLook = TrackLook.LAID,
        texture: Identifier? = null,
    ) {
        val renderType = if (texture != null && !look.isGhost) RenderTypes.entitySolid(texture) else renderTypeFor(look, gauge)
        collector.submitCustomGeometry(poseStack, renderType) { pose, buffer -> draw(pieces, gauge, hold, origin, look.colour, pose, buffer) }
    }

    /**
     * Vanilla's cracks at [stage] over the whole of a span drawn as [submit] draws it, a block of them to a block of track. They
     * go where vanilla's own go on a solid block, after it and with the solid things: as custom geometry they would be sorted
     * with the translucent, which improved transparency draws another way.
     */
    fun submitCracks(
        pieces: List<TrackPiece>,
        gauge: Gauge,
        hold: Hold?,
        stage: Int,
        origin: Vec3,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
    ) {
        val afterTheTrack = collector.order(1) as? SubmitNodeCollection ?: return
        val cracks = CustomFeatureRenderer.Submit(poseStack.last().copy(), ModelBakery.DESTROY_TYPES[stage]) { pose, buffer ->
            draw(pieces, gauge, hold, origin, Boxes.WHITE, pose, SheetedDecalTextureGenerator(buffer, pose, 1.0f))
        }
        afterTheTrack.solid.submit(cracks)
    }

    /** The boxes [pieces] are drawn as: rails, what ties them together and the clamps at their ends. */
    private fun draw(
        pieces: List<TrackPiece>,
        gauge: Gauge,
        hold: Hold?,
        origin: Vec3,
        colour: Int,
        pose: PoseStack.Pose,
        buffer: VertexConsumer,
    ) {
        val rails = RailsDrawn.of(gauge, hold)
        fun at(piece: TrackPiece, across: Double, down: Double) =
            piece.at.add(piece.right.scale(across)).subtract(piece.up.scale(down)).subtract(origin)
        fun at(piece: TrackPiece, rail: RailSpot) = at(piece, rail.across, rails.drop - rail.up)
        pieces.zipWithNext().forEachIndexed { index, (from, to) ->
            for (rail in gauge.rails) {
                Boxes.beam(pose, buffer, at(from, rail), at(to, rail), from.right, gauge.thickness, from.light, to.light, colour)
            }
            val hasATie = gauge.hasTwoRails && index % PIECES_TO_A_TIE == 0
            if (hasATie && gauge.isGravity) {
                val onward = to.at.subtract(from.at).normalize()
                for ((start, end) in ribAbout(gauge).zipWithNext()) {
                    Boxes.beam(pose, buffer, at(from, start), at(from, end), onward, TIE_THICKNESS, from.light, from.light, colour)
                }
            } else if (hasATie) {
                val onward = to.at.subtract(from.at).normalize()
                val left = at(from, -rails.tieHalfLength, rails.tieDrop)
                Boxes.beam(pose, buffer, left, left.add(from.right.scale(2 * rails.tieHalfLength)), onward, TIE_THICKNESS, from.light, from.light, colour)
            }
        }
        if (pieces.size < 2) return
        for ((end, next) in listOf(pieces[0] to pieces[1], pieces.last() to pieces[pieces.size - 2])) {
            val inward = next.at.subtract(end.at).normalize().scale(CLAMP_HALF_LENGTH)
            for (rail in gauge.rails) {
                val clampedAt = at(end, rail)
                Boxes.beam(pose, buffer, clampedAt, clampedAt.add(inward), end.right, gauge.thickness * CLAMP_THICKENS_BY, end.light, end.light, colour)
            }
        }
    }

    /**
     * Chevrons painted along [pieces] of a one-way span with rails at [gauge], ridden by a car held as [hold] if any is,
     * pointing the way it runs: toward the pieces' end where [toItsEnd], else back toward their start. They lie on the
     * sleepers between two rails, or along the top of a single rail.
     */
    fun submitOneWayMarks(
        pieces: List<TrackPiece>,
        gauge: Gauge,
        hold: Hold?,
        toItsEnd: Boolean,
        origin: Vec3,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
    ) {
        if (pieces.size < 2) return
        val rails = RailsDrawn.of(gauge, hold)
        val down = if (gauge.hasTwoRails) {
            rails.tieDrop - TIE_THICKNESS / 2 - MARK_THICKNESS / 2
        } else {
            rails.drop - gauge.rails.maxOf(RailSpot::up) - gauge.thickness / 2 - MARK_THICKNESS / 2
        }
        val halfWide = if (gauge.hasTwoRails) gauge.railsApart / 2 * MARK_SHARE_BETWEEN_RAILS else MARK_HALF_WIDE_ON_ONE_RAIL
        val segments = pieces.size - 1
        val marked = (0..<segments).filter { it % PIECES_TO_A_MARK == 1 }.ifEmpty { listOf(segments / 2) }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(ONE_WAY_PAINT)) { pose, buffer ->
            for (index in marked) {
                val from = pieces[index]
                val to = pieces[index + 1]
                val onward = to.at.subtract(from.at).normalize().scale(if (toItsEnd) 1.0 else -1.0)
                val middle = from.at.add(to.at).scale(0.5).subtract(from.up.scale(down)).subtract(origin)
                val tip = middle.add(onward.scale(MARK_LENGTH / 2))
                for (side in listOf(-1.0, 1.0)) {
                    val tail = middle.subtract(onward.scale(MARK_LENGTH / 2)).add(from.right.scale(side * halfWide))
                    Boxes.beam(pose, buffer, tail, tip, from.up, MARK_THICKNESS, from.light, to.light, TrackLook.LAID.colour)
                }
            }
        }
    }

    /**
     * Arrows over [pieces] of a one-way span, for the track view: bright, unlit, standing over the track along its up, pointing
     * toward the pieces' end where [toItsEnd], else back toward their start.
     */
    fun submitOneWayArrows(pieces: List<TrackPiece>, toItsEnd: Boolean, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        if (pieces.size < 2) return
        val segments = pieces.size - 1
        val marked = (0..<segments).filter { it % PIECES_TO_AN_ARROW == PIECES_TO_AN_ARROW / 2 }.ifEmpty { listOf(segments / 2) }
        val light = LightCoordsUtil.FULL_BRIGHT
        collector.submitCustomGeometry(poseStack, RenderTypes.entityTranslucent(ARROW_PAINT)) { pose, buffer ->
            for (index in marked) {
                val from = pieces[index]
                val to = pieces[index + 1]
                val onward = to.at.subtract(from.at).normalize().scale(if (toItsEnd) 1.0 else -1.0)
                val middle = from.at.add(to.at).scale(0.5).add(from.up.scale(ARROW_ABOVE)).subtract(origin)
                val tip = middle.add(onward.scale(ARROW_LENGTH / 2))
                Boxes.beam(pose, buffer, middle.subtract(onward.scale(ARROW_LENGTH / 2)), tip, from.up, ARROW_THICKNESS, light, light, ARROW_COLOUR)
                for (side in listOf(-1.0, 1.0)) {
                    val barb = tip.subtract(onward.scale(ARROW_HEAD_LENGTH)).add(from.right.scale(side * ARROW_HEAD_HALF_WIDE))
                    Boxes.beam(pose, buffer, barb, tip, from.up, ARROW_THICKNESS, light, light, ARROW_COLOUR)
                }
            }
        }
    }

    /**
     * The points of a gravity track's rib, a round hoop just outside its rails about the ball's middle: under the ball from
     * a little past one lower rail to a little past the other, or the whole way round where there are rails over it too.
     */
    private fun ribAbout(gauge: Gauge): List<RailSpot> {
        val ballMiddle = Gauge.BALL_DIAMETER / 2
        val radius = ballMiddle + gauge.thickness + TIE_THICKNESS / 2
        val hasRailsOver = gauge.rails.maxOf(RailSpot::up) > ballMiddle
        val from = if (hasRailsOver) -PI else -OPEN_RIB_REACH
        val to = if (hasRailsOver) PI else OPEN_RIB_REACH
        return (0..RIB_PIECES).map { piece ->
            // Round from the bottom, as an angle off straight down.
            val angle = from + (to - from) * piece / RIB_PIECES
            RailSpot(radius * sin(angle), ballMiddle - radius * cos(angle))
        }
    }

    /** How track at [gauge] is drawn where it has no look of its own: gravity track in cinnabar, car track in deepslate, what is no track in plain white tinted by its look. */
    fun renderTypeFor(look: TrackLook, gauge: Gauge? = null): RenderType {
        val texture = when {
            look in PLAIN_LOOKS -> ARROW_PAINT
            gauge?.isGravity == true -> GRAVITY_TRACK
            else -> TRACK
        }
        return if (look.isGhost) RenderTypes.entityTranslucent(texture) else RenderTypes.entitySolid(texture)
    }

    private val PLAIN_LOOKS = setOf(TrackLook.TRANSFER, TrackLook.WAY_AHEAD, TrackLook.FLIGHT, TrackLook.FLIGHT_CAUGHT)

    /** How far below the track's line rails at a gauge are drawn, and their ties, for a car held as [hold] or none. */
    private class RailsDrawn(val drop: Double, val tieDrop: Double, val tieHalfLength: Double) {
        companion object {
            fun of(gauge: Gauge, hold: Hold?): RailsDrawn {
                val railsHalfApart = gauge.railsApart / 2
                if (gauge.isGravity) return RailsDrawn(drop = 0.0, tieDrop = 0.0, tieHalfLength = railsHalfApart)
                // A car standing rides on top of its rails, on sleepers beneath them; one hanging is held about them.
                return when (hold) {
                    Hold.STANDING -> RailsDrawn(
                        drop = gauge.thickness / 2,
                        tieDrop = gauge.thickness + TIE_THICKNESS / 2,
                        tieHalfLength = railsHalfApart + SLEEPER_OVERHANG,
                    )
                    Hold.HANGING, Hold.BESIDE, null -> RailsDrawn(drop = 0.0, tieDrop = 0.0, tieHalfLength = railsHalfApart)
                }
            }
        }
    }

    private val TRACK: Identifier = Identifier.withDefaultNamespace("textures/block/polished_deepslate.png")
    private val GRAVITY_TRACK: Identifier = Identifier.withDefaultNamespace("textures/block/polished_cinnabar.png")

    private val ONE_WAY_PAINT: Identifier = Identifier.withDefaultNamespace("textures/block/calcite.png")

    /** A one-way span's chevrons: one to so many pieces, how long and thick each is, and how wide, between two rails or on one. */
    private const val PIECES_TO_A_MARK = 3

    /** The track view's arrows over a one-way span: one to so many pieces, how high over the track, and their size and colour. */
    private val ARROW_PAINT: Identifier = Identifier.withDefaultNamespace("textures/block/white_concrete.png")
    private const val PIECES_TO_AN_ARROW = 6
    private const val ARROW_ABOVE = 0.7
    private const val ARROW_LENGTH = 0.8
    private const val ARROW_HEAD_LENGTH = 0.3
    private const val ARROW_HEAD_HALF_WIDE = 0.25
    private const val ARROW_THICKNESS = 0.07
    private val ARROW_COLOUR = 0xD0FFB030.toInt()
    private const val MARK_LENGTH = 0.3
    private const val MARK_THICKNESS = 0.03
    private const val MARK_SHARE_BETWEEN_RAILS = 0.5
    private const val MARK_HALF_WIDE_ON_ONE_RAIL = 0.12

    private const val PIECE_LENGTH = 1.0
    private const val TIE_THICKNESS = 0.1
    private const val SLEEPER_OVERHANG = 0.3
    private const val PIECES_TO_A_TIE = 3

    /** How many straight pieces a gravity track's rib is drawn in, and how far round from the bottom an open track's reaches. */
    private const val RIB_PIECES = 24
    private const val OPEN_RIB_REACH = PI / 3

    /** How far a clamp reaches along its track from the anchor, each way, and how much thicker it is than the rail. */
    private const val CLAMP_HALF_LENGTH = 0.2
    private const val CLAMP_THICKENS_BY = 1.6
}
