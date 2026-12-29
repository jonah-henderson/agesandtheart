package co.voik.agesandtheart.locomotion.panel

import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.locomotion.ride.OrientationMode
import co.voik.agesandtheart.locomotion.track.DoorSide
import co.voik.agesandtheart.locomotion.track.Steering
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import kotlin.math.PI
import net.minecraft.util.StringRepresentable

/** The kinds the editor's catalogue sorts controls into, in the order it shows them. */
enum class PanelCategory(private val key: String) : StringRepresentable {
    CONTROLS("controls"),
    ROUTING("routing"),
    CONFIGURATION("configuration"),
    INFORMATION("information"),
    DECORATION("decoration"),
    ;

    override fun getSerializedName(): String = key
}

/**
 * A piece of a control as it is drawn: a box over cells of the panel's face, [left] to [right] across and [top] to [bottom]
 * from its far edge, in cells, standing [low] to [high] off the face in sixteenths of a block. The editor draws it from
 * above; the panel in the world draws it standing. One that [glows] is lit whatever the light, and one that is a [button]
 * of several says which. One [turned] is turned that far, in radians clockwise seen from above, about [pivot].
 */
data class ControlPart(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    val low: Double,
    val high: Double,
    val colour: Int,
    val glows: Boolean = false,
    val button: Int? = null,
    val turned: Double = 0.0,
    val pivot: CellPoint? = null,
)

/** A point on a control, [across] cells from its left and [down] from its far edge. */
data class CellPoint(val across: Double, val down: Double)

/**
 * Words a display shows between [left] and [right], centred between [top] and [bottom], in cells, [high] off the face: as large
 * as fit, a line of them no deeper than [largest] nor less than [least], and going by where they do not fit even so.
 */
data class ControlText(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    val high: Double,
    val text: String,
    val colour: Int,
    val largest: Double = (bottom - top) * SHARE_OF_ITS_SCREEN,
    val least: Double = largest,
) {
    private companion object {
        /** How much of its screen's depth a line of writing takes, unless told. */
        const val SHARE_OF_ITS_SCREEN = 0.55
    }
}

/**
 * A control a panel may carry, [columns] cells across and [rows] deep, drawn as its [parts]. Every one is free to place:
 * the palette is how a player builds controls nobody pre-baked. A lamp comes in each rime crystal's colour, its [lampColour].
 */
