package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.DockBlock
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.track.Axis
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.SpanFault
import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.Direction
import net.minecraft.resources.Identifier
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

    /** Where it holds its track, from its block's corner, while the block is shown; null while it is not. */
    var shownHolding: Vec3? = null

    /** The way a dock's platform lies, while it is shown. */
    var platformSide: Direction? = null
}

/**
 * The spans an anchor begins, drawn with it, wherever they reach, and red where they cannot be ridden. The anchor itself is
 * only the clamp its spans draw, and its block and the transfers it begins are shown, with a rod to where it holds its
 * track, only to a player holding track, a transfer or an anchor. The anchor being laid from draws the ghost of what the next click would lay, and the anchor being
 * turned shows how it is aimed and rolled.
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
        val lines = LinesSeen.linesIn(level)
        val isShown = Minecraft.getInstance().player?.let { TrackAnchorBlock.isShownTo(it, anchor.blockState) } == true
        val transfers = if (isShown) LinesSeen.transfersFrom(level, anchor.blockPos) else emptyList()
        state.spans = LinesSeen.spansFrom(level, anchor.blockPos).map { (link, track) ->
            val drawn = measuredOf(track, level)
            val ridden = lines.firstNotNullOfOrNull { line -> line.legs.firstOrNull { link.from.anchor in it.route && link.to.anchor in it.route } }
            GhostSpan(link.gauge, ridden?.mounting?.hold, drawn.pieces, TrackLook.of(isGhost = false, isWrong = drawn.isWrong))
        } + transfers.map { across ->
            GhostSpan(Gauge.ONE_RAIL, null, TrackDrawing.piecesOf(across, level), TrackLook.of(isGhost = false, isWrong = false))
        }
        state.shownHolding = if (isShown) LinesSeen.networkIn(level).pointOf(anchor.blockPos).subtract(state.origin) else null
        state.platformSide = if (isShown) DockBlock.exitSideOf(anchor.blockState) else null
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
        for (span in state.spans) TrackDrawing.submit(span.pieces, span.gauge, span.hold, state.origin, poseStack, collector, span.look)
        state.shownHolding?.let { submitBlock(it, state.platformSide, state.lightCoords, poseStack, collector) }
        state.ghost?.let { submitGhost(it, state.origin, poseStack, collector) }
        state.marker?.let { submitMarker(it, state.origin, poseStack, collector) }
    }

    /** The anchor's block, a tongue toward a dock's platform, and a rod from it to where it holds its track. */
    private fun submitBlock(holding: Vec3, platformSide: Direction?, light: Int, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val middle = Vec3(0.5, 0.5, 0.5)
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(ANCHOR_TEXTURE)) { pose, buffer ->
            Boxes.box(pose, buffer, light, AABB(middle, middle).inflate(ANCHOR_HALF))
            platformSide?.let { side ->
                val tongueEnd = middle.add(side.unitVec3.scale(TONGUE_REACH))
                Boxes.box(pose, buffer, light, AABB(middle, tongueEnd).inflate(TONGUE_HALF))
            }
            val isMoved = holding.distanceToSqr(middle) > NOT_MOVED
            val isUpright = abs(holding.subtract(middle).normalize().y) > NEARLY_UPRIGHT
            val side = if (isUpright) NORTH else UPRIGHT
            if (isMoved) Boxes.beam(pose, buffer, middle, holding, side, HOLDING_ROD_THICKNESS, light, light, Boxes.WHITE)
        }
    }

    private fun submitGhost(ghost: Ghost, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        for (span in ghost.spans) TrackDrawing.submit(span.pieces, span.gauge, span.hold, origin, poseStack, collector, span.look)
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
        val centre = marker.at.subtract(origin)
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

    companion object {
        private const val LIGHT_KEPT_FOR = 20L

        private val ANCHOR_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/iron_block.png")
        private const val ANCHOR_HALF = 3.0 / 16
        private const val TONGUE_REACH = 0.45
        private const val TONGUE_HALF = 1.5 / 16
        private const val NOT_MOVED = 1.0e-6
        private const val HOLDING_ROD_THICKNESS = 0.05

        /** As far off as a car on the track is seen. */
        private const val VIEW_DISTANCE = 512

        private const val ANCHOR_INSET = 5.0 / 16
        private const val ROD_BEHIND = 0.3
        private const val ROD_AHEAD = 1.4
        private const val ROD_THICKNESS = 0.08
        private const val BAR_HALF = 0.7
        private const val BAR_THICKNESS = 0.06
        private const val NEARLY_UPRIGHT = 0.999

        private val AIM_TURNED = 0xFFFFD24A.toInt()
        private val AIM_RESTING = 0xFF8A7430.toInt()
        private val ROLL_TURNED = 0xFF4AD8FF.toInt()
        private val ROLL_RESTING = 0xFF2E7588.toInt()

        private val UPRIGHT = Vec3(0.0, 1.0, 0.0)
        private val NORTH = Vec3(0.0, 0.0, -1.0)
    }
}
