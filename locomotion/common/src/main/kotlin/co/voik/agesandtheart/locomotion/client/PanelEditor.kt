package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.ui.Palette
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.panel.PanelAbilities
import co.voik.agesandtheart.locomotion.panel.PanelCategory
import co.voik.agesandtheart.locomotion.panel.PanelControl
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * What a panel's editor is doing: the controls on the face, and the one held by the mouse, if any; only those that apply to
 * what the panel controls, its [abilities], may be taken from the catalogue.
 */
class PanelEditing(var layout: PanelLayout, val abilities: PanelAbilities) {

    /**
     * A control being dragged, held [grabAcross] and [grabDown] cells in from its far left corner; [liftedFrom] is where it
     * was on the face, if it came from there rather than the catalogue.
     */
    data class Held(val control: PanelControl, val grabAcross: Double, val grabDown: Double, val liftedFrom: PlacedControl?) {

        /** It put down with its far left cell at [column] and [row], in the mode it was in. */
        fun placedAt(column: Int, row: Int): PlacedControl =
            liftedFrom?.copy(column = column, row = row) ?: PlacedControl(control, column, row)
    }

    var held: Held? = null

    /**
     * A control on the face pressed and not yet dragged, held [grabAcross] and [grabDown] cells in from its far left corner,
     * pressed with the mouse at [pressedX] and [pressedY]: let go there, it is clicked, and moved on to its next mode.
     */
    data class Pressed(val placed: PlacedControl, val grabAcross: Double, val grabDown: Double, val pressedX: Double, val pressedY: Double)

    var pressed: Pressed? = null

    fun press(placed: PlacedControl, grabAcross: Double, grabDown: Double, mouseX: Double, mouseY: Double) {
        pressed = Pressed(placed, grabAcross, grabDown, mouseX, mouseY)
    }

    /** The mouse dragged to [mouseX] and [mouseY]: a control pressed is lifted off the face once it has moved far enough to be a drag. */
    fun dragTo(mouseX: Double, mouseY: Double) {
        val pressing = pressed ?: return
        val movedFarEnough = abs(mouseX - pressing.pressedX) >= DRAG_STARTS_AFTER || abs(mouseY - pressing.pressedY) >= DRAG_STARTS_AFTER
        if (!movedFarEnough) return
        pressed = null
        liftOffTheFace(pressing.placed, pressing.grabAcross, pressing.grabDown)
    }

    /** Let go of a control pressed and never dragged: clicked, it moves on to its next mode. False where none was pressed. */
    fun clickPressed(): Boolean {
        val pressing = pressed ?: return false
        pressed = null
        if (pressing.placed.hasModes) layout = layout.withModeMovedOn(pressing.placed)
        return true
    }

    fun pickFromCatalogue(control: PanelControl) {
        if (control.appliesTo(abilities)) held = Held(control, control.columns / 2.0, control.rows / 2.0, null)
    }

    fun liftOffTheFace(placed: PlacedControl, grabAcross: Double, grabDown: Double) {
        layout = layout.without(placed)
        held = Held(placed.control, grabAcross, grabDown, placed)
    }

    /** Lets go of what is held: it lands where it fits, goes back where it was if it does not, and dropped off the face, is gone. */
    fun letGo(landingAt: Pair<Int, Int>?) {
        val dropped = held ?: return
        held = null
        val fitsThere = landingAt != null && layout.fits(dropped.control, landingAt.first, landingAt.second)
        val putBack = dropped.liftedFrom?.takeIf { landingAt != null }
        layout = when {
            fitsThere -> layout.with(dropped.placedAt(landingAt.first, landingAt.second))
            putBack != null -> layout.with(putBack)
            else -> layout
        }
    }

