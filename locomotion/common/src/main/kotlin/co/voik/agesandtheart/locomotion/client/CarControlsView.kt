package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.SeatedDriving
import co.voik.agesandtheart.locomotion.TrackItem
import co.voik.agesandtheart.locomotion.WorkPanelPayload
import co.voik.agesandtheart.locomotion.body.BogeyItem
import co.voik.agesandtheart.locomotion.panel.AimedPress
import co.voik.agesandtheart.locomotion.panel.CarPanels
import co.voik.agesandtheart.locomotion.panel.DoorButtons
import co.voik.agesandtheart.locomotion.panel.PanelControl
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.track.DoorSide
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.Item

/**
 * Which control on their car's panels a rider, seated or standing in it, points at, named on their screen as they come to
 * it, and their click on it. Vanilla never picks the vehicle its own rider is in, so this looks before vanilla does, at the
 * head of the tick, and a click on a control is spent here.
 */
object CarControlsView {
    var pointedAt: AimedPress? = null
        private set

    private var lastNamed: AimedPress? = null

    /** Whether the rider was last seen seated before a panel their keys drive by, told so as they sat down. */
    private var wasSeatedToDrive = false

    fun beforeTick(minecraft: Minecraft) {
        val player = minecraft.player
        RailCar.isClickedPastOnThisClient = player != null && InteractionHand.entries.any { isForBuilding(player.getItemInHand(it).item) }
        val car = player?.let { it.vehicle as? RailCar ?: CarFrame.carOf(it) }
        val pose = car?.pose
        val line = car?.let { LinesSeen.line(it.level(), it.lineId) }
        val seat = (player?.vehicle as? RailCar)?.seatOf(player)
        val isSeatedToDrive = car != null && line != null && seat != null && SeatedDriving.throttleBefore(seat, car.body(), line::panelAt) != null
        if (isSeatedToDrive && !wasSeatedToDrive) player?.sendOverlayMessage(drivingKeysHint(minecraft))
        wasSeatedToDrive = isSeatedToDrive
        val isLooking = player != null && pose != null && line != null && minecraft.gui.screen() == null
        pointedAt = if (isLooking) {
            CarPanels.pressAimedAt(car.body(), line::panelAt, pose.fromFloorOf(player.getEyePosition()), pose.turnedBack(player.lookAngle))
        } else {
            null
        }
        val aimed = pointedAt
        if (aimed != null && aimed != lastNamed && line != null) nameOf(aimed, line)?.let { player?.sendOverlayMessage(it) }
        lastNamed = aimed
        if (aimed == null) return
        var isClicked = false
        while (minecraft.options.keyUse.consumeClick()) isClicked = true
        if (isClicked) sendToServer(WorkPanelPayload(aimed.cell, aimed.press))
    }

    /** Which of the rider's own keys drive the car. */
    private fun drivingKeysHint(minecraft: Minecraft): Component {
        val options = minecraft.options
        return Component.translatable(
            "panel.${Locomotion.MOD_ID}.driving_keys",
            options.keyUp.translatedKeyMessage,
            options.keyDown.translatedKeyMessage,
            options.keyLeft.translatedKeyMessage,
            options.keyRight.translatedKeyMessage,
        )
    }

    /** What [aimed] on [line]'s car works: its control's name, and a door button's side. */
    private fun nameOf(aimed: AimedPress, line: RailLine): Component? {
        val control = line.panelAt(aimed.cell).at(aimed.press.column, aimed.press.row)?.control ?: return null
        if (control != PanelControl.DOOR_BUTTONS) return PanelEditing.nameOf(control)
        val sides = DoorButtons.sidesOf(aimed.press.button)
        return when {
            sides.isEmpty() -> PanelEditing.nameOf(control)
            sides.size > 1 -> Component.translatable("panel.${Locomotion.MOD_ID}.every_door")
            else -> Component.translatable("panel.${Locomotion.MOD_ID}.doors_on", sideName(sides.first()))
        }
    }

    private fun sideName(side: DoorSide): Component = Component.translatable("dock.${Locomotion.MOD_ID}.side.${side.serializedName}")

    private fun isForBuilding(item: Item): Boolean =
        item is TrackItem || item is BogeyItem || item === LocomotionContent.TRACK_ANCHOR || item === LocomotionContent.DOCK ||
            item === LocomotionContent.TURNTABLE || item === LocomotionContent.SUSPENDED_TURNTABLE
}
