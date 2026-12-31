package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.SettableAnchorBlock
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.track.Routes
import kotlin.math.roundToInt
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Checkbox
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.input.KeyEvent
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.level.Level

/**
 * What every anchor's screen holds of its cars: which car is picked, paged through beside a hologram of it; what
 * is shown of it standing there, the car and the bogeys it lacks beyond a transfer, each by itself; and
 * how far toward the next anchor or the one before. And whether a car's orientation locks there, and whether what is
 * in a car's way is marked along all its track. Each change is shown at once.
 */
class CarHintControls(private val level: Level, private val anchor: BlockPos) {
    private val cars: List<RailLine> = CarHints.carsThrough(level, anchor)
    private var hint: CarHint? = CarHints.of(level, anchor)?.takeIf { shown -> cars.any { it.id == shown.lineId } }
    private val labels = mutableListOf<() -> Unit>()

    fun layout(font: Font): LinearLayout {
        labels.clear()
        val layout = LinearLayout.horizontal().spacing(COLUMN_GAP)
        layout.addChild(shownColumn(font))
        layout.addChild(settingsColumn(font))
        return layout
    }

    /** The car shown, as a hologram between arrows paging through the cars that run through here, and named beneath. */
    private fun shownColumn(font: Font): LinearLayout {
        val column = LinearLayout.vertical().spacing(LINE_GAP)
        column.addChild(StringWidget(text("title"), font))
        val paging = LinearLayout.horizontal().spacing(LINE_GAP)
        val before = Button.builder(Component.literal(PAGE_BACK)) { setHint(pagedBy(-1)) }.size(PAGE_BUTTON, PREVIEW_HIGH).build()
        val after = Button.builder(Component.literal(PAGE_ON)) { setHint(pagedBy(1)) }.size(PAGE_BUTTON, PREVIEW_HIGH).build()
        before.active = cars.isNotEmpty()
        after.active = cars.isNotEmpty()
        paging.addChild(before)
        paging.addChild(CarPreview(PREVIEW_WIDE, PREVIEW_HIGH, ::shownCar) { text(if (cars.isEmpty()) "no_cars" else "shows_no_car") })
        paging.addChild(after)
        column.addChild(paging)
        val name = StringWidget(PREVIEW_WIDE + 2 * (PAGE_BUTTON + LINE_GAP), font.lineHeight, carLabel(), font)
        labels += { name.message = carLabel() }
        column.addChild(name)
        if (cars.isEmpty()) return column
        val flip = toggle("faces_the_other_way", "faces_as_it_does", { it.isTurnedRound }, { it.showsAnything && mayTurnRound(it) }) { it.copy(isTurnedRound = !it.isTurnedRound) }
        column.addChild(flip)
        val isADock = SettableAnchorBlock.isADock(level.getBlockState(anchor))
        if (isADock) column.addChild(toggle("arrives_from_the_other_side", "arrives_from_here", { it.comesFromTheOtherSide }, { it.showsAnything }) { it.copy(comesFromTheOtherSide = !it.comesFromTheOtherSide) })
        return column
    }

    /** Whether a car's orientation locks here, and what is shown of the car picked, and where. */
    private fun settingsColumn(font: Font): LinearLayout {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(OrientationBoundaryButton.of(level, anchor, WHOLE_ROW))
        if (cars.isEmpty()) return layout
        layout.addChild(hintCheckbox("show_car", font, { it.showsTheCar }) { hint, isShown -> hint.copy(showsTheCar = isShown) })
        val missingBogeys = hintCheckbox("show_missing_bogeys", font, { it.showsMissingBogeys }) { hint, isShown -> hint.copy(showsMissingBogeys = isShown) }
        missingBogeys.setTooltip(Tooltip.create(text("missing_bogeys_explained")))
        layout.addChild(missingBogeys)
        layout.addChild(trackObstructionsCheckbox(font))
        layout.addChild(labelled("preview_position", PositionSlider(), font))
        return layout
    }

