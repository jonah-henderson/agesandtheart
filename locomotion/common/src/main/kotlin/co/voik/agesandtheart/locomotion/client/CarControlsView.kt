package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.CarControl
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.WorkControlPayload
import net.minecraft.client.Minecraft

/**
 * Which of their car's controls a rider points at, and their click on it. Vanilla never picks the vehicle its own rider is
 * in, so this looks before vanilla does, at the head of the tick, and a click on a control is spent here.
 */
object CarControlsView {
    var pointedAt: CarControl? = null
        private set

    fun beforeTick(minecraft: Minecraft) {
        val player = minecraft.player
        val pose = (player?.vehicle as? RailCar)?.pose
        val isLooking = player != null && pose != null && minecraft.gui.screen() == null
        pointedAt = if (isLooking) CarControl.aimedAt(pose, player.getEyePosition(), player.lookAngle) else null
        val control = pointedAt ?: return
        var isClicked = false
        while (minecraft.options.keyUse.consumeClick()) isClicked = true
        if (isClicked) sendToServer(WorkControlPayload(control))
    }
}
