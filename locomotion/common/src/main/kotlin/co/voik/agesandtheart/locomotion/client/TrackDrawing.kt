package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.RailSpot
import co.voik.agesandtheart.locomotion.track.RailsDrawn
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackBeam
import co.voik.agesandtheart.locomotion.track.TrackJoint
import co.voik.agesandtheart.locomotion.track.TrackShape
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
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

/** A joint of a track as it is drawn, and the light on it. */
class TrackPiece(at: Vec3, right: Vec3, up: Vec3, val light: Int) : TrackJoint(at, right, up)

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

/** Track drawn beam by beam as [TrackShape] has it. */
object TrackDrawing {

    fun piecesOf(track: Track, level: Level): List<TrackPiece> {
        return TrackShape.placesAlong(track).map { pieceAt(track, it, level) }
    }

    /** [track] as it is drawn [along] it. */
    fun pieceAt(track: Track, along: Double, level: Level): TrackPiece {
        val joint = TrackShape.jointAt(track, along)
        return TrackPiece(joint.at, joint.right, joint.up, LightCoordsUtil.getLightCoords(level, BlockPos.containing(joint.at)))
    }

    /** How far below the track's line the middles of rails at [gauge] are drawn, for a car held as [hold] or none. */
    fun railDropOf(gauge: Gauge, hold: Hold?): Double = RailsDrawn.of(gauge, hold).drop

    /**
     * [pieces] turned so their rails lie flat against a car held beside them as [mounting] holds it, facing [besideFacing]
     * as its pose does, rather than as the track's right was carried up to them.
     */
    fun facingACarBeside(pieces: List<TrackPiece>, mounting: Mounting, besideFacing: Direction?): List<TrackPiece> = pieces.map { piece ->
        val (right, up) = TrackShape.facingACarBeside(piece, mounting, besideFacing)
        TrackPiece(piece.at, right, up, piece.light)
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
        TrackShape.forEachBeam(pieces, gauge, hold) { beam ->
            val from = beam.from.subtract(origin)
            val to = beam.to.subtract(origin)
            Boxes.beam(pose, buffer, from, to, beam.side, beam.thick, pieces[beam.near].light, pieces[beam.far].light, colour)
        }
    }

    /** The edges of the whole of a span drawn as [submit] draws it, as vanilla outlines the block aimed at. */
    fun submitOutline(pieces: List<TrackPiece>, gauge: Gauge, hold: Hold?, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val minecraft = Minecraft.getInstance()
        val lineWidth = minecraft.gameRenderer.gameRenderState().windowRenderState.appropriateLineWidth
        fun outlined(renderType: RenderType, colour: Int, width: Float) = collector.submitCustomGeometry(poseStack, renderType) { pose, buffer ->
            TrackShape.forEachBeam(pieces, gauge, hold) { beam -> edgesOf(beam, origin, colour, width, pose, buffer) }
        }
        if (minecraft.options.highContrastBlockOutline().get()) {
            outlined(RenderTypes.secondaryBlockOutline(), BEHIND_HIGH_CONTRAST, WIDE_LINE)
            outlined(RenderTypes.linesDepthBias(), HIGH_CONTRAST_OUTLINE, lineWidth)
        } else {
            val isImproved = minecraft.gameRenderer.useImprovedTransparency()
            outlined(if (isImproved) RenderTypes.linesTranslucentNoDepthWrite() else RenderTypes.linesTranslucent(), OUTLINE, lineWidth)
        }
    }

    /** The four edges along [beam], and those round its ends where nothing carries it on. */
    private fun edgesOf(beam: TrackBeam, origin: Vec3, colour: Int, width: Float, pose: PoseStack.Pose, buffer: VertexConsumer) {
        val onward = beam.to.subtract(beam.from).normalize()
        val across = beam.side.scale(beam.thick / 2)
        val rise = beam.side.cross(onward).scale(beam.thick / 2)
        val corners = listOf(across.add(rise), across.subtract(rise), across.reverse().subtract(rise), rise.subtract(across))
        val from = beam.from.subtract(origin)
        val to = beam.to.subtract(origin)
        fun edge(start: Vec3, end: Vec3) {
            val way = end.subtract(start).normalize()
            for (point in listOf(start, end)) {
                buffer.addVertex(pose, point.x.toFloat(), point.y.toFloat(), point.z.toFloat())
                    .setColor(colour)
                    .setNormal(pose, way.x.toFloat(), way.y.toFloat(), way.z.toFloat())
                    .setLineWidth(width)
            }
        }
        for ((index, corner) in corners.withIndex()) {
            edge(from.add(corner), to.add(corner))
            if (!beam.standsAlone) continue
            val next = corners[(index + 1) % corners.size]
            edge(from.add(corner), from.add(next))
            edge(to.add(corner), to.add(next))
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
            rails.tieDrop - TrackShape.TIE_THICKNESS / 2 - MARK_THICKNESS / 2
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

    /** The outline of a span aimed at, as vanilla draws a block's: its colours and widths, plain and in high contrast. */
    private const val OUTLINE = 0x66000000
    private const val HIGH_CONTRAST_OUTLINE = 0xFF57FFE1.toInt()
    private const val BEHIND_HIGH_CONTRAST = 0xFF000000.toInt()
    private const val WIDE_LINE = 7.0f
}