enum class PanelControl(
    private val key: String,
    val category: PanelCategory,
    val columns: Int,
    val rows: Int,
    val parts: List<ControlPart>,
    val lampColour: RimeColour? = null,
) : StringRepresentable {
    SINGLE_STICK_THROTTLE("single_stick_throttle", PanelCategory.CONTROLS, 1, 2, ControlLooks.singleStick()),
    TWIN_STICK_THROTTLE("twin_stick_throttle", PanelCategory.CONTROLS, 2, 2, ControlLooks.twinStick()),
    STATION_SELECTOR("station_selector", PanelCategory.ROUTING, 3, 2, ControlLooks.stationSelector()),
    LIFT_BUTTONS("lift_buttons", PanelCategory.ROUTING, 1, 3, ControlLooks.liftButtons(columns = 1)),
    LIFT_KEYPAD("lift_keypad", PanelCategory.ROUTING, 2, 3, ControlLooks.liftButtons(columns = 2)),
    GO("go", PanelCategory.CONTROLS, 1, 1, ControlLooks.pushButton(ControlLooks.GREEN)),
    STOP("stop", PanelCategory.CONTROLS, 1, 1, ControlLooks.mushroomButton()),
    TURN_ROUND("turn_round", PanelCategory.CONTROLS, 1, 1, ControlLooks.rotaryKnob(ControlLooks.COPPER)),
    STEERING("steering", PanelCategory.CONTROLS, 1, 1, ControlLooks.steering()),
    PRIORITY("priority", PanelCategory.CONFIGURATION, 1, 1, ControlLooks.prioritySetter()),
    LOCK_ORIENTATION("lock_orientation", PanelCategory.CONFIGURATION, 1, 1, ControlLooks.orientationSelector()),
    SWING_LOCK("swing_lock", PanelCategory.CONFIGURATION, 1, 1, ControlLooks.toggle(ControlLooks.AMBER, guarded = true)),
    COMPENSATION("compensation", PanelCategory.CONFIGURATION, 1, 1, ControlLooks.dial()),
    SPEED_LIMIT("speed_limit", PanelCategory.CONFIGURATION, 1, 1, ControlLooks.rotaryKnob(ControlLooks.YELLOW)),
    CONTROL_DIRECTION("control_direction", PanelCategory.CONFIGURATION, 1, 1, ControlLooks.controlDirection(ControlsFollow.PANEL)),
    DOORS_AT_DOCKS("doors_at_docks", PanelCategory.CONFIGURATION, 1, 1, ControlLooks.toggle(ControlLooks.WHITE, guarded = false)),
    DOOR_BUTTONS("door_buttons", PanelCategory.CONTROLS, 2, 2, ControlLooks.doorButtons()),
    NEXT_STOP("next_stop", PanelCategory.INFORMATION, 2, 1, ControlLooks.nextStop(2, 1)),
    NEXT_STOP_3X1("next_stop_3x1", PanelCategory.INFORMATION, 3, 1, ControlLooks.nextStop(3, 1)),
    NEXT_STOP_4X1("next_stop_4x1", PanelCategory.INFORMATION, 4, 1, ControlLooks.nextStop(4, 1)),
    NEXT_STOP_6X1("next_stop_6x1", PanelCategory.INFORMATION, 6, 1, ControlLooks.nextStop(6, 1)),
    NEXT_STOP_2X2("next_stop_2x2", PanelCategory.INFORMATION, 2, 2, ControlLooks.nextStop(2, 2)),
    NEXT_STOP_3X2("next_stop_3x2", PanelCategory.INFORMATION, 3, 2, ControlLooks.nextStop(3, 2)),
    NEXT_STOP_4X2("next_stop_4x2", PanelCategory.INFORMATION, 4, 2, ControlLooks.nextStop(4, 2)),
    NEXT_STOP_6X2("next_stop_6x2", PanelCategory.INFORMATION, 6, 2, ControlLooks.nextStop(6, 2)),
    SPEED_GAUGE("speed_gauge", PanelCategory.INFORMATION, 1, 1, ControlLooks.speedGauge()),
    RED_LAMP(RimeColour.RED),
    ORANGE_LAMP(RimeColour.ORANGE),
    YELLOW_LAMP(RimeColour.YELLOW),
    GREEN_LAMP(RimeColour.GREEN),
    CYAN_LAMP(RimeColour.CYAN),
    BLUE_LAMP(RimeColour.BLUE),
    MAGENTA_LAMP(RimeColour.MAGENTA),
    WHITE_LAMP(RimeColour.WHITE),
    ;

    /** A lamp of [lampColour]. */
    constructor(lampColour: RimeColour) :
        this("${lampColour.key}_lamp", PanelCategory.DECORATION, 1, 1, ControlLooks.lamp(lampColour), lampColour)

    override fun getSerializedName(): String = key

    val isALamp: Boolean get() = lampColour != null

    val isAThrottle: Boolean get() = this in THROTTLES

    /** How it looks showing [readings]: as it does in the editor where there are none, as a panel on no car has. */
    fun partsShowing(readings: PanelReadings?): List<ControlPart> = readings?.let { ControlLooks.showing(this, it) } ?: parts

    /** What a display among them writes showing [readings]. */
    fun textsShowing(readings: PanelReadings?): List<ControlText> = readings?.let { ControlLooks.writing(this, it) }.orEmpty()

    /** Whether it would do anything on what [abilities] tells of. */
    fun appliesTo(abilities: PanelAbilities): Boolean = when (this) {
        SWING_LOCK -> abilities.canSwing
        TURN_ROUND -> abilities.canTurnRound
        SINGLE_STICK_THROTTLE, TWIN_STICK_THROTTLE, STATION_SELECTOR, LIFT_BUTTONS, LIFT_KEYPAD, GO, STOP, STEERING,
        PRIORITY, LOCK_ORIENTATION, COMPENSATION, SPEED_LIMIT, CONTROL_DIRECTION, DOORS_AT_DOCKS, DOOR_BUTTONS, NEXT_STOP, SPEED_GAUGE,
        NEXT_STOP_3X1, NEXT_STOP_4X1, NEXT_STOP_6X1, NEXT_STOP_2X2, NEXT_STOP_3X2, NEXT_STOP_4X2, NEXT_STOP_6X2,
        RED_LAMP, ORANGE_LAMP, YELLOW_LAMP, GREEN_LAMP, CYAN_LAMP, BLUE_LAMP, MAGENTA_LAMP, WHITE_LAMP,
        -> true
    }

    /**
     * Which of its buttons a press on [part] works, [across] and [down] its cells from the control's far left corner: a stick
     * is pushed forward from its far half and pulled back from its near half, a lift's button is its stop's number, and
     * anything else has only one.
     */
    fun buttonPressed(part: ControlPart, across: Double, down: Double): Int = when (this) {
        in THROTTLES -> if (down < rows / 2.0) PUSHED_FORWARD else PULLED_BACK
        STEERING -> if (across < columns / 2.0) STEERED_LEFT else STEERED_RIGHT
        else -> part.button ?: ONLY_BUTTON
    }

    companion object {
        const val ONLY_BUTTON = 0
        const val PUSHED_FORWARD = 0
        const val PULLED_BACK = 1
        const val STEERED_LEFT = 0
        const val STEERED_RIGHT = 1

        /** What a control was saved as before it was renamed. The yellow lamp was amber in 0.33.0. */
        private val FORMER_KEYS = mapOf("amber_lamp" to YELLOW_LAMP)

        val CODEC: Codec<PanelControl> = Codec.withAlternative(
            StringRepresentable.fromEnum(PanelControl::values),
            Codec.STRING.comapFlatMap(::byFormerKey, PanelControl::getSerializedName),
        )

        private fun byFormerKey(key: String): DataResult<PanelControl> =
            FORMER_KEYS[key]?.let { DataResult.success(it) } ?: DataResult.error { "No panel control is called $key" }

        /** The displays of where the car is bound, each a size of the same. */
        val NEXT_STOPS = setOf(NEXT_STOP, NEXT_STOP_3X1, NEXT_STOP_4X1, NEXT_STOP_6X1, NEXT_STOP_2X2, NEXT_STOP_3X2, NEXT_STOP_4X2, NEXT_STOP_6X2)

        private val THROTTLES = setOf(SINGLE_STICK_THROTTLE, TWIN_STICK_THROTTLE)
    }
}

