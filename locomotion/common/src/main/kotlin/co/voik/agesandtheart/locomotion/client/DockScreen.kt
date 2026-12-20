package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.DockBlock
import co.voik.agesandtheart.locomotion.EditStopPayload
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.MakeCarPayload
import co.voik.agesandtheart.locomotion.SetStopPayload
import co.voik.agesandtheart.locomotion.track.DockBox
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
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component

/**
 * A dock's own screen: its name, freely changed or cleared, which of a car's doors open there, and the box a car made there
 * may fill, with the button that makes one; and which car on its track is shown standing there. What it says of the dock is
 * sent to it as the screen is closed.
 */
class DockScreen(private val dock: BlockPos, stop: StopSettings) : Screen(text("title")) {
    private val hints: CarHintControls? = Minecraft.getInstance().level?.let { CarHintControls(it, dock, isADock = true) }
    private var doors: Set<DoorSide> = stop.doors
    private var box: DockBox = stop.box
    private val boxLabels = mutableListOf<() -> Unit>()
    private val name = EditBox(Minecraft.getInstance().font, NAME_WIDTH, Button.DEFAULT_HEIGHT, text("name"))
    private val doorButtons = mutableMapOf<DoorSide, Button>()

    /** The way the dock's track runs, and the way its platform lies, which say the sides its box may lie on. */
    private val trackAxis: Direction.Axis = Minecraft.getInstance().level
        ?.let { Direction.getApproximateNearest(LinesSeen.networkIn(it).aimOf(dock)).axis } ?: Direction.Axis.Z
    private val platform: Direction? = Minecraft.getInstance().level?.let { DockBlock.exitSideOf(it.getBlockState(dock)) }
    private val sides: List<Direction> =
        if (trackAxis.isVertical) Direction.Plane.HORIZONTAL.toList() else listOf(Direction.DOWN, Direction.UP)

    init {
        name.setMaxLength(StopSettings.LONGEST_NAME)
        name.setValue(stop.name.orEmpty())
    }

    override fun init() {
        boxLabels.clear()
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        val columns = LinearLayout.horizontal().spacing(COLUMN_GAP)
        columns.addChild(stopColumn())
        columns.addChild(boxColumn())
        hints?.let { columns.addChild(it.layout(font)) }
        layout.addChild(columns)
        layout.addChild(Button.builder(text("done")) { onClose() }.width(QUICK_BUTTON * 2 + SPACING).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
        setInitialFocus(name)
    }

    /** Its name and the doors that open there. */
    private fun stopColumn(): LinearLayout {
        val layout = LinearLayout.vertical().spacing(SPACING)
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
        return layout
    }

    /** The box a car made there may fill, and the button that makes one. */
    private fun boxColumn(): LinearLayout {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(text("box"), font))
        val isUpright = trackAxis.isVertical
        layout.addChild(sizeRow("width", { it.width }) { sized, by -> sized.copy(width = sized.width + by) })
        layout.addChild(sizeRow(if (isUpright) "out" else "height", { it.height }) { sized, by -> sized.copy(height = sized.height + by) })
        layout.addChild(sizeRow(if (isUpright) "up" else "length", { it.length }) { sized, by -> sized.copy(length = sized.length + by) })
        val side = Button.builder(sideLabel()) { setBox(box.copy(side = nextSide())) }.width(WHOLE_ROW).build()
        boxLabels += { side.message = sideLabel() }
        layout.addChild(side)
        layout.addChild(Button.builder(text("make_car")) { makeACar() }.width(WHOLE_ROW).build())
        return layout
    }

    /** A row that sets one side of the box a block at a time, its size shown between. */
    private fun sizeRow(what: String, sizeOf: (DockBox) -> Int, resized: (DockBox, Int) -> DockBox): LinearLayout {
        val row = LinearLayout.horizontal().spacing(SPACING)
        val shown = StringWidget(SIZE_SHOWN, Button.DEFAULT_HEIGHT, text(what, sizeOf(box)), font)
        boxLabels += { shown.message = text(what, sizeOf(box)) }
        row.addChild(Button.builder(Component.literal("-")) { setBox(resized(box, -1)) }.width(Button.DEFAULT_HEIGHT).build())
        row.addChild(shown)
        row.addChild(Button.builder(Component.literal("+")) { setBox(resized(box, 1)) }.width(Button.DEFAULT_HEIGHT).build())
        return row
    }

    private fun setBox(now: DockBox) {
        box = now.tidied()
        boxLabels.forEach { it() }
    }

    private val side: Direction get() = box.sideAbout(trackAxis, platform)

    private fun nextSide(): Direction = sides[(sides.indexOf(side) + 1) % sides.size]

    private fun sideLabel(): Component = when (side) {
        Direction.UP -> text("above")
        Direction.DOWN -> text("below")
        else -> text("beside", text("toward.${side.serializedName}"))
    }

    private val settings: StopSettings get() = StopSettings(name.value, doors, box)

    /** The box as set here first, then the car made in it. */
    private fun makeACar() {
        sendToServer(SetStopPayload(dock, settings))
        sendToServer(MakeCarPayload(dock))
        onClose()
    }

    private fun toggle(side: DoorSide) = setDoors(if (side in doors) doors - side else doors + side)

    private fun setDoors(now: Set<DoorSide>) {
        doors = now
        doorButtons.forEach { (side, button) -> button.message = doorLabel(side) }
    }

    private fun doorLabel(side: DoorSide): Component =
        text(if (side in doors) "door_open" else "door_shut", text("side.${side.serializedName}"))

    override fun onClose() {
        sendToServer(SetStopPayload(dock, settings))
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
        private const val COLUMN_GAP = 12
        private const val WHOLE_ROW = 150
        private const val SIZE_SHOWN = WHOLE_ROW - 2 * (Button.DEFAULT_HEIGHT + SPACING)

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("dock.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: EditStopPayload) {
            Minecraft.getInstance().setScreenAndShow(DockScreen(payload.dock, payload.stop))
        }
    }
}
