package co.voik.agesandtheart.locomotion.client

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.state.level.CameraRenderState

/** What the companion draws over the level with no block or entity to draw it from, at the untranslated pose about [view]. */
object LevelOverlays {
    @JvmStatic
    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, view: CameraRenderState) {
        val camera = view.pos
        CarHints.submit(poseStack, collector, view)
        CarDetections.submit(poseStack, collector, camera)
        LooseAnchorGhost.submit(poseStack, collector, camera)
        WireBeingStrung.submitGhost(poseStack, collector, camera)
        RailSupportGhosts.submit(poseStack, collector, camera)
        BeneathTrackGhosts.submit(poseStack, collector, camera)
        CatchConeGhost.submit(poseStack, collector, camera)
    }
}
