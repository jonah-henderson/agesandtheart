package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.CarProblem
import co.voik.agesandtheart.locomotion.DetectCarPayload
import co.voik.agesandtheart.locomotion.EditStopPayload
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.locomotion.MakeCarPayload
import co.voik.agesandtheart.locomotion.MarkSceneryPayload
import co.voik.agesandtheart.locomotion.SetStopPayload
import co.voik.agesandtheart.locomotion.track.BuildingSide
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
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.MultiLineTextWidget
import net.minecraft.client.gui.components.tabs.MenuTabBar
import net.minecraft.client.gui.components.tabs.Tab
import net.minecraft.client.gui.components.tabs.TabManager
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.world.phys.Vec3
import java.util.function.Consumer
import net.minecraft.client.gui.layouts.GridLayout
import net.minecraft.client.gui.layouts.Layout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component

/**
 * A dock's own screen, in three tabs: the dock's own settings, its name and which of a car's doors open there; what every
 * anchor's screen holds, the car shown there and whether orientation locks; and making a car there, detected and seen
 * before it is made, with its scenery marked. What it says of the dock is sent to it as the screen is closed.
 */
class DockScreen(val dock: BlockPos, stop: StopSettings) : Screen(text("title")) {
    private var doors: Set<DoorSide> = stop.doors
    private val building: BuildingSide = stop.building
    private val name = EditBox(Minecraft.getInstance().font, NAME_WIDTH, Button.DEFAULT_HEIGHT, text("name"))
    private val hints: CarHintControls? = Minecraft.getInstance().level?.let { CarHintControls(it, dock) }
    private var frame = HeaderAndFooterLayout(this)
    private var tabBar: MenuTabBar? = null
    private var tabManager: TabManager? = null
    private var tabs: List<Tab> = emptyList()
    private var shownTab = 0

    init {
        name.setMaxLength(StopSettings.LONGEST_NAME)
        name.setValue(stop.name.orEmpty())
    }

    override fun init() {
        frame = HeaderAndFooterLayout(this)
        tabs = listOfNotNull(
            ContentTab(text("tab.dock"), stopColumn()),
            hints?.let { ContentTab(Component.translatable("hint.${Locomotion.MOD_ID}.anchor_title"), it.layout(font)) },
            ContentTab(text("tab.making"), makingTab()),
        )
        val manager = TabManager({ addRenderableWidget(it) }, { removeWidget(it) }, { selected: Tab? -> shownTab = tabs.indexOf(selected) }, { _: Tab? -> })
        tabManager = manager
        val bar = MenuTabBar.builder(manager, width).addTabs(*tabs.toTypedArray()).build()
        tabBar = bar
        addRenderableWidget(bar)
        frame.addToFooter(Button.builder(text("done")) { onClose() }.width(DONE_WIDTH).build())
        frame.visitWidgets { addRenderableWidget(it) }
        bar.selectTab(shownTab.coerceIn(0, tabs.size - 1), false)
        repositionElements()
        if (shownTab == 0) setInitialFocus(name)
    }

    override fun repositionElements() {
        val bar = tabBar ?: return
        bar.arrangeElements(width)
        val top = bar.rectangle.bottom()
        tabManager?.setTabArea(ScreenRectangle(0, top, width, height - frame.footerHeight - top))
        frame.setHeaderHeight(top)
        frame.arrangeElements()
    }

    /** Shown again, as what was detected here has changed. */
    fun refresh() = rebuildWidgets()