/**
 * How the door buttons are numbered: a side's is one more than its place among [DoorSide]'s, so that a press missing every
 * button works none, and every door's comes after.
 */
object DoorButtons {
    fun of(side: DoorSide): Int = side.ordinal + 1

    val ALL_DOORS: Int = DoorSide.entries.size + 1

    /** The sides the button numbered [button] works. */
    fun sidesOf(button: Int): Set<DoorSide> = when (button) {
        ALL_DOORS -> DoorSide.entries.toSet()
        else -> setOfNotNull(DoorSide.entries.getOrNull(button - 1))
    }
}

/** How each control looks, until they have models. */
internal object ControlLooks {
    const val PLATE = 0xFF3A3D40.toInt()
    const val SLOT = 0xFF111214.toInt()
    const val SILVER = 0xFFC9CCCF.toInt()
    const val RED = 0xFFC2332E.toInt()
    const val AMBER = 0xFFE8A33A.toInt()
    const val GREEN = 0xFF46B455.toInt()
    const val BLUE = 0xFF3E74D6.toInt()
    const val WHITE = 0xFFF2F2EC.toInt()
    const val COPPER = 0xFFC46F44.toInt()
    const val YELLOW = 0xFFE3C52B.toInt()
    private const val SCREEN = 0xFF14302B.toInt()
    private const val SCREEN_TEXT = 0xFF71E3C2.toInt()
    private const val AMBER_SCREEN = 0xFF2E1E08.toInt()

    /** The plate every control sits on, inset a little from the edges of its cells. */
    private fun plate(columns: Int, rows: Int) = ControlPart(INSET, INSET, columns - INSET, rows - INSET, 0.0, PLATE_HIGH, PLATE)

    private const val INSET = 0.08
    private const val PLATE_HIGH = 0.3

    private fun square(
        middleX: Double,
        middleY: Double,
        half: Double,
        low: Double,
        high: Double,
        colour: Int,
        glows: Boolean = false,
        button: Int? = null,
    ) = ControlPart(middleX - half, middleY - half, middleX + half, middleY + half, low, high, colour, glows, button)

    /** How far along its slot a stick moves from stop to its last notch, in cells. */
    private const val STICK_TRAVEL = 0.6