    companion object {
        /** How far the mouse moves, in pixels, from where it pressed a control before it is dragged rather than clicked. */
        private const val DRAG_STARTS_AFTER = 3.0

        fun nameOf(control: PanelControl): Component =
            Component.translatable("panel_control.${Locomotion.MOD_ID}.${control.serializedName}")

        /** What a control on the face says when hovered: its name, and where it has modes, the one it is in and how to change it. */
        fun hoverLinesOf(placed: PlacedControl): List<Component> {
            val mode = placed.modeKey ?: return listOf(nameOf(placed.control))
            return listOf(
                nameOf(placed.control),
                Component.translatable("call.${Locomotion.MOD_ID}.$mode"),
                Component.translatable("panel.${Locomotion.MOD_ID}.click_to_change_mode").withStyle(ChatFormatting.GRAY),
            )
        }

        /** How a control placed is worked other than by hand, in the rider's own keys; null where it is only worked by hand. */
        fun keysHintOf(control: PanelControl): Component? {
            val options = Minecraft.getInstance().options
            val (key, one, other) = when {
                control.isAThrottle -> Triple("drive_keys_hint", options.keyUp, options.keyDown)
                control == PanelControl.STEERING -> Triple("steer_keys_hint", options.keyLeft, options.keyRight)
                else -> return null
            }
            return Component.translatable("panel.${Locomotion.MOD_ID}.$key", one.translatedKeyMessage, other.translatedKeyMessage)
        }

        fun whyItDoesNotApply(control: PanelControl): Component =
            Component.translatable("panel.${Locomotion.MOD_ID}.does_not_apply.${control.serializedName}")

        fun nameOf(category: PanelCategory): Component =
            Component.translatable("panel_category.${Locomotion.MOD_ID}.${category.serializedName}")
    }
}

/** Each control drawn from above, as the editor shows it, [cell] pixels to a cell of the face. */
object ControlIcons {
    private const val SHADED = 0.6
    private const val RAISED_ENOUGH_TO_SHADE = 1.0
    private const val HELD_ALPHA = 0xC0

    fun draw(graphics: GuiGraphicsExtractor, control: PanelControl, left: Int, top: Int, cell: Int, isHeld: Boolean = false) {
        for (part in control.parts) {
            val partLeft = left + (part.left * cell).roundToInt()
            val partTop = top + (part.top * cell).roundToInt()
            val partRight = maxOf(partLeft + 1, left + (part.right * cell).roundToInt())
            val partBottom = maxOf(partTop + 1, top + (part.bottom * cell).roundToInt())
            val colour = if (isHeld) withAlpha(part.colour, HELD_ALPHA) else part.colour
            graphics.fill(partLeft, partTop, partRight, partBottom, colour)
            val isRaised = part.high - part.low >= RAISED_ENOUGH_TO_SHADE && partRight - partLeft > 2 && partBottom - partTop > 2
            if (isRaised) {
                val shadow = shaded(colour)
                graphics.fill(partLeft, partBottom - 1, partRight, partBottom, shadow)
                graphics.fill(partRight - 1, partTop, partRight, partBottom, shadow)
            }
        }
    }

    private fun withAlpha(colour: Int, alpha: Int): Int = (colour and 0x00FFFFFF) or (alpha shl 24)

    private fun shaded(colour: Int): Int {
        fun channel(shift: Int) = (((colour shr shift) and 0xFF) * SHADED).toInt() shl shift
        return (colour and 0xFF000000.toInt()) or channel(16) or channel(8) or channel(0)
    }
}

