package co.voik.agesandtheart.locomotion.panel

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder

/** A control on a panel's face, its far left cell at [column] and [row]; a lamp lit as its [lamp] setting says, and what says whose forward the panel goes by, [follows]. */
data class PlacedControl(
    val control: PanelControl,
    val column: Int,
    val row: Int,
    val lamp: LampSetting = LampSetting.STEADY,
    val follows: ControlsFollow = ControlsFollow.PANEL,
) {
    val right: Int get() = column + control.columns
    val bottom: Int get() = row + control.rows

    /** How it looks showing [readings], as [PanelControl.partsShowing] has it and a lamp lit as it is set. */
    fun partsShowing(readings: PanelReadings?): List<ControlPart> {
        if (control == PanelControl.CONTROL_DIRECTION) return ControlLooks.controlDirection(follows)
        val lampColour = control.lampColour
        return if (readings != null && lampColour != null) ControlLooks.lamp(lampColour, lamp.isLitBy(readings)) else control.partsShowing(readings)
    }

    /** Whether a click only moves it on to another mode, as a lamp's setting is. */
    val hasModes: Boolean get() = modeKey != null

    /** The mode it is in, as its name among the `call.` lang keys, where it has modes. */
    val modeKey: String? get() = when {
        control.isALamp -> lamp.key
        control == PanelControl.CONTROL_DIRECTION -> "controls_follow_${follows.serializedName}"
        else -> null
    }

    /** This moved on to its next mode, where it has modes. */
    fun withModeMovedOn(): PlacedControl = when {
        control.isALamp -> copy(lamp = lamp.next)
        control == PanelControl.CONTROL_DIRECTION -> copy(follows = follows.other)
        else -> this
    }

    fun covers(cellColumn: Int, cellRow: Int): Boolean = cellColumn in column..<right && cellRow in row..<bottom

    fun overlaps(other: PlacedControl): Boolean =
        column < other.right && other.column < right && row < other.bottom && other.row < bottom

    companion object {
        val CODEC: Codec<PlacedControl> = RecordCodecBuilder.create { instance ->
            instance.group(
                PanelControl.CODEC.fieldOf("control").forGetter(PlacedControl::control),
                Codec.INT.fieldOf("column").forGetter(PlacedControl::column),
                Codec.INT.fieldOf("row").forGetter(PlacedControl::row),
                LampSetting.CODEC.optionalFieldOf("lamp", LampSetting.STEADY).forGetter(PlacedControl::lamp),
                ControlsFollow.CODEC.optionalFieldOf("follows", ControlsFollow.PANEL).forGetter(PlacedControl::follows),
            ).apply(instance, ::PlacedControl)
        }
    }
}

/**
 * The controls on a panel's face: a fixed grid [COLUMNS] across and [ROWS] deep, counted from the far left as its user sees
 * it, each control taking cells of its own size and none sharing one.
 */
data class PanelLayout(val placed: List<PlacedControl> = emptyList()) {

    val isBlank: Boolean get() = placed.isEmpty()

    /** Whose forward its controls go by: its user's, unless a control on it says otherwise. */
    val follows: ControlsFollow
        get() = placed.firstOrNull { it.control == PanelControl.CONTROL_DIRECTION }?.follows ?: ControlsFollow.PANEL

    /** The control covering the cell at [column] and [row], if any. */
    fun at(column: Int, row: Int): PlacedControl? = placed.firstOrNull { it.covers(column, row) }

    /** Whether [control] would fit with its far left cell at [column] and [row], on the face and clear of the rest. */
    fun fits(control: PanelControl, column: Int, row: Int): Boolean {
        val wanted = PlacedControl(control, column, row)
        return isOnTheFace(wanted) && placed.none(wanted::overlaps)
    }

    /** This with [added] on it; a second control saying whose forward the panel goes by says what the first does. */
    fun with(added: PlacedControl): PanelLayout {
        val alreadySays = placed.firstOrNull { it.control == PanelControl.CONTROL_DIRECTION && it.control == added.control }
        return PanelLayout(placed + if (alreadySays != null) added.copy(follows = alreadySays.follows) else added)
    }

    fun without(removed: PlacedControl): PanelLayout = PanelLayout(placed - removed)

    /** This with the control [clicked] moved on to its next mode, and with it any other that says the same of the whole panel. */
    fun withModeMovedOn(clicked: PlacedControl): PanelLayout {
        val changed = clicked.withModeMovedOn()
        return PanelLayout(
            placed.map {
                when {
                    it == clicked -> changed
                    it.control == PanelControl.CONTROL_DIRECTION && changed.control == it.control -> it.copy(follows = changed.follows)
                    else -> it
                }
            },
        )
    }

    /**
     * This, less any control off the face, on cells another already took, or that does not apply where it is: what a client
     * may send is not trusted.
     */
    fun tidied(abilities: PanelAbilities = PanelAbilities.ANY_CAR): PanelLayout {
        fun isKept(next: PlacedControl, kept: List<PlacedControl>) =
            isOnTheFace(next) && kept.none(next::overlaps) && next.control.appliesTo(abilities)
        return PanelLayout(placed.fold(emptyList()) { kept, next -> if (isKept(next, kept)) kept + next else kept })
    }

    companion object {
        const val COLUMNS = 6
        const val ROWS = 4

        val BLANK = PanelLayout()

        private fun isOnTheFace(placed: PlacedControl): Boolean =
            placed.column >= 0 && placed.row >= 0 && placed.right <= COLUMNS && placed.bottom <= ROWS

        val CODEC: Codec<PanelLayout> = PlacedControl.CODEC.listOf().xmap(::PanelLayout, PanelLayout::placed)
    }
}
