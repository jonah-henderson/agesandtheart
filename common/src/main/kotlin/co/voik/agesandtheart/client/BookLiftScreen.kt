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

/** A book lift's screen: a panel holding its title, as wide as the title or its requirements strip, the strip above it. */
class BookLiftScreen(menu: BookLiftMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<BookLiftMenu>(menu, inventory, title, widthFor(title), HEIGHT) {

    private var requirements: RequirementsPanel? = null

    override fun init() {
        super.init()
        inventoryLabelY = OFFSCREEN
        addRenderableWidget(
            DecorationWidget(PanelSurface.RAISED).also {
                it.setPosition(leftPos, topPos)
                it.setSize(imageWidth, imageHeight)
            },
        )
        requirements = addRenderableWidget(RequirementsPanel(leftPos, topPos, SUPERCHARGED_DOES) { menu.needs })
    }

    override fun hasClickedOutside(mouseX: Double, mouseY: Double, left: Int, top: Int): Boolean =
        super.hasClickedOutside(mouseX, mouseY, left, top) && requirements?.covers(mouseX, mouseY) != true

    private companion object {
        val SUPERCHARGED_DOES: Component = Component.translatable("need.agesandtheart.power.supercharged.lift")

        const val MARGIN = DeskSlots.INVENTORY_X
        const val OFFSCREEN = 10_000

        /** The title's line, from where vanilla sets it to as far below it again. */
        const val TITLE_Y = 6
        val HEIGHT = TITLE_Y + Minecraft.getInstance().font.lineHeight + TITLE_Y

        fun widthFor(title: Component): Int =
            maxOf(RequirementsPanel.widthFor(BookLiftMenu.NEEDS.size), Minecraft.getInstance().font.width(title) + 2 * MARGIN)
    }
}