    private fun button(label: () -> Component, onPress: () -> Unit): Button {
        val made = Button.builder(label()) { onPress() }.width(WHOLE_ROW).build()
        labels += { made.message = label() }
        return made
    }

    /** Whether the car of [hint] may stand here either way round: not where it is held beside its track, facing its platform. */
    private fun mayTurnRound(hint: CarHint): Boolean {
        val line = cars.firstOrNull { it.id == hint.lineId } ?: return false
        val leg = line.legs.firstOrNull { anchor in it.route } ?: line.leg
        return !leg.mounting.isBeside
    }

    /** A button that turns one of a hint's choices on and off, said as [onKey] or [offKey]; idle while no car is shown, or one that may not [mayBeChosen]. */
    private fun toggle(
        onKey: String,
        offKey: String,
        isOn: (CarHint) -> Boolean,
        mayBeChosen: (CarHint) -> Boolean = { true },
        toggled: (CarHint) -> CarHint,
    ): Button {
        val made = button({ hint?.let { text(if (isOn(it)) onKey else offKey) } ?: text(offKey) }) { hint?.let { setHint(toggled(it)) } }
        fun mayBePressed() = hint?.let(mayBeChosen) == true
        labels += { made.active = mayBePressed() }
        made.active = mayBePressed()
        return made
    }

    /** A checkbox named [key], checked as [isOn] says and [set] as it is clicked; idle and faint while it may not be ([mayBeSet]). */
    private fun checkbox(key: String, font: Font, isOn: () -> Boolean, mayBeSet: () -> Boolean, set: (Boolean) -> Unit): Checkbox {
        val box = Checkbox.builder(text(key), font)
            .maxWidth(WHOLE_ROW)
            .selected(isOn())
            .onValueChange { _, isChecked -> if (isChecked != isOn()) set(isChecked) }
            .build()
        fun followWhatIsSet() {
            if (box.selected() != isOn()) box.onPress(NO_KEY)
            box.active = mayBeSet()
            box.setAlpha(if (box.active) 1f else FAINT)
        }
        followWhatIsSet()
        labels += ::followWhatIsSet
        return box
    }

    /** A checkbox for one of the things shown of the car picked, idle while none is. */
    private fun hintCheckbox(key: String, font: Font, isOn: (CarHint) -> Boolean, set: (CarHint, Boolean) -> CarHint): Checkbox =
        checkbox(key, font, { hint?.let(isOn) == true }, { hint != null }) { isShown -> hint?.let { setHint(set(it, isShown)) } }

    /** Marks what is in the way of the car picked, along all its track; or, where any car through here has its own marked, unmarks them all. */
    private fun trackObstructionsCheckbox(font: Font): Checkbox {
        fun marked() = cars.filter { TrackObstructions.isMarkedFor(level, it.id) }
        val box = checkbox("show_track_obstructions", font, { marked().isNotEmpty() }, { hint != null || marked().isNotEmpty() }) { isShown ->
            if (isShown) hint?.let { TrackObstructions.mark(level, it.lineId) } else marked().forEach { TrackObstructions.unmark(level, it.id) }
            labels.forEach { it() }
        }
        box.setTooltip(Tooltip.create(text("track_marked_explained")))
        return box
    }

    /** [control] under what it sets, named [key]. */
    private fun labelled(key: String, control: AbstractWidget, font: Font): LinearLayout {
        val layout = LinearLayout.vertical().spacing(LINE_GAP)
        layout.addChild(StringWidget(text(key), font))
        layout.addChild(control)
        return layout
    }