    /** A stick pushed [forward], a share of the way to its last notch, back of stop where it is less than nothing. */
    fun singleStick(forward: Double = 0.0): List<ControlPart> {
        val moved = -forward * STICK_TRAVEL
        return listOf(
            plate(1, 2),
            ControlPart(0.42, 0.25, 0.58, 1.75, PLATE_HIGH, 0.4, SLOT),
            ControlPart(0.46, 0.9 + moved, 0.54, 1.1 + moved, 0.4, 2.4, SILVER),
            ControlPart(0.24, 0.82 + moved, 0.76, 1.18 + moved, 2.4, 3.2, RED),
        )
    }

    fun twinStick(forward: Double = 0.0): List<ControlPart> {
        val moved = -forward * STICK_TRAVEL
        return listOf(
            plate(2, 2),
            ControlPart(0.5, 0.25, 0.66, 1.75, PLATE_HIGH, 0.4, SLOT),
            ControlPart(1.34, 0.25, 1.5, 1.75, PLATE_HIGH, 0.4, SLOT),
            ControlPart(0.54, 0.9 + moved, 0.62, 1.1 + moved, 0.4, 2.4, SILVER),
            ControlPart(1.38, 0.9 + moved, 1.46, 1.1 + moved, 0.4, 2.4, SILVER),
            ControlPart(0.4, 0.84 + moved, 1.6, 1.16 + moved, 2.4, 3.0, RED),
        )
    }

    fun stationSelector() = listOf(plate(3, 2), ControlPart(0.22, 0.22, 2.05, 1.78, PLATE_HIGH, 0.45, SCREEN, glows = true)) +
        ControlPart(0.34, 0.34, 1.93, 0.56, 0.45, 0.5, WHITE, glows = true) +
        (0..2).map { line -> ControlPart(0.38, 0.72 + line * 0.32, 1.7 - line * 0.25, 0.88 + line * 0.32, 0.45, 0.5, SCREEN_TEXT, glows = true) } +
        listOf(
            ControlPart(2.25, 0.3, 2.75, 0.72, PLATE_HIGH, 1.0, SILVER),
            ControlPart(2.25, 0.84, 2.75, 1.26, PLATE_HIGH, 1.0, SILVER),
            ControlPart(2.25, 1.38, 2.75, 1.7, PLATE_HIGH, 1.0, GREEN),
        )

    /**
     * Numbered as a lift's are, from one at the bottom left, along each row and up, and none past [stops]; each lit, or only
     * [lit]'s where it is given.
     */
    fun liftButtons(columns: Int, lit: Int? = null, isLive: Boolean = false, stops: Int = Int.MAX_VALUE): List<ControlPart> {
        val rows = 3
        val perColumn = 4
        val step = (rows - 2 * INSET) / perColumn
        return listOf(plate(columns, rows)) + (0..<columns).flatMap { column ->
            (0..<perColumn).flatMap { row ->
                val middleX = column + 0.5
                val middleY = INSET + step * (row + 0.5)
                val stop = (perColumn - 1 - row) * columns + column + 1
                val isLit = !isLive || stop == lit
                if (stop > stops) return@flatMap emptyList()
                listOf(
                    square(middleX, middleY, 0.24, PLATE_HIGH, 0.9, SILVER, button = stop),
                    square(middleX + 0.32, middleY - 0.18, 0.05, PLATE_HIGH, 0.5, if (isLit) AMBER else UNLIT, glows = isLit, button = stop),
                )
            }
        }
    }

    /**
     * A button for each side's doors laid out as the car is seen from above, what is ahead of the panel's user at the far edge, or
     * the car's front where the panel goes by the car: the top and bottom
     * doors at the left corners, and every door's in the middle.
     */
    fun doorButtons(): List<ControlPart> {
        val step = (2 - 2 * INSET) / 3
        val laidOut = listOf(
            Triple(0, 0, DoorSide.TOP), Triple(1, 0, DoorSide.FRONT), Triple(0, 1, DoorSide.LEFT),
            Triple(2, 1, DoorSide.RIGHT), Triple(1, 2, DoorSide.BACK), Triple(0, 2, DoorSide.BOTTOM),
        )
        fun middleOf(place: Int) = INSET + step * (place + 0.5)
        val sides = laidOut.map { (column, row, side) ->
            val colour = if (side == DoorSide.TOP || side == DoorSide.BOTTOM) AMBER else SILVER
            square(middleOf(column), middleOf(row), 0.2, PLATE_HIGH, 0.9, colour, button = DoorButtons.of(side))
        }
        val every = square(middleOf(1), middleOf(1), 0.22, PLATE_HIGH, 1.1, RED, button = DoorButtons.ALL_DOORS)
        return listOf(plate(2, 2)) + sides + every
    }

