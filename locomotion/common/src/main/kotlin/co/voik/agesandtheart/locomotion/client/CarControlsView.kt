package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.EditCarPanelPayload
import co.voik.agesandtheart.locomotion.InstrumentPanelBlockEntity
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.MovingCarCollision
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
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PanelPress
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.track.DoorSide
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.Item
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.HitResult
import kotlin.math.sqrt

/**
 * Which control on their car's panels a rider, seated or standing in it, points at, named on their screen as they come to
 * it, and their click on it. Vanilla never picks the vehicle its own rider is in, so this looks before vanilla does, at the
 * head of the tick, and a click on a control is spent here.
 */
object CarControlsView {
    var pointedAt: AimedPress? = null
        private set

    /** A press on a panel standing in the world at [panel], on the control [placed]. */
    data class PressInTheWorld(val panel: BlockPos, val press: PanelPress, val placed: PlacedControl)

    /** What the player points at on a panel of a car standing as blocks. */
    var pointedAtInTheWorld: PressInTheWorld? = null
        private set

    private var lastNamed: AimedPress? = null

    /** Whether the rider was last seen seated before a panel their keys drive by, told so as they sat down. */
    private var wasSeatedToDrive = false

    fun beforeTick(minecraft: Minecraft) {
        val player = minecraft.player
        val car = player?.let { it.vehicle as? RailCar ?: CarFrame.carOf(it) }
        RailCar.clickedAboardOnThisClient = car?.takeIf { !isBuilding(player) || it.hasSomethingToUse(player) }?.id
        val pose = car?.pose
        val line = car?.let { LinesSeen.line(it.level(), it.lineId) }
        val seat = (player?.vehicle as? RailCar)?.seatOf(player)
        val isSeatedToDrive = car != null && line != null && seat != null && SeatedDriving.panelDrivenFrom(seat, car.body(), line::panelAt) != null
        if (isSeatedToDrive && !wasSeatedToDrive) player?.sendOverlayMessage(drivingKeysHint(minecraft))
        wasSeatedToDrive = isSeatedToDrive
        if (player != null) openTheEditorClicked(minecraft, player, aboard = car)
        val isSneakingAboard = player != null && !player.isPassenger && player.isSecondaryUseActive
        val isLooking = player != null && pose != null && line != null && minecraft.gui.screen() == null && !isSneakingAboard
        pointedAt = if (isLooking) {
            CarPanels.pressAimedAt(car.body(), line::panelAt, pose.fromFloorOf(player.getEyePosition()), pose.turnedBack(player.lookAngle))
        } else {
            null
        }
        val aimed = pointedAt
        if (aimed != null && aimed != lastNamed && line != null) nameOf(line.panelAt(aimed.cell), aimed.press)?.let { player?.sendOverlayMessage(it) }
        lastNamed = aimed
        lookAtPanelsInTheWorld(minecraft, isRiding = car != null)
        if (aimed == null) return
        var isClicked = false
        while (minecraft.options.keyUse.consumeClick()) isClicked = true
        if (isClicked) sendToServer(WorkPanelPayload(aimed.cell, aimed.press))
    }

    /**
     * What the player's click to use something is to land on, where that is a car they stand outside: one with a seat or a door
     * they look at, or, sneaking, any block of it, nearer than what vanilla has them aiming at. Null where it is not.
     */
    @JvmStatic
    fun carUsedFromOutside(minecraft: Minecraft): EntityHitResult? {
        val player = minecraft.player ?: return null
        val aimedAt = minecraft.hitResult ?: return null
        if (player.isSpectator || isBuilding(player)) return null
        val eye = player.eyePosition
        val nearerThan = if (aimedAt.type == HitResult.Type.MISS) Double.MAX_VALUE else aimedAt.location.distanceToSqr(eye)
        val (car, distance) = carsOutside(player)
            .mapNotNull { car -> car.usedFrom(player)?.let { car to it } }
            .filter { (_, distance) -> distance < nearerThan }
            .minByOrNull { it.second } ?: return null
        return EntityHitResult(car, eye.add(player.lookAngle.scale(sqrt(distance))))
    }

    /** The cars near [player] that they are not aboard and that do not stand as blocks. */
    private fun carsOutside(player: LocalPlayer): List<RailCar> {
        val aboard = player.vehicle ?: CarFrame.carOf(player)
        val reach = player.boundingBox.inflate(player.entityInteractionRange())
        return MovingCarCollision.carsIn(player.level()).filter { it !== aboard && !it.isStandingAsBlocks && it.boundingBox.intersects(reach) }
    }