    /**
     * Where the car shown stands: at the anchor in the middle, and toward the one before or the next to either side, a
     * hundredth of the way at a time, by the arrow keys too.
     */
    private inner class PositionSlider : AbstractSliderButton(0, 0, WHOLE_ROW, Button.DEFAULT_HEIGHT, Component.empty(), AT_THE_ANCHOR) {
        init {
            showTheHint()
            labels += ::showTheHint
        }

        private fun showTheHint() {
            val percent = ((hint?.towardTheNext ?: 0.0) * PERCENT).roundToInt()
            value = (percent + PERCENT).toDouble() / POSITIONS
            active = hint?.showsAnything == true
            message = Component.literal("$percent%")
        }

        override fun applyValue() {
            val now = hint ?: return
            val percent = (value * POSITIONS).roundToInt() - PERCENT
            setHint(now.copy(towardTheNext = percent.toDouble() / PERCENT))
        }

        override fun updateMessage() = showTheHint()

        override fun keyPressed(event: KeyEvent): Boolean {
            val steps = if (event.isLeft) -1 else if (event.isRight) 1 else 0
            if (steps == 0 || !canChangeValue) return super.keyPressed(event)
            setValue(value + steps.toDouble() / POSITIONS)
            return true
        }
    }

    /** The car [step] on from the one shown, none counted as one before the first, round and round. */
    private fun pagedBy(step: Int): CarHint? {
        val shownIndex = cars.indexOfFirst { it.id == hint?.lineId }
        val choices = cars.size + 1
        val index = Math.floorMod(shownIndex + 1 + step, choices) - 1
        val next = cars.getOrNull(index) ?: return null
        return hint?.copy(lineId = next.id) ?: CarHints.picked(next.id)
    }

    /** The car shown, as the hologram draws it. */
    private fun shownCar(): PreviewedCar? {
        val line = cars.firstOrNull { it.id == hint?.lineId } ?: return null
        val body = CarBodyOf.line(level, line)
        return PreviewedCar(body.blocks.map { (cell, state) -> GhostBlock(body.fromFloor(cell), state, isWrong = false) }, CarFittings.ofLine(line, body, level))
    }

    private fun setHint(now: CarHint?) {
        hint = now
        CarHints.set(level, anchor, now)
        labels.forEach { it() }
    }

    private fun carLabel(): Component {
        val line = cars.firstOrNull { it.id == hint?.lineId } ?: return Component.empty()
        return nameOf(line)
    }

    /** What a car is called here: the named stops it can reach, or its number. */
    private fun nameOf(line: RailLine): Component {
        val network = LinesSeen.networkIn(level)
        val reached = line.route.firstOrNull()?.let { from -> Routes.reachedInOrder(network, from) }.orEmpty()
        val stopNames = reached.mapNotNull { network.stops[it]?.name }.distinct()
        return if (stopNames.isEmpty()) text("car_number", line.id) else Component.literal(stopNames.joinToString(STOP_NAMES_BETWEEN))
    }

    companion object {
        private const val SPACING = 6
        private const val LINE_GAP = 2
        private const val COLUMN_GAP = 10
        private const val WHOLE_ROW = 140
        private const val PAGE_BUTTON = 14
        const val PREVIEW_WIDE = 110
        const val PREVIEW_HIGH = 84

        /** How wide the whole of it is. */
        const val WIDE = PREVIEW_WIDE + 2 * (PAGE_BUTTON + LINE_GAP) + COLUMN_GAP + WHOLE_ROW
        private const val PAGE_BACK = "<"
        private const val PAGE_ON = ">"
        private const val PERCENT = 100
        private const val FAINT = 0.5f

        /** A press by no key, for turning a checkbox over from here: vanilla's has no way to set it. */
        private val NO_KEY = KeyEvent(0, 0, 0)

        /** How many steps the position slider has, from the anchor before to the next, and where on it this anchor is. */
        private const val POSITIONS = 2 * PERCENT
        private const val AT_THE_ANCHOR = 0.5
        private const val STOP_NAMES_BETWEEN = " – "

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("hint.${Locomotion.MOD_ID}.$what", *about)
    }
}
