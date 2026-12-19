package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.WorkPanelPayload
import co.voik.agesandtheart.locomotion.panel.AimedPress
import co.voik.agesandtheart.locomotion.panel.CarPanels
import net.minecraft.client.Minecraft

/**
 * Which control on their car's panels a rider points at, and their click on it. Vanilla never picks the vehicle its own rider
 * is in, so this looks before vanilla does, at the head of the tick, and a click on a control is spent here.
 */
object CarControlsView {
    var pointedAt: AimedPress? = null
        private set

    fun beforeTick(minecraft: Minecraft) {
        val player = minecraft.player
        val car = player?.vehicle as? RailCar
        val pose = car?.pose
        val line = car?.let { LinesSeen.line(it.level(), it.lineId) }
        val isLooking = player != null && pose != null && line != null && minecraft.gui.screen() == null
        pointedAt = if (isLooking) {
            CarPanels.pressAimedAt(car.body(), line::panelAt, pose.fromFloorOf(player.getEyePosition()), pose.turnedBack(player.lookAngle))
        } else {
            null
        }
        val aimed = pointedAt ?: return
        var isClicked = false
        while (minecraft.options.keyUse.consumeClick()) isClicked = true
        if (isClicked) sendToServer(WorkPanelPayload(aimed.cell, aimed.press))
    }
}
