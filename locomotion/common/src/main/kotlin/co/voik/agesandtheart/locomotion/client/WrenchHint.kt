package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.BlockReached
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.TrackItem
import co.voik.agesandtheart.locomotion.TrackWrench
import co.voik.agesandtheart.locomotion.WrenchUse
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.client.DeltaTracker
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult

/** Beneath the crosshair while the track wrench is held: what the next use would do, and what else sneaking would. */
object WrenchHint {
    val HUD_LAYER: Identifier = Locomotion.id("wrench_hint")

    /** How far beneath the middle of the screen the hint's first line sits, and between its lines, in GUI pixels. */
    private const val FIRST_LINE_DOWN = 10
    private const val LINE_HIGH = 10
    private const val DOES = 0xFFFFFFFF.toInt()
    private const val REFUSED = 0xFFFF5555.toInt()
    private const val ALSO = 0xFFAAAAAA.toInt()

    fun draw(graphics: GuiGraphicsExtractor, @Suppress("UNUSED_PARAMETER") delta: DeltaTracker) {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return
        val level = minecraft.level ?: return
        val wrench = TrackWrench.heldBy(player) ?: return
        val hit = (minecraft.hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }
        val aim = Aim.of(player)
        val isSneaking = player.isSecondaryUseActive
        val network = LinesSeen.networkIn(level)
        val reached = hit?.let { BlockReached.of(it, aim) }
        val use = TrackWrench.useOf(wrench, level, network, aim, reached, isSneaking)
        val middle = graphics.guiWidth() / 2
        val top = graphics.guiHeight() / 2 + FIRST_LINE_DOWN
        val lines = listOfNotNull(use?.let { it.hint to if (it.isRefused) REFUSED else DOES }) +
            alsoSaid(use, hasBegunATransfer = TrackWrench.transferFrom(wrench, level) != null, isSneaking, network).map { it to ALSO }
        for ((index, line) in lines.withIndex()) {
            val (text, colour) = line
            graphics.centeredText(minecraft.font, text, middle, top + index * LINE_HIGH, colour)
        }
    }

    /** Beneath what [use] would do: that a transfer begun wants its other end, and what sneaking would do instead. */
    private fun alsoSaid(use: WrenchUse?, hasBegunATransfer: Boolean, isSneaking: Boolean, network: TrackNetwork): List<Component> {
        if (isSneaking) return emptyList()
        val mayBeginOne = use is WrenchUse.OpenSettings && network.transferRefusalAt(use.anchor) == null
        return when {
            hasBegunATransfer -> listOfNotNull(
                TrackItem.message("transfer_from").takeIf { use == null },
                TrackWrench.message("hint.sneak_to_cancel", TrackWrench.SNEAK, TrackWrench.USE),
            )
            mayBeginOne -> listOf(TrackWrench.message("hint.sneak_to_transfer", TrackWrench.SNEAK, TrackWrench.USE))
            else -> emptyList()
        }
    }
}
