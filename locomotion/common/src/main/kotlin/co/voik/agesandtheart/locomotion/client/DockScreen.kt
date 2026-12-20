package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.CarProblem
import co.voik.agesandtheart.locomotion.DetectCarPayload
import co.voik.agesandtheart.locomotion.EditStopPayload
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.MakeCarPayload
import co.voik.agesandtheart.locomotion.MarkSceneryPayload
import co.voik.agesandtheart.locomotion.SetStopPayload
import co.voik.agesandtheart.locomotion.track.BuildableArea
import co.voik.agesandtheart.locomotion.track.DoorSide
import co.voik.agesandtheart.locomotion.track.StopSettings
import net.minecraft.ChatFormatting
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
 * A dock's own screen: its name, freely changed or cleared, and which of a car's doors open there; making a car there,
 * detected and then made, its scenery marked and its buildable area shown; and which car on its track is shown standing
 * there. What it says of the dock is sent to it as the screen is closed.
 */
class DockScreen(val dock: BlockPos, stop: StopSettings) : Screen(text("title")) {
    private var doors: Set<DoorSide> = stop.doors
    private val area: BuildableArea = stop.area
    private val name = EditBox(Minecraft.getInstance().font, NAME_WIDTH, Button.DEFAULT_HEIGHT, text("name"))
    private val doorButtons = mutableMapOf<DoorSide, Button>()
    private val hints: CarHintControls? = Minecraft.getInstance().level?.let { CarHintControls(it, dock, isADock = true) }

    init {
        name.setMaxLength(StopSettings.LONGEST_NAME)
        name.setValue(stop.name.orEmpty())
    }

    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        val columns = LinearLayout.horizontal().spacing(COLUMN_GAP)
        columns.addChild(stopColumn())
        columns.addChild(makingColumn())
        hints?.let { columns.addChild(it.layout(font)) }
        layout.addChild(columns)
        layout.addChild(Button.builder(text("done")) { onClose() }.width(QUICK_BUTTON * 2 + SPACING).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
        setInitialFocus(name)
    }

    /** Shown again, as what was detected here has changed. */
    fun refresh() = rebuildWidgets()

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

    /** Making a car here: detecting it, making what was detected, marking the scenery, and showing where it may be built. */
    private fun makingColumn(): LinearLayout {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(text("making"), font))
        val level = Minecraft.getInstance().level
        val detected = level?.let { CarDetections.at(it, dock) }
        layout.addChild(Button.builder(text("detect_car")) { sendToServer(DetectCarPayload(dock)) }.width(WHOLE_ROW).build())
        val make = Button.builder(text("make_car")) { makeACar() }.width(WHOLE_ROW).build()
        make.active = detected?.mayBeMade == true
        layout.addChild(make)
        layout.addChild(Button.builder(text("mark_scenery")) { sendToServer(MarkSceneryPayload(dock)) }.width(WHOLE_ROW).build())
        val isAreaShown = level != null && CarDetections.showsAreaAt(level, dock)
        layout.addChild(
            Button.builder(text(if (isAreaShown) "area_shown" else "area_hidden")) {
                level?.let { CarDetections.showArea(it, dock, !isAreaShown) }
                rebuildWidgets()
            }.width(WHOLE_ROW).build(),
        )
        detected?.let { layout.addChild(outcome(it)) }
        return layout
    }

    /** What the last detection found: the car's size, or what is wrong with it, the first few named. */
    private fun outcome(detected: CarDetections.Detected): LinearLayout {
        val layout = LinearLayout.vertical().spacing(LINE_GAP)
        fun line(message: Component) {
            layout.addChild(StringWidget(message, font).setMaxWidth(WHOLE_ROW))
        }
        when {
            detected.problems.isNotEmpty() -> {
                detected.problems.take(PROBLEMS_SHOWN).forEach { line(problemText(it).copy().withStyle(ChatFormatting.RED)) }
                val more = detected.problems.size - PROBLEMS_SHOWN
                if (more > 0) line(text("more_problems", more).copy().withStyle(ChatFormatting.RED))
            }
            detected.isAfterMaking -> line(text("changed_since").copy().withStyle(ChatFormatting.YELLOW))
            else -> line(text("detected", detected.blocks.size).copy().withStyle(ChatFormatting.GREEN))
        }
        return layout
    }

    private fun problemText(problem: CarProblem): Component {
        val about: Array<Any> = when {
            problem.at.isPresent -> problem.at.get().let { arrayOf(it.x, it.y, it.z) }
            problem.gauge.isPresent -> arrayOf(Component.translatable("gauge.${Locomotion.MOD_ID}.${problem.gauge.get().serializedName}"))
            else -> emptyArray()
        }
        return Component.translatable("call.${Locomotion.MOD_ID}.cannot_make.${problem.reason}", *about)
    }

    private val settings: StopSettings get() = StopSettings(name.value, doors, area)

    /** What was detected made a car, its settings as set here first. */
    private fun makeACar() {
        val level = Minecraft.getInstance().level ?: return
        val detected = CarDetections.at(level, dock) ?: return
        sendToServer(SetStopPayload(dock, settings))
        sendToServer(MakeCarPayload(dock, detected.stamp))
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
        private const val LINE_GAP = 2
        private const val NAME_WIDTH = 180
        private const val SMALL_BUTTON = 50
        private const val DOOR_COLUMNS = 3
        private const val DOOR_BUTTON = 76
        private const val QUICK_BUTTON = 117
        private const val COLUMN_GAP = 12
        private const val WHOLE_ROW = 150
        private const val PROBLEMS_SHOWN = 4

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("dock.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: EditStopPayload) {
            Minecraft.getInstance().setScreenAndShow(DockScreen(payload.dock, payload.stop))
        }
    }
}
