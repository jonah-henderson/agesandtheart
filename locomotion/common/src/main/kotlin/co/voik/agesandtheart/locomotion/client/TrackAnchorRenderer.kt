package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackStyle
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.WeakHashMap

class TrackAnchorRenderState : BlockEntityRenderState() {
    var spans: List<Pair<TrackStyle, List<TrackPiece>>> = emptyList()
    var origin: Vec3 = Vec3.ZERO
}

/** The spans an anchor begins, drawn with it, wherever they reach. */
class TrackAnchorRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<TrackAnchorBlockEntity, TrackAnchorRenderState> {

    /** Each span's pieces as last measured, and when their light was read. */
    private class Measured(val pieces: List<TrackPiece>, val lightReadAt: Long)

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
        state.spans = LinesSeen.spansFrom(level, anchor.blockPos).map { (link, track) -> link.style to piecesOf(track, level) }
    }

    private fun piecesOf(track: Track, level: Level): List<TrackPiece> {
        val known = measured[track]
        val isFresh = known != null && level.gameTime - known.lightReadAt in 0..<LIGHT_KEPT_FOR
        if (known != null && isFresh) return known.pieces
        return TrackDrawing.piecesOf(track, level).also { measured[track] = Measured(it, level.gameTime) }
    }

    override fun submit(state: TrackAnchorRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        for ((style, pieces) in state.spans) TrackDrawing.submit(pieces, style, state.origin, poseStack, collector)
    }

    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = VIEW_DISTANCE

    private companion object {
        const val LIGHT_KEPT_FOR = 20L

        /** As far off as a car on the track is seen. */
        const val VIEW_DISTANCE = 512
    }
}