    /** How low a button set in stands, its top off the face, in sixteenths. */
    private const val SET_IN_HIGH = 0.55

    /** How far apart a steering lever's notches stand across its slot, in cells. */
    private const val STEERING_NOTCH_APART = 0.26

    /**
     * A lever in a slot running left to right, standing [position] notches from its left end: left, straight on and right, as
     * [Steering] numbers them, each marked beside the slot.
     */
    fun steering(position: Double = Steering.STRAIGHT.ordinal.toDouble()): List<ControlPart> {
        val middle = 0.5 + (position - Steering.STRAIGHT.ordinal) * STEERING_NOTCH_APART
        val marks = Steering.entries.map { notch ->
            val across = 0.5 + (notch.ordinal - Steering.STRAIGHT.ordinal) * STEERING_NOTCH_APART
            ControlPart(across - 0.02, 0.72, across + 0.02, 0.8, PLATE_HIGH, 0.45, if (notch == Steering.STRAIGHT) AMBER else WHITE)
        }
        return listOf(
            plate(1, 1),
            ControlPart(0.18, 0.44, 0.82, 0.56, PLATE_HIGH, 0.4, SLOT),
        ) + marks + listOf(
            ControlPart(middle - 0.04, 0.46, middle + 0.04, 0.54, 0.4, 2.2, SILVER),
            ControlPart(middle - 0.1, 0.4, middle + 0.1, 0.6, 2.2, 2.9, AMBER),
        )
    }

    /** Three buttons, one for each way a car's orientation is set: by the anchors, locked and unlocked; [chosen]'s set in. */
    fun orientationSelector(chosen: Int? = null): List<ControlPart> {
        val across = listOf(0.24 to WHITE, 0.5 to BLUE, 0.76 to SILVER)
        val buttons = across.mapIndexed { index, (middle, colour) ->
            val number = OrientationMode.entries[index].ordinal
            square(middle, 0.5, 0.1, PLATE_HIGH, if (number == chosen) SET_IN_HIGH else 1.0, colour, button = number)
        }
        return listOf(plate(1, 1)) + buttons
    }

    /** A small amber screen showing the priority, and a knob under it; its writing a bar where it shows nothing yet. */
    fun prioritySetter(isLive: Boolean = false) = listOfNotNull(
        plate(1, 1),
        ControlPart(0.18, 0.18, 0.82, 0.46, PLATE_HIGH, 0.45, AMBER_SCREEN, glows = true),
        ControlPart(0.28, 0.27, 0.72, 0.37, 0.45, 0.5, AMBER, glows = true).takeUnless { isLive },
        square(0.5, 0.7, 0.16, PLATE_HIGH, 1.2, SILVER),
    )

    fun pushButton(colour: Int) = listOf(plate(1, 1), square(0.5, 0.5, 0.34, PLATE_HIGH, 0.7, SILVER), square(0.5, 0.5, 0.26, 0.7, 1.8, colour))

    fun mushroomButton() = listOf(plate(1, 1), square(0.5, 0.5, 0.4, PLATE_HIGH, 0.5, YELLOW), square(0.5, 0.5, 0.12, 0.5, 1.6, SILVER), square(0.5, 0.5, 0.3, 1.6, 2.4, RED))

    /** A knob, its mark turned [turned] from pointing at the far edge. */
    fun rotaryKnob(colour: Int, turned: Double = 0.0) = listOf(
        plate(1, 1),
        square(0.5, 0.5, 0.3, PLATE_HIGH, 1.6, colour),
        ControlPart(0.46, 0.2, 0.54, 0.5, 1.6, 1.8, WHITE, turned = turned, pivot = CellPoint(0.5, 0.5)),
    )

    /** How far a toggle's lever moves between on, toward the far edge, and off, in cells. */
    private const val TOGGLE_THROW = 0.24

