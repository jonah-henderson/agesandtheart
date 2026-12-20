package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.track.Routes
import kotlin.math.abs
import kotlin.math.roundToInt
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.level.Level

/**
 * The controls for which car a dock or an anchor shows standing there, and how: at a dock, the whole car or only what is in
 * its way, the bogeys it lacks beyond a transfer, and what is in its way; at an anchor, how far toward the next anchor or
 * the one before it stands. Each change is shown at once.
 */
class CarHintControls(private val level: Level, private val anchor: BlockPos, private val isADock: Boolean) {
    private val cars: List<RailLine> = CarHints.carsThrough(level, anchor)
    private var hint: CarHint? = CarHints.of(level, anchor)?.takeIf { shown -> cars.any { it.id == shown.lineId } }
    private val labels = mutableListOf<() -> Unit>()

    fun layout(font: Font): LinearLayout {
        labels.clear()
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(text("title"), font))
        if (cars.isEmpty()) {
            layout.addChild(StringWidget(text("no_cars"), font))
            return layout
        }
        layout.addChild(button({ carLabel() }) { setHint(nextCar()) })
        if (isADock) {
            layout.addChild(toggle("whole_car", "only_in_the_way", { it.showsTheWholeCar }) { it.copy(showsTheWholeCar = !it.showsTheWholeCar) })
            layout.addChild(toggle("missing_bogeys", "no_missing_bogeys", { it.showsMissingBogeys }) { it.copy(showsMissingBogeys = !it.showsMissingBogeys) })
            layout.addChild(toggle("in_the_way", "not_in_the_way", { it.showsWhatIsInTheWay }) { it.copy(showsWhatIsInTheWay = !it.showsWhatIsInTheWay) })
        } else {
            layout.addChild(offsetRow(font))
        }
        return layout
    }

    private fun button(label: () -> Component, onPress: () -> Unit): Button {
        val made = Button.builder(label()) { onPress() }.width(WHOLE_ROW).build()
        labels += { made.message = label() }
        return made
    }

    /** A button that turns one of a hint's choices on and off, said as [onKey] or [offKey]; idle while no car is shown. */
    private fun toggle(onKey: String, offKey: String, isOn: (CarHint) -> Boolean, toggled: (CarHint) -> CarHint): Button {
        val made = button({ hint?.let { text(if (isOn(it)) onKey else offKey) } ?: text(onKey) }) { hint?.let { setHint(toggled(it)) } }
        labels += { made.active = hint != null }
        made.active = hint != null
        return made
    }

    /** How far toward the next anchor, or the one before, the car stands, a quarter of the way at a time. */
    private fun offsetRow(font: Font): LinearLayout {
        val row = LinearLayout.horizontal().spacing(SPACING)
        val shown = StringWidget(OFFSET_SHOWN, Button.DEFAULT_HEIGHT, offsetLabel(), font)
        labels += { shown.message = offsetLabel() }
        val less = Button.builder(Component.literal("<")) { moveBy(-OFFSET_STEP) }.width(Button.DEFAULT_HEIGHT).build()
        val more = Button.builder(Component.literal(">")) { moveBy(OFFSET_STEP) }.width(Button.DEFAULT_HEIGHT).build()
        labels += {
            less.active = hint != null
            more.active = hint != null
        }
        less.active = hint != null
        more.active = hint != null
        row.addChild(less)
        row.addChild(shown)
        row.addChild(more)
        return row
    }

    private fun moveBy(step: Double) {
        val now = hint ?: return
        setHint(now.copy(towardTheNext = (now.towardTheNext + step).coerceIn(-1.0, 1.0)))
    }

    private fun offsetLabel(): Component {
        val toward = hint?.towardTheNext ?: 0.0
        val percent = (abs(toward) * PERCENT).roundToInt()
        return when {
            percent == 0 -> text("at_the_anchor")
            toward > 0 -> text("toward_the_next", percent)
            else -> text("toward_the_one_before", percent)
        }
    }

    /** The car after the one shown, and after the last, none. */
    private fun nextCar(): CarHint? {
        val shownIndex = cars.indexOfFirst { it.id == hint?.lineId }
        val next = cars.getOrNull(shownIndex + 1) ?: return null
        return (hint ?: CarHint(next.id)).copy(lineId = next.id)
    }

    private fun setHint(now: CarHint?) {
        hint = now
        CarHints.set(level, anchor, now)
        labels.forEach { it() }
    }

    private fun carLabel(): Component {
        val line = cars.firstOrNull { it.id == hint?.lineId } ?: return text("shows_no_car")
        return text("shows_car", nameOf(line))
    }

    /** What a car is called here: the named stops it can reach, or its number. */
    private fun nameOf(line: RailLine): Component {
        val network = LinesSeen.networkIn(level)
        val reached = line.route.firstOrNull()?.let { from -> Routes.reachedInOrder(network, from) { true } }.orEmpty()
        val stopNames = reached.mapNotNull { network.stops[it]?.name }.distinct()
        return if (stopNames.isEmpty()) text("car_number", line.id) else Component.literal(stopNames.joinToString(STOP_NAMES_BETWEEN))
    }

    companion object {
        private const val SPACING = 6
        private const val WHOLE_ROW = 150
        private const val OFFSET_SHOWN = WHOLE_ROW - 2 * (Button.DEFAULT_HEIGHT + SPACING)
        private const val OFFSET_STEP = 0.25
        private const val PERCENT = 100
        private const val STOP_NAMES_BETWEEN = " – "

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("hint.${Locomotion.MOD_ID}.$what", *about)
    }
}
