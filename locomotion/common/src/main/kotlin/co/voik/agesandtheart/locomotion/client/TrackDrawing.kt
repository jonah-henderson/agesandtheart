package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Rails
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackStyle
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderType
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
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

/** Track drawn as its rails, and between two of them a tie every few pieces: above them where a car hangs, beneath where one stands. */
object TrackDrawing {

    fun piecesOf(track: Track, level: Level): List<TrackPiece> {
        val count = ceil(track.length / PIECE_LENGTH).toInt().coerceAtLeast(1)
        return (0..count).map { piece ->
            val along = track.length * piece / count
            val at = track.pointAt(along)
            val toward = track.towardAt(along)
            val levelRight = toward.cross(UPRIGHT).normalize()
            val levelUp = levelRight.cross(toward)
            val roll = track.rollAt(along)
            val right = levelRight.scale(cos(roll)).subtract(levelUp.scale(sin(roll)))
            val up = levelUp.scale(cos(roll)).add(levelRight.scale(sin(roll)))
            TrackPiece(at, right, up, LightCoordsUtil.getLightCoords(level, BlockPos.containing(at)))
        }
    }

    /** [pieces] built as [style], drawn from [origin], where the pose stack stands, looking as [look] says. */
    fun submit(
        pieces: List<TrackPiece>,
        style: TrackStyle,
        origin: Vec3,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        look: TrackLook = TrackLook.LAID,
    ) {
        val rails = RailsDrawn.of(style)
        val colour = look.colour
        collector.submitCustomGeometry(poseStack, renderTypeFor(look)) { pose, buffer ->
            pieces.zipWithNext().forEachIndexed { index, (from, to) ->
                fun at(piece: TrackPiece, across: Double, down: Double) =
                    piece.at.add(piece.right.scale(across)).subtract(piece.up.scale(down)).subtract(origin)
                for (across in rails.across) {
                    Boxes.beam(pose, buffer, at(from, across, rails.drop), at(to, across, rails.drop), from.right, rails.thickness, from.light, to.light, colour)
                }
                val hasATie = rails.across.size > 1 && index % PIECES_TO_A_TIE == 0
                if (hasATie) {
                    val onward = to.at.subtract(from.at).normalize()
                    val tieDrop = if (style.hold == Hold.STANDING) rails.thickness + TIE_THICKNESS / 2 else 0.0
                    val left = at(from, -rails.tieHalfLength, tieDrop)
                    Boxes.beam(pose, buffer, left, left.add(from.right.scale(2 * rails.tieHalfLength)), onward, TIE_THICKNESS, from.light, from.light, colour)
                }
            }
        }
    }

    fun renderTypeFor(look: TrackLook): RenderType = if (look.isGhost) RenderTypes.entityTranslucent(TRACK) else RenderTypes.entitySolid(TRACK)

    /** How a style's rails are drawn: how far to the right of the track's line each is, how thick, and how far below it. */
    private class RailsDrawn(val across: List<Double>, val thickness: Double, val drop: Double, val tieHalfLength: Double) {
        companion object {
            fun of(style: TrackStyle): RailsDrawn {
                val thickness = when (style.rails) {
                    Rails.ONE -> MONORAIL_THICKNESS
                    Rails.TWO -> RAIL_THICKNESS
                }
                val across = when (style.rails) {
                    Rails.ONE -> listOf(0.0)
                    Rails.TWO -> listOf(-RAILS_APART / 2, RAILS_APART / 2)
                }
                // A car standing rides on top of its rails; one hanging is held about them.
                val drop = if (style.hold == Hold.STANDING) thickness / 2 else 0.0
                val tieHalfLength = if (style.hold == Hold.STANDING) SLEEPER_HALF_LENGTH else RAILS_APART / 2
                return RailsDrawn(across, thickness, drop, tieHalfLength)
            }
        }
    }

    private val UPRIGHT = Vec3(0.0, 1.0, 0.0)
    private val TRACK: Identifier = Identifier.withDefaultNamespace("textures/block/polished_deepslate.png")

    private const val PIECE_LENGTH = 1.0
    const val RAILS_APART = 0.9
    const val MONORAIL_THICKNESS = 0.3
    private const val RAIL_THICKNESS = 0.14
    private const val TIE_THICKNESS = 0.1
    private const val SLEEPER_HALF_LENGTH = 0.75
    private const val PIECES_TO_A_TIE = 3
}
