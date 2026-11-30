package co.voik.agesandtheart.client

import co.voik.agesandtheart.client.ui.DecorationWidget
import co.voik.agesandtheart.client.ui.PanelSurface
import co.voik.agesandtheart.client.ui.PlayerInventoryView
import co.voik.agesandtheart.client.ui.RequirementsPanel
import co.voik.agesandtheart.client.ui.SlotView
import co.voik.agesandtheart.desk.DeskSlots
import co.voik.agesandtheart.optics.AstriteEmitterMenu
import co.voik.agesandtheart.optics.EmitterSlots
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory

/** An astrite emitter's screen: what it needs, the rime crystal in its lens, and the player's inventory. */
class AstriteEmitterScreen(menu: AstriteEmitterMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<AstriteEmitterMenu>(menu, inventory, title, DeskSlots.PANEL_WIDTH, DeskSlots.WING_PANEL_HEIGHT) {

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
        addRenderableWidget(SlotView(leftPos + EmitterSlots.CRYSTAL_X, topPos + EmitterSlots.CRYSTAL_Y))
        addRenderableWidget(
            PlayerInventoryView(leftPos + DeskSlots.INVENTORY_X, topPos + DeskSlots.WING_INVENTORY_Y, DeskSlots.HOTBAR_DROP),
        )
    }

    override fun hasClickedOutside(mouseX: Double, mouseY: Double, left: Int, top: Int): Boolean =
        super.hasClickedOutside(mouseX, mouseY, left, top) && requirements?.covers(mouseX, mouseY) != true

    private companion object {
        val SUPERCHARGED_DOES: Component = Component.translatable("need.agesandtheart.power.supercharged.emitter")
    }
}