    fun toggle(colour: Int, guarded: Boolean, isOn: Boolean = true) = listOf(
        plate(1, 1),
        square(0.5, 0.5, 0.2, PLATE_HIGH, 0.6, SLOT),
        (if (isOn) 0.0 else TOGGLE_THROW).let { thrown -> ControlPart(0.44, 0.32 + thrown, 0.56, 0.56 + thrown, 0.6, 2.2, colour) },
    ) + if (guarded) {
        listOf(ControlPart(0.18, 0.2, 0.28, 0.8, PLATE_HIGH, 2.4, SILVER), ControlPart(0.72, 0.2, 0.82, 0.8, PLATE_HIGH, 2.4, SILVER))
    } else {
        emptyList()
    }

    /** A toggle, thrown toward the far edge where the panel's controls go by its user's forward, and back where by the car's. */
    fun controlDirection(follows: ControlsFollow) = toggle(BLUE, guarded = false, isOn = follows == ControlsFollow.PANEL)

    /** A dial with its pointer turned [turned] from straight at the far edge, toward a mark either side. */
    fun dial(turned: Double = 0.0) = listOf(plate(1, 1)) +
        listOf(0.2 to 0.3, 0.5 to 0.16, 0.8 to 0.3).map { (x, y) -> square(x, y, 0.04, PLATE_HIGH, 0.4, WHITE) } +
        listOf(square(0.5, 0.58, 0.26, PLATE_HIGH, 1.4, SILVER), ControlPart(0.47, 0.34, 0.53, 0.58, 1.4, 1.6, SLOT, turned = turned, pivot = CellPoint(0.5, 0.58)))

    /** How far a next stop's screen is from the sides of its cells, and from their far and near edges, and its writing from its sides. */
    private const val SCREEN_FROM_THE_SIDES = 0.2
    private const val SCREEN_FROM_THE_EDGES = 0.22
    private const val WRITING_FROM_THE_SIDES = 0.3

    /** How deep a line on a next stop two rows deep is at the largest and the least, in cells. */
    private const val LARGE_WRITING = 0.75
    private const val LEAST_LARGE_WRITING = 0.46

    /** An amber screen; its writing bars where it shows nothing yet. */
    fun nextStop(columns: Int, rows: Int, isLive: Boolean = false): List<ControlPart> {
        val screen = ControlPart(
            SCREEN_FROM_THE_SIDES, SCREEN_FROM_THE_EDGES, columns - SCREEN_FROM_THE_SIDES, rows - SCREEN_FROM_THE_EDGES,
            PLATE_HIGH, 0.45, AMBER_SCREEN, glows = true,
        )
        if (isLive) return listOf(plate(columns, rows), screen)
        fun bar(left: Double, right: Double) = ControlPart(left, rows * 0.42, right, rows * 0.58, 0.45, 0.5, AMBER, glows = true)
        return listOf(plate(columns, rows), screen, bar(0.32, columns - 0.6), bar(columns - 0.5, columns - 0.32))
    }

    /** [name] on the screen of a next stop of [columns] and [rows]. */
    private fun nextStopWriting(columns: Int, rows: Int, name: String): ControlText {
        val oneRow = ControlText(
            WRITING_FROM_THE_SIDES, SCREEN_FROM_THE_EDGES, columns - WRITING_FROM_THE_SIDES, rows - SCREEN_FROM_THE_EDGES, 0.46, name, AMBER,
        )
        return if (rows == 1) oneRow else oneRow.copy(largest = LARGE_WRITING, least = LEAST_LARGE_WRITING)
    }

    /** A gauge, its needle turned [turned] from pointing left, at nothing. */
    fun speedGauge(turned: Double = 0.0) = listOf(
        plate(1, 1),
        square(0.5, 0.5, 0.36, PLATE_HIGH, 0.6, SILVER),
        square(0.5, 0.5, 0.3, 0.6, 0.7, WHITE),
        ControlPart(0.3, 0.46, 0.5, 0.54, 0.7, 0.8, RED, turned = turned, pivot = CellPoint(0.5, 0.5)),
        square(0.5, 0.5, 0.05, 0.7, 0.9, SLOT),
    )

