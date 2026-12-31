package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.LevelBeingDrawn
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.state.level.CameraRenderState

/** What the companion draws over the player's level with no block or entity to draw it from. */
object LevelOverlays {
    /** At the untranslated pose about [view]; nothing where a linking panel is drawing another level. */
    @JvmStatic
    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, view: CameraRenderState) {
        if (!LevelBeingDrawn.isThePlayersOwn()) return
        val camera = view.pos
        CarHints.submit(poseStack, collector, view)
        TrackObstructions.submit(poseStack, collector, camera)
        ScenerySeen.submit(poseStack, collector, camera)
        CarDetections.submit(poseStack, collector, camera)
        LooseAnchorGhost.submit(poseStack, collector, camera)
        WireBeingStrung.submitGhost(poseStack, collector, camera)
        RailSupportGhosts.submit(poseStack, collector, camera)
        BeneathTrackGhosts.submit(poseStack, collector, camera)
        BogeyAimSeen.submitGhost(poseStack, collector, camera)
        CatchConeGhost.submit(poseStack, collector, camera)
    }
}