    /**
     * Its name and the doors that open there: a square for each side of the car, in pairs across from each other, left over
     * right, front over back and top over bottom, beside all of them and none. Beneath them, a warning where a car would stop
     * over a rail support.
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
        val isOverASupport = Minecraft.getInstance().level?.let { CarHints.wouldStopOverASupport(it, dock) } == true
        if (isOverASupport) layout.addChild(MultiLineTextWidget(text("over_a_support").copy().withStyle(ChatFormatting.YELLOW), font).setMaxWidth(COLUMN))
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

    /**
     * Making a car here: detecting it, seen beside what was found, and making what was detected; and below them, quieter,
     * marking the scenery, with what it is for.
     */
    private fun makingTab(): LinearLayout {
        val layout = LinearLayout.vertical().spacing(SPACING)
        val level = Minecraft.getInstance().level
        val detected = level?.let { CarDetections.at(it, dock) }
        val row = LinearLayout.horizontal().spacing(COLUMN_GAP)
        val arrow = { detected?.let(CarDetections::arrowOver).orEmpty() }
        row.addChild(CarPreview(CarHintControls.PREVIEW_WIDE, CarHintControls.PREVIEW_HIGH, ::detectedCar, arrow) { text("nothing_detected") })
        val actions = LinearLayout.vertical().spacing(SPACING)
        val isFlipped = detected?.isFlipped == true
        actions.addChild(Button.builder(text("detect_car")) { sendToServer(DetectCarPayload(dock, isFlipped)) }.width(WHOLE_ROW).build())
        val flip = Button.builder(text("flip_car")) { sendToServer(DetectCarPayload(dock, !isFlipped)) }.width(WHOLE_ROW).build()
        flip.setTooltip(Tooltip.create(text("flip_car_explained")))
        flip.active = detected?.facing != null
        actions.addChild(flip)
        val make = Button.builder(text("make_car")) { makeACar() }.width(WHOLE_ROW).build()
        make.active = detected?.mayBeMade == true
        actions.addChild(make)
        detected?.let { actions.addChild(outcome(it)) }
        row.addChild(actions)
        layout.addChild(row)
        layout.addChild(sceneryRow())
        return layout
    }

    /** Marking the scenery: a small button, beside what it is for, as it is used far less than the rest. */
    private fun sceneryRow(): LinearLayout {
        val row = LinearLayout.horizontal().spacing(SPACING)
        val mark = Button.builder(text("mark_scenery")) { sendToServer(MarkSceneryPayload(dock)) }.width(SCENERY_BUTTON).build()
        row.addChild(mark) { it.alignVerticallyMiddle() }
        val wide = CarHintControls.PREVIEW_WIDE + COLUMN_GAP + WHOLE_ROW - SCENERY_BUTTON - SPACING
        val help = MultiLineTextWidget(text("mark_scenery_help").copy().withStyle(ChatFormatting.GRAY), font).setMaxWidth(wide)
        row.addChild(help) { it.alignVerticallyMiddle() }
        return row
    }

    /** What the last detection found, block by block, any it could not take shown red. */
    private fun detectedCar(): PreviewedCar? {
        val minecraft = Minecraft.getInstance()
        val level = minecraft.level ?: return null
        val detected = CarDetections.at(level, dock) ?: return null
        val wrongAt = detected.problems.mapNotNull { problem -> problem.at.orElse(null) }.toSet()
        val blocks = detected.blocks.map { at -> GhostBlock(Vec3.atLowerCornerOf(at), CarriedBlocks.stateAt(level, at), isWrong = at in wrongAt) }
        return PreviewedCar(blocks, CarFittings.standing(detected.blocks, level, minecraft.deltaTracker.getGameTimeDeltaPartialTick(true)))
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

    private val settings: StopSettings get() = StopSettings(name.value, doors, building)

    /** What was detected made a car, its settings as set here first. */
    private fun makeACar() {
        val level = Minecraft.getInstance().level ?: return
        val detected = CarDetections.at(level, dock) ?: return
        sendToServer(SetStopPayload(dock, settings))
        sendToServer(MakeCarPayload(dock, detected.stamp, detected.isFlipped))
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

    /** A tab holding one layout, scrolled where it is taller than the tab, set a little above the middle as vanilla's are. */
    private inner class ContentTab(private val title: Component, content: Layout) : Tab {
        private val scrolled = ScrollableLayout(minecraft, content, 0)

        override fun getTabTitle(): Component = title

        override fun getTabExtraNarration(): Component = Component.empty()

        override fun visitChildren(visitor: Consumer<AbstractWidget>) = scrolled.visitWidgets(visitor)

        override fun doLayout(area: ScreenRectangle) {
            // The window's height is taken from the content's, so the content is laid out once before it is set.
            scrolled.arrangeElements()
            scrolled.setMaxHeight(area.height() - MARGIN * 2)
            scrolled.arrangeElements()
            FrameLayout.alignInRectangle(scrolled, area, CENTRED, ROOM_ABOVE)
        }

        override fun getLayout(): Layout = scrolled
    }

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
        private const val SCENERY_BUTTON = 90
        private const val DONE_WIDTH = 150
        private const val ROOM_ABOVE = 1f / 6
        private const val CENTRED = 0.5f

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("dock.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: EditStopPayload) {
            Minecraft.getInstance().setScreenAndShow(DockScreen(payload.dock, payload.stop))
        }
    }
}
