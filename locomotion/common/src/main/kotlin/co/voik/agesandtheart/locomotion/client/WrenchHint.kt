package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.BlockReached
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.TrackWrench
import co.voik.agesandtheart.locomotion.body.Aim
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult

/** Beneath the crosshair while the track wrench is held: what a use would do there, and the mode it is in. */
object WrenchHint {
    val HUD_LAYER: Identifier = Locomotion.id("wrench_hint")

    /** How far beneath the middle of the screen the hint's first line sits, and between its lines, in GUI pixels. */
    private const val FIRST_LINE_DOWN = 10
    private const val LINE_HIGH = 10
    private const val DOES = 0xFFFFFFFF.toInt()
    private const val REFUSED = 0xFFFF5555.toInt()
    private const val MODE = 0xFFAAAAAA.toInt()

    fun draw(graphics: GuiGraphicsExtractor, @Suppress("UNUSED_PARAMETER") delta: DeltaTracker) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        val level = minecraft.level ?: return
        val wrench = TrackWrench.heldBy(player) ?: return
        val hit = (minecraft.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }
        val aim = Aim.of(player)
        val use = TrackWrench.useOf(wrench, level, LinesSeen.networkIn(level), aim, hit?.let { BlockReached.of(it, aim) })
        val mode = TrackWrench.message("mode.${TrackWrench.modeOf(wrench).serializedName}")
        val modeLine = TrackWrench.message("mode", mode, Component.keybind(TrackWrench.NEXT_MODE_KEY))
        val middle = graphics.guiWidth() / 2
        val top = graphics.guiHeight() / 2 + FIRST_LINE_DOWN
        val lines = listOfNotNull(
            use?.let { it.hint to if (it.isRefused) REFUSED else DOES },
            use?.explanation?.let { it to MODE },
            modeLine to MODE,
        )
        for ((index, line) in lines.withIndex()) {
            val (text, colour) = line
            graphics.centeredText(minecraft.font, text, middle, top + index * LINE_HIGH, colour)
        }
    }
}
