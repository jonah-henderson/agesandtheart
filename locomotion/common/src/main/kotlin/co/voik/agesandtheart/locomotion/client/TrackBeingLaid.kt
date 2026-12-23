package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.TrackSpent
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

/** In straight mode, the track a course would take beside the crosshair, as a wire's spools are shown, red where too few are held. */
object TrackBeingLaid {
    val HUD_LAYER: Identifier = Locomotion.id("track_being_laid")

    /** Where the track is drawn from the middle of the screen, in GUI pixels, and its count from the track. */
    private const val TRACK_RIGHT = 8
    private const val TRACK_DOWN = -8
    private const val COUNT_RIGHT = 17
    private const val COUNT_DOWN = 4
    private const val ENOUGH = 0xFFFFFFFF.toInt()
    private const val TOO_FEW = 0xFFFF5555.toInt()

    fun draw(graphics: GuiGraphicsExtractor, @Suppress("UNUSED_PARAMETER") delta: DeltaTracker) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        val (gauge, needed) = TrackLayingView.spansNeeded ?: return
        val x = graphics.guiWidth() / 2 + TRACK_RIGHT
        val y = graphics.guiHeight() / 2 + TRACK_DOWN
        graphics.fakeItem(ItemStack(TrackSpent.itemOf(gauge)), x, y)
        val colour = if (TrackSpent.hasEnough(player, gauge, needed)) ENOUGH else TOO_FEW
        graphics.text(minecraft.font, "$needed", x + COUNT_RIGHT, y + COUNT_DOWN, colour, true)
    }
}