    /**
     * Opens the editor of a panel [player] clicks on a car that does not stand as blocks, the one they are [aboard] or one they
     * look at from outside: any panel, sneaking, or a blank one, as a panel standing in the world does. A click elsewhere is
     * left alone. It is worked out here because a moving car is not where this client has it by the server's reckoning.
     */
    private fun openTheEditorClicked(minecraft: Minecraft, player: LocalPlayer, aboard: RailCar?) {
        val mayEdit = !player.isPassenger && !player.isSpectator && !isBuilding(player) && minecraft.gui.screen() == null
        if (!mayEdit) return
        val (car, cell) = panelAimedAt(minecraft, player, aboard) ?: return
        val line = LinesSeen.line(car.level(), car.lineId) ?: return
        val body = car.body()
        val layout = line.panelAt(cell)
        val opensTheEditor = layout.isBlank || player.isSecondaryUseActive
        if (!opensTheEditor || !minecraft.options.keyUse.consumeClick()) return
        PanelScreen.receivedForACar(EditCarPanelPayload(line.id, cell, layout, line.panelAbilities.withBody(body)))
    }

    /** The panel [player] aims at, by its cell, on the car they are [aboard] or on one outside with nothing nearer in the way of it. */
    private fun panelAimedAt(minecraft: Minecraft, player: LocalPlayer, aboard: RailCar?): Pair<RailCar, BlockPos>? {
        val eye = player.eyePosition
        fun panelOn(car: RailCar): BlockPos? {
            val pose = car.pose ?: return null
            val line = LinesSeen.line(car.level(), car.lineId) ?: return null
            return CarPanels.panelAimedAt(car.body(), line::panelAt, pose.fromFloorOf(eye), pose.turnedBack(player.lookAngle))
        }
        if (aboard != null) return panelOn(aboard)?.let { aboard to it }
        val aimedAt = minecraft.hitResult?.takeIf { it.type != HitResult.Type.MISS }?.location
        fun isNearerThanWhatIsAimedAt(car: RailCar): Boolean {
            val distance = car.blockLookedAt(player)?.second ?: return false
            return aimedAt == null || distance < aimedAt.distanceToSqr(eye)
        }
        return carsOutside(player).filter(::isNearerThanWhatIsAimedAt).firstNotNullOfOrNull { car -> panelOn(car)?.let { car to it } }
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

    /**
     * Which control the player points at on a panel standing in the world as part of a car standing as blocks, named on
     * their screen as they come to it as a rider's is; sneaking opens the panel's editor instead, so points at none.
     */
    private fun lookAtPanelsInTheWorld(minecraft: Minecraft, isRiding: Boolean) {
        val before = pointedAtInTheWorld
        pointedAtInTheWorld = if (isRiding) null else pressInTheWorld(minecraft)
        val now = pointedAtInTheWorld ?: return
        if (now == before) return
        val panel = minecraft.level?.getBlockEntity(now.panel) as? InstrumentPanelBlockEntity ?: return
        nameOf(panel.layout, now.press)?.let { minecraft.player?.sendOverlayMessage(it) }
    }

    private fun pressInTheWorld(minecraft: Minecraft): PressInTheWorld? {
        val player = minecraft.player ?: return null
        val level = minecraft.level ?: return null
        val hit = minecraft.hitResult as? BlockHitResult ?: return null
        val isLookingFree = hit.type == HitResult.Type.BLOCK && minecraft.gui.screen() == null && !player.isSecondaryUseActive
        if (!isLookingFree) return null
        val panel = level.getBlockEntity(hit.blockPos) as? InstrumentPanelBlockEntity ?: return null
        if (panel.layout.isBlank) return null
        StandingSeen.lineStandingAround(level, hit.blockPos) ?: return null
        val press = panel.pressBy(player) ?: return null
        return panel.layout.at(press.column, press.row)?.let { PressInTheWorld(hit.blockPos, press, it) }
    }

    /** What [press] on [layout] works: its control's name, and a door button's side. */
    private fun nameOf(layout: PanelLayout, press: PanelPress): Component? {
        val control = layout.at(press.column, press.row)?.control ?: return null
        if (control != PanelControl.DOOR_BUTTONS) return PanelEditing.nameOf(control)
        val sides = DoorButtons.sidesOf(press.button)
        return when {
            sides.isEmpty() -> PanelEditing.nameOf(control)
            sides.size > 1 -> Component.translatable("panel.${Locomotion.MOD_ID}.every_door")
            else -> Component.translatable("panel.${Locomotion.MOD_ID}.doors_on", sideName(sides.first()))
        }
    }

    private fun sideName(side: DoorSide): Component = Component.translatable("dock.${Locomotion.MOD_ID}.side.${side.serializedName}")

    /** Whether [player] holds what lays track or builds a car. */
    private fun isBuilding(player: LocalPlayer): Boolean = InteractionHand.entries.any { isForBuilding(player.getItemInHand(it).item) }

    private fun isForBuilding(item: Item): Boolean =
        item is TrackItem || item is BogeyItem || item === LocomotionContent.TRACK_ANCHOR || item === LocomotionContent.TRACK_WRENCH ||
            item === LocomotionContent.TURNTABLE || item === LocomotionContent.SUSPENDED_TURNTABLE
}
