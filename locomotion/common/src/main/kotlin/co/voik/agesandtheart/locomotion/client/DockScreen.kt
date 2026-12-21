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
import net.minecraft.client.gui.components.ScrollableLayout
import net.minecraft.client.gui.components.SpriteIconButton
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.GridLayout
import net.minecraft.client.gui.layouts.Layout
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
    private val hints: CarHintControls? = Minecraft.getInstance().level?.let { CarHintControls(it, dock, isADock = true) }

    init {
        name.setMaxLength(StopSettings.LONGEST_NAME)
        name.setValue(stop.name.orEmpty())
    }

    /**
     * Its three columns side by side where they fit across the window, and otherwise the car shown here under the stop's
     * own column; either way scrolled where they are taller than the window, so nothing is ever laid beyond its edges.
     */
    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        val sideBySide = columns(isNarrow = false)
        sideBySide.arrangeElements()
        val fitsAcross = sideBySide.width <= width - MARGIN * 2
        val chosen = if (fitsAcross) sideBySide else columns(isNarrow = true)
        val room = height - MARGIN * 2 - font.lineHeight - Button.DEFAULT_HEIGHT - SPACING * 2
        layout.addChild(ScrollableLayout(minecraft, chosen, room))
        layout.addChild(Button.builder(text("done")) { onClose() }.width(COLUMN).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
        setInitialFocus(name)
    }

    private fun columns(isNarrow: Boolean): Layout {
        val columns = LinearLayout.horizontal().spacing(COLUMN_GAP)
        val stop = stopColumn()
        val shown = hints?.layout(font)
        if (isNarrow && shown != null) {
            val stacked = LinearLayout.vertical().spacing(COLUMN_GAP)
            stacked.addChild(stop)
            stacked.addChild(shown)
            columns.addChild(stacked)
            columns.addChild(makingColumn())
        } else {
            columns.addChild(stop)
            columns.addChild(makingColumn())
            shown?.let(columns::addChild)
        }
        return columns
    }

    /** Shown again, as what was detected here has changed. */
    fun refresh() = rebuildWidgets()

    /**
     * Its name and the doors that open there: a square for each side of the car, in pairs across from each other, left over
     * right, front over back and top over bottom, beside all of them and none.
     */
    private fun stopColumn(): LinearLayout {
        val layout = LinearLayout.vertical().spacing(SPACING)
        val naming = LinearLayout.horizontal().spacing(SPACING)
        naming.addChild(name)
        val clear = Button.builder(Component.literal(CLEAR_MARK)) { name.setValue("") }.width(Button.DEFAULT_HEIGHT).build()
        clear.setTooltip(Tooltip.create(text("clear")))
        naming.addChild(clear)
        layout.addChild(StringWidget(text("name"), font))
        layout.addChild(naming)
        val doorsLabel = StringWidget(text("doors"), font)
        layout.addChild(doorsLabel)
        val doorsRow = LinearLayout.horizontal().spacing(SPACING)
        val grid = GridLayout().spacing(DOOR_GAP)
        for ((column, pair) in DOOR_PAIRS.withIndex()) {
            pair.forEachIndexed { row, side -> grid.addChild(doorButton(side), row, column) }
        }
        doorsRow.addChild(grid)
        val quick = LinearLayout.vertical().spacing(DOOR_GAP)
        val quickWidth = COLUMN - DOOR_PAIRS.size * Button.DEFAULT_HEIGHT - (DOOR_PAIRS.size - 1) * DOOR_GAP - SPACING
        quick.addChild(Button.builder(text("all_doors")) { setDoors(StopSettings.ALL_DOORS) }.width(quickWidth).build())
        val none = Button.builder(text("no_doors")) { setDoors(emptySet()) }.width(quickWidth).build()
        none.setTooltip(Tooltip.create(text("no_doors_explained")))
        quick.addChild(none)
        doorsRow.addChild(quick)
        layout.addChild(doorsRow)
        Minecraft.getInstance().level?.let { layout.addChild(OrientationBoundaryButton.of(it, dock, COLUMN)) }
        return layout
    }

    private fun doorButton(side: DoorSide): SpriteIconButton {
        val state = if (side in doors) "open" else "shut"
        val sprite = Locomotion.id("dock/door_${side.serializedName}_$state")
        return SpriteIconButton.builder(doorLabel(side), { toggle(side) }, true)
            .size(Button.DEFAULT_HEIGHT, Button.DEFAULT_HEIGHT)
            .sprite(sprite, DOOR_ICON, DOOR_ICON)
            .withTootip()
            .build()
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
        rebuildWidgets()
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
        private const val MARGIN = 8
        private const val COLUMN = 140
        private const val NAME_WIDTH = COLUMN - Button.DEFAULT_HEIGHT - SPACING
        private const val CLEAR_MARK = "\u00d7"
        private const val DOOR_GAP = 2
        private const val DOOR_ICON = 16
        private val DOOR_PAIRS = listOf(
            listOf(DoorSide.LEFT, DoorSide.RIGHT),
            listOf(DoorSide.FRONT, DoorSide.BACK),
            listOf(DoorSide.TOP, DoorSide.BOTTOM),
        )
        private const val COLUMN_GAP = 8
        private const val WHOLE_ROW = COLUMN
        private const val PROBLEMS_SHOWN = 4

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("dock.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: EditStopPayload) {
            Minecraft.getInstance().setScreenAndShow(DockScreen(payload.dock, payload.stop))
        }
    }
}
