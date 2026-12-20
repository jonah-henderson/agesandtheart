package co.voik.agesandtheart.locomotion.client

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.world.phys.Vec3

/**
 * The ghost of an anchor the next click would place with nothing being laid, which has no block to be drawn from: drawn
 * over the level, from the camera at [submit]'s untranslated pose.
 */
object LooseAnchorGhost {
    @JvmStatic
    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        val ghost = TrackLayingView.ghost ?: return
        val isLoose = ghost.newAnchor != null && ghost.newAnchor == ghost.from
        if (!isLoose) return
        TrackAnchorRenderer.submitGhost(ghost, camera, poseStack, collector)
        TrackLayingView.turningMarker(level)?.takeIf { it.anchor == ghost.from }?.let {
            TrackAnchorRenderer.submitMarker(it, camera, poseStack, collector)
        }
    }
}
