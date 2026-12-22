package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.ball.BeneathTrackItem
import co.voik.agesandtheart.locomotion.ball.BeneathTrackPlacing
import co.voik.agesandtheart.locomotion.body.Aim
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.Level
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/** Where a block set beneath track could go while a player holds one, a ghost block in each free cell beneath gravity track, the one aimed at solid. */
object BeneathTrackGhosts {
    private var workedOutAt = Long.MIN_VALUE
    private var shown: Pair<List<BeneathTrackPlacing.Free>, BeneathTrackPlacing.Free?> = emptyList<BeneathTrackPlacing.Free>() to null

    private fun workedOut(level: Level): Pair<List<BeneathTrackPlacing.Free>, BeneathTrackPlacing.Free?> {
        if (level.gameTime == workedOutAt) return shown
        workedOutAt = level.gameTime
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player
        val isHoldingOne = player != null && InteractionHand.entries.any { player.getItemInHand(it).item is BeneathTrackItem }
        shown = if (player == null || !isHoldingOne) emptyList<BeneathTrackPlacing.Free>() to null else {
            val aim = Aim.of(player)
            val free = BeneathTrackPlacing.freeNear(aim, LinesSeen.networkIn(level), level)
            val hit = minecraft.hitResult?.takeIf { it.type == HitResult.Type.BLOCK }
            free to BeneathTrackPlacing.aimedAmong(free, aim, hit?.location?.distanceTo(player.eyePosition))
        }
        return shown
    }

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val level = Minecraft.getInstance().level ?: return
        val (free, aimed) = workedOut(level)
        if (free.isEmpty()) return
        for (look in listOf(TrackLook.GHOST, TrackLook.LAID)) {
            val drawn = free.filter { (it === aimed) == (look == TrackLook.LAID) }
            if (drawn.isEmpty()) continue
            collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
                for (place in drawn) Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, place.marker.move(camera.reverse()), look.colour)
            }
        }
    }
}
