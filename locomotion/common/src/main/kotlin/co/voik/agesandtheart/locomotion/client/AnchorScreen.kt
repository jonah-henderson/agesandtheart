package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.AnchorKind
import co.voik.agesandtheart.locomotion.CarProblem
import co.voik.agesandtheart.locomotion.ClearSceneryPayload
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.OpenAnchorPayload
import co.voik.agesandtheart.locomotion.SetAnchorKindPayload
import co.voik.agesandtheart.locomotion.TrackWrench
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.DetectCarPayload
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.locomotion.MakeCarPayload
import co.voik.agesandtheart.locomotion.MarkSceneryPayload
import co.voik.agesandtheart.locomotion.SetStopPayload
import co.voik.agesandtheart.locomotion.track.DoorSide
import co.voik.agesandtheart.locomotion.track.StopSettings
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Checkbox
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
 * The screen of the anchor at [anchor]. Its first tab is every anchor's: its kind, the car shown there and whether orientation
 * locks. A dock has two more: the dock's own settings, its name and which of a car's doors open there; and making a car there,
 * detected and seen before it is made, with its scenery marked. What it says of the dock is sent to it as the screen is closed.
 */
class AnchorScreen(val anchor: BlockPos, stop: StopSettings) : Screen(Component.translatable("hint.${Locomotion.MOD_ID}.anchor_title")) {
    private var doors: Set<DoorSide> = stop.doors
    private val name = EditBox(Minecraft.getInstance().font, NAME_WIDTH, Button.DEFAULT_HEIGHT, text("name"))
    private val hints: CarHintControls? = Minecraft.getInstance().level?.let { CarHintControls(it, anchor) }
    private var kindShown: AnchorKind? = null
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
        kindShown = kindNow()
        val ofEveryAnchor = ContentTab(title, anchorTab())
        val ofADock = if (kindShown == AnchorKind.DOCK) listOf(ContentTab(text("tab.dock"), stopColumn()), ContentTab(text("tab.making"), makingTab())) else emptyList()
        tabs = listOf(ofEveryAnchor) + ofADock
        val manager = TabManager({ addRenderableWidget(it) }, { removeWidget(it) }, { selected: Tab? -> shownTab = tabs.indexOf(selected) }, { _: Tab? -> })
        tabManager = manager
        val bar = MenuTabBar.builder(manager, width).addTabs(*tabs.toTypedArray()).build()
        tabBar = bar
        addRenderableWidget(bar)
        frame.addToFooter(Button.builder(text("done")) { onClose() }.width(DONE_WIDTH).build())
        frame.visitWidgets { addRenderableWidget(it) }
        bar.selectTab(shownTab.coerceIn(0, tabs.size - 1), false)
        repositionElements()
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

    /** Shown again once the anchor is of another kind, with the tabs of that. */
    override fun tick() {
        super.tick()
        if (kindNow() != kindShown) rebuildWidgets()
    }

    private fun kindNow(): AnchorKind? = Minecraft.getInstance().level?.getBlockState(anchor)?.let(AnchorKind::of)

    /** What kind of anchor it is, over what is shown of its cars. */
    private fun anchorTab(): LinearLayout {
        val layout = LinearLayout.vertical().spacing(ROW_GAP)
        val level = Minecraft.getInstance().level
        val network = level?.let(LinesSeen::networkIn)
        if (kindShown != null && network != null && TrackWrench.mayHaveAKind(anchor, network)) layout.addChild(kindChoice(network))
        hints?.let { layout.addChild(it.layout(font)) }
        return layout
    }

    /**
     * Under a label, a button for each kind of anchor, the one it is named in yellow; a dock's idle where the track is not square to the world.
     * Making a dock of one again turns its platform toward the player.
     */
    private fun kindChoice(network: TrackNetwork): LinearLayout {
        val layout = LinearLayout.vertical().spacing(LINE_GAP)
        layout.addChild(StringWidget(TrackWrench.message("anchor_type"), font))
        val row = LinearLayout.horizontal().spacing(SPACING)
        for (kind in listOf(AnchorKind.PLAIN, AnchorKind.DOCK, AnchorKind.HOLDING_DOCK)) {
            val label = Component.translatable("block.${Locomotion.MOD_ID}.${KIND_NAMES.getValue(kind)}")
            val button = Button.builder(if (kind == kindShown) label.withStyle(ChatFormatting.YELLOW) else label) { make(kind) }.width(KIND_BUTTON).build()
            val whyNot = if (kind == AnchorKind.DOCK) TrackWrench.whyNoDock(anchor, network) else null
            val explained = when (kind) {
                AnchorKind.PLAIN -> null
                AnchorKind.DOCK -> whyNot ?: TrackWrench.message("platform_faces_you")
                AnchorKind.HOLDING_DOCK -> TrackWrench.message("hint.holding_dock_explained")
            }
            button.active = whyNot == null
            explained?.let { button.setTooltip(Tooltip.create(it)) }
            row.addChild(button)
        }
        layout.addChild(row)
        return layout
    }

    /** The anchor made of [kind], what is set here of it as a dock kept first. */
    private fun make(kind: AnchorKind) {
        sendStop()
        sendToServer(SetAnchorKindPayload(anchor, kind))
    }

