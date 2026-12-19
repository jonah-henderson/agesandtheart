package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.track.Axis
import co.voik.agesandtheart.locomotion.track.SpanFault
import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class TrackAnchorRenderState : BlockEntityRenderState() {
    var spans: List<GhostSpan> = emptyList()
    var ghost: Ghost? = null
    var marker: TurningMarker? = null
    var origin: Vec3 = Vec3.ZERO
}

/**
 * The spans an anchor begins, drawn with it, wherever they reach, and red where they cannot be ridden. The anchor being laid
 * from draws the ghost of what the next click would lay, and the anchor being turned shows how it is aimed and rolled.
 */
class TrackAnchorRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<TrackAnchorBlockEntity, TrackAnchorRenderState> {

    /** Each span's pieces as last measured, when their light was read, and whether it can be ridden. */
    private class Measured(val pieces: List<TrackPiece>, val lightReadAt: Long, val isWrong: Boolean)

    private val measured = WeakHashMap<Track, Measured>()

    override fun createRenderState() = TrackAnchorRenderState()

    override fun extractRenderState(
        anchor: TrackAnchorBlockEntity,
        state: TrackAnchorRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(anchor, state, partialTicks, cameraPosition, breakProgress)
        val level = anchor.level ?: return
        state.origin = Vec3.atLowerCornerOf(anchor.blockPos)
        state.spans = LinesSeen.spansFrom(level, anchor.blockPos).map { (link, track) ->
            val drawn = measuredOf(track, level)
            GhostSpan(link.style, drawn.pieces, TrackLook.of(isGhost = false, isWrong = drawn.isWrong))
        }
        state.ghost = TrackLayingView.ghost?.takeIf { it.from == anchor.blockPos }
        val marker = TrackLayingView.turningMarker(level)
        val drawsTheMarker = marker != null && (marker.anchor == anchor.blockPos || state.ghost?.newAnchor == marker.anchor)
        state.marker = marker.takeIf { drawsTheMarker }
    }

    private fun measuredOf(track: Track, level: Level): Measured {
        val known = measured[track]
        val isFresh = known != null && level.gameTime - known.lightReadAt in 0..<LIGHT_KEPT_FOR
        if (known != null && isFresh) return known
        val isWrong = known?.isWrong ?: SpanFault.of(track).isNotEmpty()
        return Measured(TrackDrawing.piecesOf(track, level), level.gameTime, isWrong).also { measured[track] = it }
    }

    override fun submit(state: TrackAnchorRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        for (span in state.spans) TrackDrawing.submit(span.pieces, span.style, state.origin, poseStack, collector, span.look)
        state.ghost?.let { submitGhost(it, state.origin, poseStack, collector) }
        state.marker?.let { submitMarker(it, state.origin, poseStack, collector) }
    }

    private fun submitGhost(ghost: Ghost, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        for (span in ghost.spans) TrackDrawing.submit(span.pieces, span.style, origin, poseStack, collector, span.look)
        val look = TrackLook.of(isGhost = true, isWrong = ghost.isWrong)
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
            ghost.newAnchor?.let { newAnchor ->
                val box = AABB(newAnchor).move(origin.reverse()).deflate(ANCHOR_INSET)
                Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, box, look.colour)
            }
            for (corners in ghost.blockedCars) {
                Boxes.solid(pose, buffer, LightCoordsUtil.FULL_BRIGHT, LightCoordsUtil.FULL_BRIGHT, corners.map { it.subtract(origin) }, TrackLook.GHOST_WRONG.colour)
            }
        }
    }

    /** A rod along the way the anchor is aimed, and a bar across it as it is rolled; the one the keys turn drawn bright. */
    private fun submitMarker(marker: TurningMarker, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val centre = Vec3.atCenterOf(marker.anchor).subtract(origin)
        val aim = marker.aim
        val levelRight = (if (abs(aim.y) > NEARLY_UPRIGHT) NORTH else aim.cross(UPRIGHT)).normalize()
        val levelUp = levelRight.cross(aim)
        val right = levelRight.scale(cos(marker.roll)).subtract(levelUp.scale(sin(marker.roll)))
        val isAiming = marker.axis == Axis.YAW || marker.axis == Axis.PITCH
        val light = LightCoordsUtil.FULL_BRIGHT
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(TrackLook.LAID)) { pose, buffer ->
            val aimColour = if (isAiming) AIM_TURNED else AIM_RESTING
            val rollColour = if (marker.axis == Axis.ROLL) ROLL_TURNED else ROLL_RESTING
            Boxes.beam(pose, buffer, centre.subtract(aim.scale(ROD_BEHIND)), centre.add(aim.scale(ROD_AHEAD)), right, ROD_THICKNESS, light, light, aimColour)
            Boxes.beam(pose, buffer, centre.subtract(right.scale(BAR_HALF)), centre.add(right.scale(BAR_HALF)), aim, BAR_THICKNESS, light, light, rollColour)
        }
    }

    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = VIEW_DISTANCE

    private companion object {
        const val LIGHT_KEPT_FOR = 20L

        /** As far off as a car on the track is seen. */
        const val VIEW_DISTANCE = 512

        const val ANCHOR_INSET = 5.0 / 16
        const val ROD_BEHIND = 0.3
        const val ROD_AHEAD = 1.4
        const val ROD_THICKNESS = 0.08
        const val BAR_HALF = 0.7
        const val BAR_THICKNESS = 0.06
        const val NEARLY_UPRIGHT = 0.999

        val AIM_TURNED = 0xFFFFD24A.toInt()
        val AIM_RESTING = 0xFF8A7430.toInt()
        val ROLL_TURNED = 0xFF4AD8FF.toInt()
        val ROLL_RESTING = 0xFF2E7588.toInt()

        val UPRIGHT = Vec3(0.0, 1.0, 0.0)
        val NORTH = Vec3(0.0, 0.0, -1.0)
    }
}
