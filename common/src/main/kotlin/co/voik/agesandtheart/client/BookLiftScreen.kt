package co.voik.agesandtheart.client

import co.voik.agesandtheart.book.BookLiftMenu
import co.voik.agesandtheart.client.ui.DecorationWidget
import co.voik.agesandtheart.client.ui.PanelSurface
import co.voik.agesandtheart.client.ui.RequirementsPanel
import co.voik.agesandtheart.desk.DeskSlots
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory

/** A book lift's screen: its requirements panel and nothing else, as wide as its title. */
class BookLiftScreen(menu: BookLiftMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<BookLiftMenu>(menu, inventory, title, widthFor(title), HEIGHT) {

    override fun init() {
        super.init()
        inventoryLabelY = OFFSCREEN
        addRenderableWidget(
            DecorationWidget(PanelSurface.RAISED).also {
                it.setPosition(leftPos, topPos)
                it.setSize(imageWidth, imageHeight)
            },
        )
        addRenderableWidget(RequirementsPanel(leftPos + MARGIN, topPos + RequirementsPanel.TOP, SUPERCHARGED_DOES) { menu.needs })
    }

    private companion object {
        val SUPERCHARGED_DOES: Component = Component.translatable("need.agesandtheart.power.supercharged.lift")

        const val MARGIN = DeskSlots.INVENTORY_X
        const val OFFSCREEN = 10_000
        val HEIGHT = RequirementsPanel.TOP + RequirementsPanel.heightFor(BookLiftMenu.NEEDS.size) + MARGIN

        fun widthFor(title: Component): Int =
            maxOf(RequirementsPanel.WIDTH, Minecraft.getInstance().font.width(title)) + 2 * MARGIN
    }
}