/** The panel's face, a grid of cells that controls are dropped on, lifted off and right-clicked away from. */
class PanelFaceWidget(private val editing: PanelEditing) :
    AbstractWidget(0, 0, PanelLayout.COLUMNS * CELL + 2 * FRAME, PanelLayout.ROWS * CELL + 2 * FRAME, Component.empty()) {

    private val gridLeft: Int get() = x + FRAME
    private val gridTop: Int get() = y + FRAME

    private fun cellsAcross(mouseX: Double): Double = (mouseX - gridLeft) / CELL

    private fun cellsDown(mouseY: Double): Double = (mouseY - gridTop) / CELL

    fun isOverTheGrid(mouseX: Double, mouseY: Double): Boolean {
        val across = cellsAcross(mouseX)
        val down = cellsDown(mouseY)
        return across >= 0 && down >= 0 && across < PanelLayout.COLUMNS && down < PanelLayout.ROWS
    }

    /** Where the held control's far left cell would land with the mouse at [mouseX] and [mouseY], if over the grid. */
    fun landingFor(held: PanelEditing.Held, mouseX: Double, mouseY: Double): Pair<Int, Int>? {
        if (!isOverTheGrid(mouseX, mouseY)) return null
        val column = (cellsAcross(mouseX) - held.grabAcross + HALF_A_CELL).let(::floor).toInt()
        val row = (cellsDown(mouseY) - held.grabDown + HALF_A_CELL).let(::floor).toInt()
        return column to row
    }

    private fun placedUnder(mouseX: Double, mouseY: Double): PlacedControl? {
        if (!isOverTheGrid(mouseX, mouseY)) return null
        return editing.layout.at(floor(cellsAcross(mouseX)).toInt(), floor(cellsDown(mouseY)).toInt())
    }

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        graphics.fill(x, y, x + width, y + height, FRAME_COLOUR)
        graphics.fill(gridLeft, gridTop, gridLeft + PanelLayout.COLUMNS * CELL, gridTop + PanelLayout.ROWS * CELL, FACE_COLOUR)
        drawGrid(graphics)
        for (placed in editing.layout.placed) {
            ControlIcons.draw(graphics, placed.control, gridLeft + placed.column * CELL, gridTop + placed.row * CELL, CELL)
        }
        val held = editing.held
        if (held == null) {
            placedUnder(mouseX.toDouble(), mouseY.toDouble())?.let { hovered ->
                fillCells(graphics, hovered.column, hovered.row, hovered.control, HOVERED)
                graphics.setComponentTooltipForNextFrame(Minecraft.getInstance().font, PanelEditing.hoverLinesOf(hovered), mouseX, mouseY)
            }
            return
        }
        val landing = landingFor(held, mouseX.toDouble(), mouseY.toDouble()) ?: return
        val fits = editing.layout.fits(held.control, landing.first, landing.second)
        fillCells(graphics, landing.first, landing.second, held.control, if (fits) FITS else DOES_NOT_FIT)
    }

    private fun drawGrid(graphics: GuiGraphicsExtractor) {
        for (column in 0..PanelLayout.COLUMNS) {
            for (row in 0..PanelLayout.ROWS) {
                val dotX = gridLeft + column * CELL
                val dotY = gridTop + row * CELL
                graphics.fill(dotX - 1, dotY - 1, dotX + 1, dotY + 1, GRID_DOT)
            }
        }
    }

    private fun fillCells(graphics: GuiGraphicsExtractor, column: Int, row: Int, control: PanelControl, colour: Int) {
        val left = gridLeft + maxOf(0, column) * CELL
        val top = gridTop + maxOf(0, row) * CELL
        val right = gridLeft + minOf(PanelLayout.COLUMNS, column + control.columns) * CELL
        val bottom = gridTop + minOf(PanelLayout.ROWS, row + control.rows) * CELL
        graphics.fill(left, top, right, bottom, colour)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val placed = placedUnder(event.x(), event.y()) ?: return false
        when (event.button()) {
            LEFT_BUTTON -> editing.press(placed, cellsAcross(event.x()) - placed.column, cellsDown(event.y()) - placed.row, event.x(), event.y())
            RIGHT_BUTTON -> editing.layout = editing.layout.without(placed)
            else -> return false
        }
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) = Unit

    companion object {
        const val CELL = 28
        private const val FRAME = 4
        private const val HALF_A_CELL = 0.5
        const val LEFT_BUTTON = InputConstants.MOUSE_BUTTON_LEFT
        const val RIGHT_BUTTON = InputConstants.MOUSE_BUTTON_RIGHT

        private val FRAME_COLOUR = 0xFF26282A.toInt()
        private val FACE_COLOUR = 0xFF4B5054.toInt()
        private val GRID_DOT = 0xFF6A7075.toInt()
        private const val HOVERED = 0x30FFFFFF
        private const val FITS = 0x6040E060
        private const val DOES_NOT_FIT = 0x60E04040
    }
}

/** Every control, by kind, to drag onto the face; scrolled with the wheel when they do not all fit. */
class ControlCatalogue(private val editing: PanelEditing, width: Int, height: Int) : AbstractWidget(0, 0, width, height, Component.empty()) {

