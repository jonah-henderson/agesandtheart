package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.BlinkAim
import co.voik.agesandtheart.content.BlinkRequest
import co.voik.agesandtheart.content.PhasmiumBlink
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft

/**
 * Aiming a blink of phasmium boots ([PhasmiumBlink]): while [KEY] is held the ghost of a portal stands where the
 * wearer would come out ([BlinkPortals]) and motes draw in from the edges of their view, grey where there is nowhere
 * to come out ([BlinkView]). Letting go asks the server to blink there; a press of the sneak key calls it off.
 */
object BlinkAiming {

    val KEY = KeyMapping("key.agesandtheart.blink", InputConstants.KEY_V, KeyMapping.Category.MOVEMENT)

    private var isBeingAimed = false

    /** Called off with the key still held, which must be let go before it aims again. */
    private var isCalledOff = false
    private var landing: PhasmiumBlink.Landing? = null
    private var ticksAimed = 0

    /** The end of a client tick: the landing found again while the key is held, and the blink asked for on release. */
    fun tick(minecraft: Minecraft) {
        val player = minecraft.player
        val mayAim = player != null && minecraft.gui.screen() == null && PhasmiumBlink.canBlink(player)
        val sneak = minecraft.options.keyShift
        if (!KEY.isDown) isCalledOff = false
        // A press since aiming began, so whoever was sneaking already can aim.
        if (isBeingAimed && forgetPresses(sneak)) {
            isCalledOff = true
            stopAiming()
        }
        if (player != null && mayAim && KEY.isDown && !isCalledOff) {
            if (!isBeingAimed) forgetPresses(sneak)
            isBeingAimed = true
            landing = PhasmiumBlink.landing(player)
            if (ticksAimed++ % BlinkAim.BEAT == 0) sendToServer(BlinkAim)
        } else {
            val wasLetGo = isBeingAimed && mayAim
            if (wasLetGo) {
                landing?.let {
                    sendToServer(BlinkRequest(it.feet))
                    BlinkPortals.blinked()
                }
            }
            stopAiming()
        }
        BlinkView.tick(isBeingAimed, hasSomewhereToGo = landing != null)
        BlinkMotes.tick(minecraft, isBeingAimed)
        BlinkPortals.tick(minecraft, landing)
    }

    /** Spends the presses of [key], which vanilla counts and never spends for the sneak key; whether there were any. */
    private fun forgetPresses(key: KeyMapping): Boolean {
        var anyPressed = false
        while (key.consumeClick()) anyPressed = true
        return anyPressed
    }

    private fun stopAiming() {
        isBeingAimed = false
        landing = null
        ticksAimed = 0
    }

    /** Leaving a world, mid-aim or not. */
    fun forget() {
        stopAiming()
        isCalledOff = false
        BlinkView.forget()
        BlinkMotes.forget()
        BlinkPortals.forget()
    }
}
