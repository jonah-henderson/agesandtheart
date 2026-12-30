package co.voik.agesandtheart.client.ui

import net.minecraft.ChatFormatting
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.tooltip.TooltipComponent
import net.minecraft.world.item.ItemStack

/**
 * A tooltip of many short entries under headings, laid out to fit the screen whatever their number: entries joined
 * into lines of about one width, so no line runs off the side, and the lines flowing into columns of one width side by
 * side where there are too many for the screen's height, so none runs off the bottom. One column is simply the case
 * where they fit, drawn the same way.
 *
 * [title] spans the top and [footer] the bottom; each of [sections] is a heading, where it has one, over its entries
 * in [entryColour], and a heading is never left at the foot of a column without a line of its own beneath it.
 */
data class ColumnedTooltip(
    val title: List<Component>,
    val sections: List<Section>,
    val footer: List<Component> = emptyList(),
    val entryColour: ChatFormatting = ChatFormatting.BLUE,
    /** What the thing hovered costs, an item and how much of it, over everything else. */
    val cost: Cost? = null,
) : TooltipComponent {

    data class Cost(val item: ItemStack, val amount: String)

    data class Section(val heading: Component?, val entries: List<String>)
}

/** Draws a [ColumnedTooltip], laid out once for the screen it is shown on. */
class ClientColumnedTooltip(private val tooltip: ColumnedTooltip) : ClientTooltipComponent {

    /** One line in a column: a heading, or entries joined, indented under a heading. */
    private data class Line(val text: Component, val indented: Boolean, val isAHeading: Boolean = false)

    private class Layout(val columns: List<List<Line>>, val columnWidth: Int, val width: Int, val height: Int)

    private var laid: Layout? = null

    private val costHeight: Int = if (tooltip.cost == null) 0 else Palette.ITEM + COST_GAP

    private fun layout(font: Font): Layout = laid ?: layOut(font).also { laid = it }

    override fun getWidth(font: Font): Int = layout(font).width

    override fun getHeight(font: Font): Int = layout(font).height

    override fun extractText(graphics: GuiGraphicsExtractor, font: Font, x: Int, y: Int) {
        val layout = layout(font)
        var top = y
        tooltip.cost?.let { cost ->
            graphics.item(cost.item, x, top)
            graphics.text(font, cost.amount, x + Palette.ITEM + COST_GAP, top + (Palette.ITEM - font.lineHeight) / 2 + 1, WHITE, true)
            top += costHeight
        }
        for (line in tooltip.title) {
            graphics.text(font, line, x, top, WHITE, true)
            top += LINE_HEIGHT
        }
        var left = x
        for (column in layout.columns) {
            column.forEachIndexed { row, line ->
                val indent = if (line.indented) font.width(" ") else 0
                graphics.text(font, line.text, left + indent, top + row * LINE_HEIGHT, WHITE, true)
            }
            left += layout.columnWidth + COLUMN_GAP
        }
        top += (layout.columns.maxOfOrNull { it.size } ?: 0) * LINE_HEIGHT
        for (line in tooltip.footer) {
            graphics.text(font, line, x, top, WHITE, true)
            top += LINE_HEIGHT
        }
    }

    /**
     * The fewest columns that fit the screen's height, their lines filled to [WIDEST_LINE] — to narrower lines where
     * that is still wider than the screen, down to one entry a line.
     */
    private fun layOut(font: Font): Layout {
        val window = Minecraft.getInstance().window
        val roomAcross = window.guiScaledWidth - SCREEN_MARGIN * 2
        val roomDown = window.guiScaledHeight - SCREEN_MARGIN * 2 - costHeight - (tooltip.title.size + tooltip.footer.size) * LINE_HEIGHT
        val rowsPerColumn = (roomDown / LINE_HEIGHT).coerceAtLeast(FEWEST_ROWS)
        val widestEntry = tooltip.sections.flatMap { it.entries }.maxOfOrNull { font.width(it) + font.width(" ") } ?: 0
        var budget = maxOf(WIDEST_LINE, widestEntry)
        while (true) {
            val tried = columnsOf(lines(budget, font), rowsPerColumn, font)
            if (tried.width <= roomAcross || budget <= widestEntry) return tried
            budget = maxOf(budget - NARROWER_BY, widestEntry)
        }
    }

    /** Every section as lines: its heading, then its entries joined into lines no wider than [budget]. */
    private fun lines(budget: Int, font: Font): List<Line> = tooltip.sections.flatMap { section ->
        val heading = section.heading
            ?.let { listOf(Line(it.copy().withStyle(ChatFormatting.GRAY), indented = false, isAHeading = true)) }
            .orEmpty()
        val indented = section.heading != null
        val room = budget - if (indented) font.width(" ") else 0
        val filled = mutableListOf<MutableList<String>>()
        for (entry in section.entries) {
            val line = filled.lastOrNull()
            val fitsOnIt = line != null && font.width((line + entry).joinToString(SEPARATOR)) <= room
            if (fitsOnIt) line += entry else filled += mutableListOf(entry)
        }
        val entries = filled.map { line ->
            Line(Component.literal(line.joinToString(SEPARATOR)).withStyle(tooltip.entryColour), indented = indented)
        }
        heading + entries
    }

    /** [lines] down columns of [rows], a heading carried to the next column rather than left last in one. */
    private fun columnsOf(lines: List<Line>, rows: Int, font: Font): Layout {
        val columns = mutableListOf<MutableList<Line>>(mutableListOf())
        for (line in lines) {
            val column = columns.last()
            val roomLeft = rows - column.size
            val needs = if (line.isAHeading) 2 else 1
            if (column.isNotEmpty() && roomLeft < needs) columns += mutableListOf<Line>()
            columns.last() += line
        }
        val columnWidth = columns.flatten().maxOfOrNull { lineWidth(font, it) } ?: 0
        val across = columnWidth * columns.size + COLUMN_GAP * (columns.size - 1).coerceAtLeast(0)
        val costAcross = tooltip.cost?.let { Palette.ITEM + COST_GAP + font.width(it.amount) } ?: 0
        val ends = maxOf(costAcross, (tooltip.title + tooltip.footer).maxOfOrNull(font::width) ?: 0)
        val down = costHeight + (tooltip.title.size + tooltip.footer.size + (columns.maxOfOrNull { it.size } ?: 0)) * LINE_HEIGHT
        return Layout(columns, columnWidth, maxOf(across, ends), down)
    }

    private fun lineWidth(font: Font, line: Line): Int = font.width(line.text) + if (line.indented) font.width(" ") else 0

    private companion object {
        /** Vanilla's text tooltip line, so this sits beside one without a seam. */
        const val LINE_HEIGHT = 10

        /** How wide a line of entries is filled to at most, so a list of forty is a block rather than one line off the screen. */
        const val WIDEST_LINE = 200

        /** How much narrower each try's lines are, where the last was too wide for the screen. */
        const val NARROWER_BY = 20

        const val COLUMN_GAP = 12

        /** Between a cost's item and its amount, and under both. */
        const val COST_GAP = 2

        /** What the tooltip's frame and the positioner's own clearance take at each edge. */
        const val SCREEN_MARGIN = 8

        /** A column of at least this many however short the screen, so a tiny window still reads as columns. */
        const val FEWEST_ROWS = 4

        const val SEPARATOR = ", "
        const val WHITE = -1
    }
}
