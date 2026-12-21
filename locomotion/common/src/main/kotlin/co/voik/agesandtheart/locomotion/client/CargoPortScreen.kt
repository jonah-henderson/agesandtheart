package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.ui.DecorationWidget
import co.voik.agesandtheart.client.ui.PanelSurface
import co.voik.agesandtheart.client.ui.PlayerInventoryView
import co.voik.agesandtheart.client.ui.SlotView
import co.voik.agesandtheart.desk.DeskSlots
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.cargo.CargoMode
import co.voik.agesandtheart.locomotion.cargo.CargoPortBlockEntity
import co.voik.agesandtheart.locomotion.cargo.CargoPortMenu
import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.CallButtonBlock
import co.voik.agesandtheart.locomotion.cargo.CargoStationsPayload
import co.voik.agesandtheart.locomotion.cargo.SetCargoStationPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Checkbox
import net.minecraft.client.gui.components.ScrollableLayout
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.core.BlockPos
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory

/**
 * A cargo port's screen: its slots, its two filters, the button that turns its mode, and the player's inventory; and, for a
 * port on a car, beside them the stations on the car's track, each checked where the port works.
 */
class CargoPortScreen(menu: CargoPortMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<CargoPortMenu>(menu, inventory, title, DeskSlots.PANEL_WIDTH, CargoPortMenu.PANEL_HEIGHT) {

    private lateinit var modeButton: Button

    private var stations: List<Station>? = pending.remove(menu.containerId)?.let(::stationsOf)

    private class Station(val dock: BlockPos, val shown: Component, var works: Boolean)

    override fun init() {
        super.init()
        val station = stations
        if (station != null) addStations(station)
        inventoryLabelY = CargoPortMenu.INVENTORY_LABEL_Y
        addRenderableWidget(
            DecorationWidget(PanelSurface.RAISED).also {
                it.setPosition(leftPos, topPos)
                it.setSize(DeskSlots.PANEL_WIDTH, CargoPortMenu.PANEL_HEIGHT)
            },
        )
        for (slot in menu.slots.take(CargoPortBlockEntity.SLOTS + CargoPortBlockEntity.FILTER_SLOTS * 2)) {
            addRenderableWidget(SlotView(leftPos + slot.x, topPos + slot.y))
        }
        modeButton = addRenderableWidget(
            Button.builder(modeLabel()) { turnTheMode() }
                .bounds(
                    leftPos + CargoPortMenu.PORT_X,
                    topPos + CargoPortMenu.MODE_Y,
                    DeskSlots.PANEL_WIDTH - CargoPortMenu.PORT_X * 2,
                    CargoPortMenu.MODE_HEIGHT,
                )
                .tooltip(Tooltip.create(translated("mode_explained")))
                .build(),
        )
        addRenderableWidget(
            PlayerInventoryView(leftPos + DeskSlots.INVENTORY_X, topPos + CargoPortMenu.INVENTORY_Y, DeskSlots.HOTBAR_DROP),
        )
    }

    /** The list beside the panel, which moves the panel left to make room where the window has it. */
    private fun addStations(stations: List<Station>) {
        val listWidth = (width - imageWidth - MARGIN * 3).coerceIn(MINIMUM_LIST_WIDTH, LIST_WIDTH)
        leftPos = ((width - imageWidth - listWidth - MARGIN) / 2).coerceAtLeast(MARGIN)
        val list = LinearLayout.vertical().spacing(LIST_SPACING)
        for (station in stations) {
            list.addChild(
                Checkbox.builder(station.shown, font)
                    .selected(station.works)
                    .maxWidth(listWidth - SCROLLBAR_ROOM)
                    .onValueChange { _, works -> setWorks(station, works) }
                    .build(),
            )
        }
        val column = LinearLayout.vertical().spacing(LIST_SPACING)
        column.addChild(StringWidget(translated("stations"), font).also { it.setTooltip(Tooltip.create(translated("stations_explained"))) })
        column.addChild(ScrollableLayout(minecraft, list, imageHeight - STATIONS_TITLE_ROOM))
        column.arrangeElements()
        column.setPosition(leftPos + imageWidth + MARGIN, topPos)
        column.visitWidgets(::addRenderableWidget)
    }

    private fun setWorks(station: Station, works: Boolean) {
        station.works = works
        sendToServer(SetCargoStationPayload(menu.containerId, station.dock, works))
    }

    override fun containerTick() {
        super.containerTick()
        modeButton.message = modeLabel()
    }

    override fun extractLabels(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        super.extractLabels(graphics, mouseX, mouseY)
        graphics.text(font, translated("puts_in"), CargoPortMenu.FILTER_X, CargoPortMenu.LOAD_FILTER_LABEL_Y, LABEL_COLOUR, false)
        graphics.text(font, translated("takes_out"), CargoPortMenu.FILTER_X, CargoPortMenu.UNLOAD_FILTER_LABEL_Y, LABEL_COLOUR, false)
    }

    private fun turnTheMode() {
        val next = CargoMode.entries[(menu.shownMode.ordinal + 1) % CargoMode.entries.size]
        Minecraft.getInstance().gameMode?.handleInventoryButtonClick(menu.containerId, next.ordinal)
    }

    private fun modeLabel(): Component = translated("mode", translated("mode.${menu.shownMode.serializedName}"))

    private fun translated(what: String, vararg about: Any): Component =
        Component.translatable("container.${Locomotion.MOD_ID}.cargo_port.$what", *about)

    companion object {
        /** Vanilla's grey for a container's own labels. */
        private const val LABEL_COLOUR = -12566464

        private const val MARGIN = 8
        private const val LIST_WIDTH = 140
        private const val MINIMUM_LIST_WIDTH = 80
        private const val LIST_SPACING = 2
        private const val SCROLLBAR_ROOM = 10
        private const val STATIONS_TITLE_ROOM = 12

        /** Stations told for a menu whose screen has not opened yet. */
        private val pending = mutableMapOf<Int, CargoStationsPayload>()

        fun received(payload: CargoStationsPayload) {
            val open = Minecraft.getInstance().gui.screen() as? CargoPortScreen
            if (open == null || open.menu.containerId != payload.containerId) {
                pending.clear()
                pending[payload.containerId] = payload
                return
            }
            open.stations = stationsOf(payload)
            open.rebuildWidgets()
        }

        private fun stationsOf(payload: CargoStationsPayload): List<Station> = payload.docks.indices.map { index ->
            val name = payload.names.getOrElse(index) { "" }
            val shown = if (name.isEmpty()) CallButtonBlock.message("stop_number", index + 1) else Component.literal(name)
            Station(payload.docks[index], shown, payload.works.getOrElse(index) { true })
        }
    }
}
