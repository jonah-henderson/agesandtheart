package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.EditStopPayload
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.SetStopPayload
import co.voik.agesandtheart.locomotion.track.DoorSide
import co.voik.agesandtheart.locomotion.track.StopSettings
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.GridLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component

/**
 * A dock's own screen: its name, freely changed or cleared, and which of a car's doors open there. What it shows is sent
 * to the dock as the screen is closed.
 */
class DockScreen(private val dock: BlockPos, stop: StopSettings) : Screen(text("title")) {
    private var doors: Set<DoorSide> = stop.doors
    private val name = EditBox(Minecraft.getInstance().font, NAME_WIDTH, Button.DEFAULT_HEIGHT, text("name"))
    private val doorButtons = mutableMapOf<DoorSide, Button>()

    init {
        name.setMaxLength(StopSettings.LONGEST_NAME)
        name.setValue(stop.name.orEmpty())
    }

    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        val naming = LinearLayout.horizontal().spacing(SPACING)
        naming.addChild(name)
        naming.addChild(Button.builder(text("clear")) { name.setValue("") }.width(SMALL_BUTTON).build())
        layout.addChild(StringWidget(text("name"), font))
        layout.addChild(naming)
        layout.addChild(StringWidget(text("doors"), font))
        val grid = GridLayout().spacing(SPACING)
        val rows = grid.createRowHelper(DOOR_COLUMNS)
        for (side in DoorSide.entries) {
            val button = Button.builder(doorLabel(side)) { toggle(side) }.width(DOOR_BUTTON).build()
            doorButtons[side] = button
            rows.addChild(button)
        }
        layout.addChild(grid)
        val quick = LinearLayout.horizontal().spacing(SPACING)
        quick.addChild(Button.builder(text("all_doors")) { setDoors(StopSettings.ALL_DOORS) }.width(QUICK_BUTTON).build())
        quick.addChild(Button.builder(text("no_doors")) { setDoors(emptySet()) }.width(QUICK_BUTTON).build())
        layout.addChild(quick)
        layout.addChild(Button.builder(text("done")) { onClose() }.width(QUICK_BUTTON * 2 + SPACING).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
        setInitialFocus(name)
    }

    private fun toggle(side: DoorSide) = setDoors(if (side in doors) doors - side else doors + side)

    private fun setDoors(now: Set<DoorSide>) {
        doors = now
        doorButtons.forEach { (side, button) -> button.message = doorLabel(side) }
    }

    private fun doorLabel(side: DoorSide): Component =
        text(if (side in doors) "door_open" else "door_shut", text("side.${side.serializedName}"))

    override fun onClose() {
        sendToServer(SetStopPayload(dock, StopSettings(name.value, doors)))
        super.onClose()
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val SPACING = 6
        private const val NAME_WIDTH = 180
        private const val SMALL_BUTTON = 50
        private const val DOOR_COLUMNS = 3
        private const val DOOR_BUTTON = 76
        private const val QUICK_BUTTON = 117

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("dock.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: EditStopPayload) {
            Minecraft.getInstance().setScreenAndShow(DockScreen(payload.dock, payload.stop))
        }
    }
}