    private fun sendStop() {
        if (kindShown == AnchorKind.DOCK) sendToServer(SetStopPayload(anchor, settings))
    }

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
        val isOverASupport = Minecraft.getInstance().level?.let { CarHints.wouldStopOverASupport(it, anchor) } == true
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
        val detected = level?.let { CarDetections.at(it, anchor) }
        val row = LinearLayout.horizontal().spacing(COLUMN_GAP)
        val arrow = { detected?.let(CarDetections::arrowOver).orEmpty() }
        row.addChild(CarPreview(CarHintControls.PREVIEW_WIDE, CarHintControls.PREVIEW_HIGH, ::detectedCar, arrow) { text("nothing_detected") })
        val actions = LinearLayout.vertical().spacing(SPACING)
        val isFlipped = detected?.isFlipped == true
        actions.addChild(Button.builder(text("detect_car")) { sendToServer(DetectCarPayload(anchor, isFlipped)) }.width(WHOLE_ROW).build())
        val flip = Button.builder(text("flip_car")) { sendToServer(DetectCarPayload(anchor, !isFlipped)) }.width(WHOLE_ROW).build()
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

    /** Marking the scenery, clearing it and showing it, with what it is for. */
    private fun sceneryRow(): LinearLayout {
        val layout = LinearLayout.vertical().spacing(LINE_GAP)
        val row = LinearLayout.horizontal().spacing(SPACING)
        row.addChild(Button.builder(text("mark_scenery")) { sendToServer(MarkSceneryPayload(anchor)) }.width(SCENERY_BUTTON).build())
        val clear = Button.builder(text("clear_scenery")) { sendToServer(ClearSceneryPayload(anchor)) }.width(SCENERY_BUTTON).build()
        clear.setTooltip(Tooltip.create(text("clear_scenery_explained")))
        row.addChild(clear)
        Minecraft.getInstance().level?.let { level ->
            val show = Checkbox.builder(text("show_scenery"), font)
                .selected(ScenerySeen.isShown(level, anchor))
                .onValueChange { _, isChecked -> ScenerySeen.show(level, anchor, isChecked) }
                .build()
            show.setTooltip(Tooltip.create(text("show_scenery_explained")))
            row.addChild(show) { it.alignVerticallyMiddle() }
        }
        layout.addChild(row)
        val wide = CarHintControls.PREVIEW_WIDE + COLUMN_GAP + WHOLE_ROW
        layout.addChild(MultiLineTextWidget(text("mark_scenery_help").copy().withStyle(ChatFormatting.GRAY), font).setMaxWidth(wide))
        return layout
    }

    /** What the last detection found, block by block, any it could not take shown red. */
    private fun detectedCar(): PreviewedCar? {
        val minecraft = Minecraft.getInstance()
        val level = minecraft.level ?: return null
        val detected = CarDetections.at(level, anchor) ?: return null
        val wrongAt = detected.problems.mapNotNull { problem -> problem.at.orElse(null) }.toSet()
        val blocks = detected.blocks.map { at -> GhostBlock(Vec3.atLowerCornerOf(at), CarriedBlocks.stateAt(level, at), isWrong = at in wrongAt) }
        return PreviewedCar(blocks, CarFittings.standing(detected.blocks, level, minecraft.deltaTracker.getGameTimeDeltaPartialTick(true)))
    }

    /** What the last detection found: the car's size, or what is wrong with it, the first few named. */
    private fun outcome(detected: CarDetections.Detected): LinearLayout {
        val layout = LinearLayout.vertical().spacing(LINE_GAP)
        fun line(message: Component) {
            layout.addChild(MultiLineTextWidget(message, font).setMaxWidth(WHOLE_ROW))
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

    private val settings: StopSettings get() = StopSettings(name.value, doors)

    /** What was detected made a car, its settings as set here first. */
    private fun makeACar() {
        val level = Minecraft.getInstance().level ?: return
        val detected = CarDetections.at(level, anchor) ?: return
        sendStop()
        sendToServer(MakeCarPayload(anchor, detected.stamp, detected.isFlipped))
    }

    private fun toggle(side: DoorSide) = setDoors(if (side in doors) doors - side else doors + side)

    private fun setDoors(now: Set<DoorSide>) {
        doors = now
        rebuildWidgets()
    }

    private fun doorLabel(side: DoorSide): Component =
        text(if (side in doors) "door_open" else "door_shut", text("side.${side.serializedName}"))

    override fun onClose() {
        sendStop()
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
        private const val SCENERY_BUTTON = 80
        private const val ROW_GAP = 10
        private const val KIND_BUTTON = (CarHintControls.WIDE - 2 * SPACING) / 3
        private val KIND_NAMES = mapOf(AnchorKind.PLAIN to "track_anchor", AnchorKind.DOCK to "dock", AnchorKind.HOLDING_DOCK to "holding_dock")
        private const val DONE_WIDTH = 150
        private const val ROOM_ABOVE = 1f / 6
        private const val CENTRED = 0.5f

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("dock.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: OpenAnchorPayload) {
            Minecraft.getInstance().setScreenAndShow(AnchorScreen(payload.anchor, payload.stop))
        }
    }
}
