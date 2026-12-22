package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.GuyWires
import co.voik.agesandtheart.locomotion.Locomotion
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * A wire hooked at one end and not yet strung: drawn from its hook to where the player looks, the hook looked at or else
 * the block or the end of their reach, with the spool in hand and how many the wire would take beside the crosshair.
 */
object WireBeingStrung {
    val HUD_LAYER: Identifier = Locomotion.id("wire_being_strung")

    /** Where the spool is drawn from the middle of the screen, in GUI pixels, and its count from the spool. */
    private const val SPOOL_RIGHT = 8
    private const val SPOOL_DOWN = -8
    private const val COUNT_RIGHT = 17
    private const val COUNT_DOWN = 4
    private const val ENOUGH = 0xFFFFFFFF.toInt()
    private const val TOO_FEW = 0xFFFF5555.toInt()

    /** What the next use of [spool] would string: from [from] to [to], at a hook there or not, and whether it may. */
    private class Aimed(val spool: ItemStack, val from: Vec3, val to: Vec3, val needed: Int, val isWrong: Boolean, val hasTooFew: Boolean)

    private fun aimed(): Aimed? {
        val minecraft = Minecraft.getInstance()
        val level = minecraft.level ?: return null
        val player = minecraft.player ?: return null
        val spool = InteractionHand.entries.map(player::getItemInHand).firstOrNull(GuyWires::isASpool) ?: return null
        val from = GuyWires.startedFrom(spool, level) ?: return null
        val hit = (minecraft.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }
        val hook = hit?.let { GuyWires.hookAt(level, it.blockPos) }?.takeIf { it.at != from.at }
        val reachedTo = player.eyePosition.add(player.lookAngle.scale(player.blockInteractionRange()))
        val to = hook?.point ?: hit?.location ?: reachedTo
        val needed = GuyWires.spoolsFor(from.point, to)
        val hasTooFew = GuyWires.spoolsHeld(player, spool.item) < needed
        val isWrong = if (hook != null) GuyWires.problemOf(level, player, spool, from, hook) != null else hasTooFew
        return Aimed(spool, from.point, to, needed, isWrong, hasTooFew)
    }

    /** The wire drawn over the level about [camera]. */
    fun submitGhost(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val aimed = aimed() ?: return
        val look = if (aimed.isWrong) TrackLook.GHOST_WRONG else TrackLook.GHOST
        val start = aimed.from.subtract(camera)
        val end = aimed.to.subtract(camera)
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(look)) { pose, buffer ->
            val light = LightCoordsUtil.FULL_BRIGHT
            Boxes.beam(pose, buffer, start, end, GuyWires.acrossOf(end.subtract(start)), GuyWireRenderer.WIRE_THICK, light, light, look.colour)
        }
    }

    /** The spool and its count beside the crosshair, the count red where the player holds too few. */
    fun draw(graphics: GuiGraphicsExtractor, @Suppress("UNUSED_PARAMETER") delta: DeltaTracker) {
        val minecraft = Minecraft.getInstance()
        val aimed = aimed() ?: return
        val x = graphics.guiWidth() / 2 + SPOOL_RIGHT
        val y = graphics.guiHeight() / 2 + SPOOL_DOWN
        graphics.fakeItem(aimed.spool.copyWithCount(1), x, y)
        val colour = if (aimed.hasTooFew) TOO_FEW else ENOUGH
        graphics.text(minecraft.font, "${aimed.needed}", x + COUNT_RIGHT, y + COUNT_DOWN, colour, true)
    }
}