    /** A lamp of [colour], lit or not. */
    fun lamp(colour: RimeColour, isLit: Boolean = true): List<ControlPart> {
        val lit = 0xFF000000.toInt() or colour.tint
        return listOf(
            plate(1, 1),
            square(0.5, 0.5, 0.3, PLATE_HIGH, 0.8, SILVER),
            square(0.5, 0.5, 0.22, 0.8, 1.3, if (isLit) lit else dimmed(lit), glows = isLit),
        )
    }

    private const val UNLIT = 0xFF4A3A22.toInt()
    private const val DIMMED_TO = 0.35

    private fun dimmed(colour: Int): Int {
        fun channel(shift: Int) = (((colour shr shift) and 0xFF) * DIMMED_TO).toInt() shl shift
        return (colour and 0xFF000000.toInt()) or channel(16) or channel(8) or channel(0)
    }

    /** A knob's turn either way from the far edge at its ends: three eighths of a turn. */
    private const val KNOB_REACH = PI * 0.75

    /** A dial's turn toward the mark either side, at either end of its scale. */
    private const val DIAL_REACH = PI / 3

    /** A gauge's needle sweeps from left, at nothing, round over the top to right, at full. */
    private const val GAUGE_SWEEP = PI

    /** [control] as it looks showing [readings]. */
    fun showing(control: PanelControl, readings: PanelReadings): List<ControlPart> = when (control) {
        PanelControl.SINGLE_STICK_THROTTLE -> singleStick(readings.throttleShare)
        PanelControl.TWIN_STICK_THROTTLE -> twinStick(readings.throttleShare)
        PanelControl.LIFT_BUTTONS -> liftButtons(1, readings.numberOfStopHeadedFor, isLive = true, stops = readings.numberOfStops)
        PanelControl.LIFT_KEYPAD -> liftButtons(2, readings.numberOfStopHeadedFor, isLive = true, stops = readings.numberOfStops)
        PanelControl.TURN_ROUND -> rotaryKnob(COPPER, turned = PI * readings.turnedRound)
        PanelControl.STEERING -> steering(readings.steeringLever)
        PanelControl.PRIORITY -> prioritySetter(isLive = true)
        PanelControl.LOCK_ORIENTATION -> orientationSelector(chosen = readings.orientation.ordinal)
        PanelControl.SWING_LOCK -> toggle(AMBER, guarded = true, isOn = readings.isHeldRigid)
        PanelControl.COMPENSATION -> dial(turned = -DIAL_REACH + 2 * DIAL_REACH * readings.compensation)
        PanelControl.SPEED_LIMIT -> rotaryKnob(YELLOW, turned = -KNOB_REACH + 2 * KNOB_REACH * readings.speedLimitShare)
        PanelControl.DOORS_AT_DOCKS -> toggle(WHITE, guarded = false, isOn = readings.opensDoorsAtDocks)
        in PanelControl.NEXT_STOPS -> nextStop(control.columns, control.rows, isLive = true)
        PanelControl.SPEED_GAUGE -> speedGauge(turned = GAUGE_SWEEP * readings.speedShare)
        PanelControl.STATION_SELECTOR, PanelControl.GO, PanelControl.STOP, PanelControl.DOOR_BUTTONS, PanelControl.CONTROL_DIRECTION,
        PanelControl.RED_LAMP, PanelControl.ORANGE_LAMP, PanelControl.YELLOW_LAMP, PanelControl.GREEN_LAMP,
        PanelControl.CYAN_LAMP, PanelControl.BLUE_LAMP, PanelControl.MAGENTA_LAMP, PanelControl.WHITE_LAMP,
        PanelControl.NEXT_STOP, PanelControl.NEXT_STOP_3X1, PanelControl.NEXT_STOP_4X1, PanelControl.NEXT_STOP_6X1, PanelControl.NEXT_STOP_2X2,
        PanelControl.NEXT_STOP_3X2, PanelControl.NEXT_STOP_4X2, PanelControl.NEXT_STOP_6X2,
        -> control.parts
    }

    /** What [control] writes on its screen showing [readings]. */
    fun writing(control: PanelControl, readings: PanelReadings): List<ControlText> = when (control) {
        in PanelControl.NEXT_STOPS -> listOf(nextStopWriting(control.columns, control.rows, readings.nextStop ?: ""))
        PanelControl.PRIORITY -> listOf(ControlText(0.22, 0.18, 0.78, 0.46, 0.46, readings.priorityNumber.toString(), AMBER))
        else -> emptyList()
    }
}
