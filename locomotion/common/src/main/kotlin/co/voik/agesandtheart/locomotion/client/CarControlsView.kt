package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.WorkPanelPayload
import co.voik.agesandtheart.locomotion.panel.CarPanel
import co.voik.agesandtheart.locomotion.panel.PanelPress
import net.minecraft.client.Minecraft

/**
 * Which control on their car's panel a rider points at, and their click on it. Vanilla never picks the vehicle its own rider
 * is in, so this looks before vanilla does, at the head of the tick, and a click on a control is spent here.
 */
object CarControlsView {
    var pointedAt: PanelPress? = null
        private set

    fun beforeTick(minecraft: Minecraft) {
        val player = minecraft.player
        val car = player?.vehicle as? RailCar
        val pose = car?.pose
        val panel = car?.let { LinesSeen.line(it.level(), it.lineId)?.panel }
        val isLooking = player != null && pose != null && panel != null && minecraft.gui.screen() == null
        pointedAt = if (isLooking) CarPanel.pressAimedAt(panel, pose.fromFloorOf(player.getEyePosition()), pose.turnedBack(player.lookAngle)) else null
        val press = pointedAt ?: return
        var isClicked = false
        while (minecraft.options.keyUse.consumeClick()) isClicked = true
        if (isClicked) sendToServer(WorkPanelPayload(press))
    }
}
