package co.voik.agesandtheart.locomotion.panel

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder

/** A control on a panel's face, its far left cell at [column] and [row]; a lamp lit as its [lamp] setting says. */
data class PlacedControl(val control: PanelControl, val column: Int, val row: Int, val lamp: LampSetting = LampSetting.STEADY) {
    val right: Int get() = column + control.columns
    val bottom: Int get() = row + control.rows

    /** How it looks showing [readings], as [PanelControl.partsShowing] has it and a lamp lit as it is set. */
    fun partsShowing(readings: PanelReadings?): List<ControlPart> {
        val lampColour = control.lampColour
        return if (readings != null && lampColour != null) ControlLooks.lamp(lampColour, lamp.isLitBy(readings)) else control.partsShowing(readings)
    }

    /** A lamp with its setting moved on a click. */
    fun withLampMovedOn(): PlacedControl = copy(lamp = lamp.next)

    /** Whether a click moves it on to another mode, as a lamp's setting is. */
    val hasModes: Boolean get() = control.isALamp

    /** The mode it is in, as its name among the `call.` lang keys, where it has modes. */
    val modeKey: String? get() = if (control.isALamp) lamp.key else null

    /** This moved on to its next mode, where it has modes. */
    fun withModeMovedOn(): PlacedControl = if (control.isALamp) withLampMovedOn() else this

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

    /** The control covering the cell at [column] and [row], if any. */
    fun at(column: Int, row: Int): PlacedControl? = placed.firstOrNull { it.covers(column, row) }

    /** Whether [control] would fit with its far left cell at [column] and [row], on the face and clear of the rest. */
    fun fits(control: PanelControl, column: Int, row: Int): Boolean {
        val wanted = PlacedControl(control, column, row)
        return isOnTheFace(wanted) && placed.none(wanted::overlaps)
    }

    fun with(control: PanelControl, column: Int, row: Int, lamp: LampSetting = LampSetting.STEADY): PanelLayout =
        PanelLayout(placed + PlacedControl(control, column, row, lamp))

    fun without(removed: PlacedControl): PanelLayout = PanelLayout(placed - removed)

    /** This with [changed] put in the place of the control at the same cells. */
    fun replacing(changed: PlacedControl): PanelLayout =
        PanelLayout(placed.map { if (it.column == changed.column && it.row == changed.row && it.control == changed.control) changed else it })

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
