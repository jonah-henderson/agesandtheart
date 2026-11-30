package co.voik.agesandtheart.client

import co.voik.agesandtheart.client.ui.DecorationWidget
import co.voik.agesandtheart.client.ui.PanelSurface
import co.voik.agesandtheart.client.ui.PlayerInventoryView
import co.voik.agesandtheart.client.ui.ProgressArrow
import co.voik.agesandtheart.client.ui.RequirementsPanel
import co.voik.agesandtheart.client.ui.SlotView
import co.voik.agesandtheart.desk.DeskSlots
import co.voik.agesandtheart.station.StationMenu
import co.voik.agesandtheart.station.StationSlots
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory

/** A grinder's or a pulper's screen: what it needs, an input, the arrow, the result, and the player's inventory. */
class StationScreen(menu: StationMenu, inventory: Inventory, title: Component) :
    RecipeListingScreen<StationMenu>(menu, inventory, title) {

    private var requirements: RequirementsPanel? = null

    override fun init() {
        super.init()
        inventoryLabelY = DeskSlots.WING_INVENTORY_LABEL_Y

        addRenderableWidget(
            DecorationWidget(PanelSurface.RAISED).also {
                it.setPosition(leftPos, topPos)
                it.setSize(DeskSlots.PANEL_WIDTH, DeskSlots.WING_PANEL_HEIGHT)
            },
        )
        requirements = addRenderableWidget(RequirementsPanel(leftPos, topPos, SUPERCHARGED_DOES) { menu.needs })
        addRenderableWidget(SlotView(leftPos + StationSlots.INPUT_X, topPos + StationSlots.INPUT_Y))
        addRenderableWidget(SlotView(leftPos + StationSlots.OUTPUT_X, topPos + StationSlots.OUTPUT_Y))
        addRenderableWidget(ProgressArrow(leftPos + StationSlots.ARROW_X, topPos + StationSlots.ARROW_Y) { menu.share })
        addRenderableWidget(
            PlayerInventoryView(leftPos + DeskSlots.INVENTORY_X, topPos + DeskSlots.WING_INVENTORY_Y, DeskSlots.HOTBAR_DROP),
        )
    }

    override fun hasClickedOutside(mouseX: Double, mouseY: Double, left: Int, top: Int): Boolean =
        super.hasClickedOutside(mouseX, mouseY, left, top) && requirements?.covers(mouseX, mouseY) != true

    private companion object {
        val SUPERCHARGED_DOES: Component = Component.translatable("need.agesandtheart.power.supercharged.station")
    }
}
