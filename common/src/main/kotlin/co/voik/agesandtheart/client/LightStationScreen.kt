package co.voik.agesandtheart.client

import co.voik.agesandtheart.client.ui.DecorationWidget
import co.voik.agesandtheart.client.ui.FlexColumn
import co.voik.agesandtheart.client.ui.LabelledList
import co.voik.agesandtheart.client.ui.Palette
import co.voik.agesandtheart.client.ui.PanelSurface
import co.voik.agesandtheart.client.ui.Rect
import co.voik.agesandtheart.content.LightRiding
import co.voik.agesandtheart.optics.LightStationNamePayload
import co.voik.agesandtheart.optics.LightStationPayload
import co.voik.agesandtheart.optics.LightStationRidePayload
import co.voik.agesandtheart.optics.LightStations
import co.voik.agesandtheart.optics.ListedStation
import co.voik.agesandtheart.optics.Optics
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component

/** Opens a station's screen, kept apart so the block never names a client class directly. */
object LightStationOpener {
    fun open(payload: LightStationPayload) {
        Minecraft.getInstance().setScreenAndShow(LightStationScreen(payload))
    }
}

/**
 * A light station's screen: its name, for anyone to change, and every other named station on its network by name, searched
 * as the archive's pages are. Clicking one rides there in astrite boots; one no lit way leads to is greyed, and so is every
 * one for whoever wears none.
 */
class LightStationScreen(private val payload: LightStationPayload) : Screen(Optics.STATION.name) {

    private lateinit var name: EditBox
    private lateinit var search: EditBox
    private lateinit var list: LabelledList<ListedStation>
    private var titleTop = 0
    private var titleLeft = 0

    private val wearsBoots: Boolean get() = minecraft.player?.let(LightRiding::wornBy) == true

    override fun init() {
        val keptName = if (::name.isInitialized) name.value else payload.name
        val keptFilter = if (::search.isInitialized) search.value else ""
        val panelWidth = minOf(PANEL_WIDTH, width - MARGIN * 2)
        val panelHeight = minOf(PANEL_HEIGHT, height - MARGIN * 2)
        val left = (width - panelWidth) / 2
        val top = (height - panelHeight) / 2
        addRenderableWidget(
            DecorationWidget(PanelSurface.RAISED).also {
                it.setPosition(left, top)
                it.setSize(panelWidth, panelHeight)
            },
        )
        name = addRenderableWidget(boxSaying("name", keptName))
        name.setMaxLength(LightStations.LONGEST_NAME)
        search = addRenderableWidget(boxSaying("search", keptFilter))
        search.setResponder {
            list.resetScroll()
            refresh()
        }
        list = addRenderableWidget(LabelledList(minecraft, Rect(0, 0, 0, 0), ::choose))
        val column = FlexColumn(panelWidth - INSET * 2, panelHeight - CONTENT_TOP - INSET)
        column.add(name, height = LINE)
        column.gap(GAP_UNDER_THE_NAME)
        column.add(search, height = LINE)
        column.gap(GAP)
        column.fill(list)
        column.setPosition(left + INSET, top + CONTENT_TOP)
        column.arrangeElements()
        titleTop = top + TITLE_TOP
        titleLeft = left + INSET
        focused = if (keptName.isEmpty()) name else search
        refresh()
    }

    private fun boxSaying(hint: String, value: String): EditBox {
        val box = EditBox(font, 0, 0, 0, LINE, translated(hint))
        box.setHint(translated(hint))
        box.value = value
        return box
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        graphics.text(font, title, titleLeft, titleTop, Palette.TEXT, false)
        if (payload.others.isEmpty()) {
            graphics.textWithWordWrap(font, translated("empty"), list.x + HINT_INSET, list.y + HINT_INSET, list.width - 2 * HINT_INSET, Palette.FAINT)
        }
    }

    /** A key belongs to whichever box has the caret, or `e` would close the screen mid-word. */
    override fun keyPressed(event: KeyEvent): Boolean {
        val typedIn = listOf(name, search).firstOrNull { it.isFocused } ?: return super.keyPressed(event)
        if (typedIn === name && event.isConfirmation) {
            focused = search
            return true
        }
        if (typedIn.keyPressed(event)) return true
        val leavesTheBox = event.isEscape || event.isCycleFocus
        return if (leavesTheBox) super.keyPressed(event) else true
    }

    override fun isPauseScreen(): Boolean = false

    /** However it is closed, what was typed is its name. */
    override fun removed() {
        super.removed()
        if (name.value.trim() != payload.name) sendToServer(LightStationNamePayload(payload.station, name.value))
    }

    private fun refresh() {
        val needle = search.value.trim().lowercase()
        val shown = payload.others.filter { needle in it.name.lowercase() }
        list.show(shown, label = { it.name }, key = { it.at }, tooltip = ::whyNot, isGreyed = { !mayRideTo(it) })
    }

    private fun mayRideTo(station: ListedStation): Boolean = station.isLit && wearsBoots

    private fun whyNot(station: ListedStation): List<Component> = when {
        !wearsBoots -> listOf(translated("no_boots"))
        !station.isLit -> listOf(translated("dark"))
        else -> emptyList()
    }

    private fun choose(station: ListedStation) {
        if (!mayRideTo(station)) return
        sendToServer(LightStationRidePayload(payload.station, station.at))
        onClose()
    }

    private fun translated(suffix: String): Component = Component.translatable("container.agesandtheart.astrite_terminal.$suffix")

    private companion object {
        const val PANEL_WIDTH = 200
        const val PANEL_HEIGHT = 190
        const val MARGIN = 8
        const val INSET = 8
        const val LINE = 12
        const val GAP = 4
        const val GAP_UNDER_THE_NAME = 8
        const val TITLE_TOP = 7
        const val CONTENT_TOP = 20
        const val HINT_INSET = 2
    }
}