    private sealed interface Row {
        val height: Int
    }

    private data class Heading(val category: PanelCategory) : Row {
        override val height: Int get() = HEADING_HEIGHT
    }

    private data class Entry(val control: PanelControl) : Row {
        override val height: Int get() = maxOf(control.rows * ICON_CELL, LINE_HEIGHT) + ENTRY_GAP
    }

    private val rows: List<Row> = PanelCategory.entries.flatMap { category ->
        listOf(Heading(category)) + PanelControl.entries.filter { it.category == category }.map(::Entry)
    }

    private val contentHeight: Int = rows.sumOf(Row::height)

    private var scrolled = 0

    private fun rowsWithTops(): List<Pair<Row, Int>> =
        rows.runningFold(0) { top, row -> top + row.height }.zip(rows) { top, row -> row to y + top - scrolled }

    private fun entryUnder(mouseX: Double, mouseY: Double): Entry? {
        if (!isMouseOver(mouseX, mouseY)) return null
        val found = rowsWithTops().firstOrNull { (row, top) -> mouseY >= top && mouseY < top + row.height }
        return found?.first as? Entry
    }

    override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        val font = Minecraft.getInstance().font
        val hovered = entryUnder(mouseX.toDouble(), mouseY.toDouble()).takeIf { editing.held == null }
        graphics.enableScissor(x, y, x + width, y + height)
        for ((row, top) in rowsWithTops()) {
            when (row) {
                is Heading -> {
                    graphics.text(font, PanelEditing.nameOf(row.category), x + INSET, top + HEADING_TEXT_DROP, Palette.TEXT, false)
                    graphics.fill(x + INSET, top + row.height - 2, x + width - INSET, top + row.height - 1, Palette.FAINT)
                }
                is Entry -> {
                    val applies = row.control.appliesTo(editing.abilities)
                    if (row == hovered) graphics.fill(x, top, x + width, top + row.height, Palette.HOVER)
                    ControlIcons.draw(graphics, row.control, x + INSET, top + ENTRY_GAP / 2, ICON_CELL)
                    if (!applies) graphics.fill(x + INSET, top, x + INSET + ICON_COLUMN, top + row.height, FADED)
                    val textTop = top + (row.height - LINE_HEIGHT) / 2 + 1
                    val ink = if (applies) Palette.TEXT else Palette.FAINT
                    graphics.text(font, PanelEditing.nameOf(row.control), x + INSET + ICON_COLUMN, textTop, ink, false)
                    val explainsWhyNot = !applies && row == hovered
                    val keysHint = PanelEditing.keysHintOf(row.control)?.copy()?.withStyle(ChatFormatting.GRAY)
                    val tooltip = listOfNotNull(PanelEditing.whyItDoesNotApply(row.control).takeIf { explainsWhyNot }, keysHint)
                    if (row == hovered && tooltip.isNotEmpty()) graphics.setComponentTooltipForNextFrame(font, tooltip, mouseX, mouseY)
                }
            }
        }
        graphics.disableScissor()
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != PanelFaceWidget.LEFT_BUTTON) return false
        val entry = entryUnder(event.x(), event.y()) ?: return false
        editing.pickFromCatalogue(entry.control)
        return true
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
        if (!isMouseOver(mouseX, mouseY)) return false
        val furthest = maxOf(0, contentHeight - height)
        scrolled = (scrolled - (scrollY * SCROLL_STEP).roundToInt()).coerceIn(0, furthest)
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) = Unit

    private companion object {
        const val ICON_CELL = 8
        const val ICON_COLUMN = PanelLayout.COLUMNS * ICON_CELL + 6
        const val INSET = 3
        const val LINE_HEIGHT = 9
        const val HEADING_HEIGHT = 16
        const val HEADING_TEXT_DROP = 4
        const val ENTRY_GAP = 4
        const val SCROLL_STEP = 12

        /** Laid over a control that does not apply, the panel's own grey let most of the way through. */
        const val FADED = 0xB0C6C6C6.toInt()
    }
}
