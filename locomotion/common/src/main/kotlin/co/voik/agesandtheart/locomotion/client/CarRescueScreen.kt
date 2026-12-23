package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.OfferRescuePayload
import co.voik.agesandtheart.locomotion.RescueCarPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * The screen for a car stuck where it stands: **Unstuck**, sending it back to a dock free for it, and **Deconstruct**, taking
 * it apart. Each is greyed out where it does not apply, and says what it does when hovered.
 */
class CarRescueScreen(private val offered: OfferRescuePayload) : Screen(text("title")) {
    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        val unstuck = Button.builder(text("unstuck")) { rescue(isDeconstructing = false) }
            .tooltip(Tooltip.create(text("a_dock_is_free"))).width(BUTTON_WIDTH).build()
        unstuck.active = offered.isStuck && offered.hasADockFree
        layout.addChild(unstuck)
        val deconstruct = Button.builder(text("deconstruct")) { rescue(isDeconstructing = true) }
            .tooltip(Tooltip.create(text("nowhere_free"))).width(BUTTON_WIDTH).build()
        deconstruct.active = offered.isStuck
        layout.addChild(deconstruct)
        layout.addChild(Button.builder(text("cancel")) { onClose() }.width(BUTTON_WIDTH).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
    }

    private fun rescue(isDeconstructing: Boolean) {
        sendToServer(RescueCarPayload(offered.lineId, isDeconstructing))
        onClose()
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val SPACING = 6
        private const val BUTTON_WIDTH = 200

        private fun text(what: String): Component = Component.translatable("car_rescue.${Locomotion.MOD_ID}.$what")

        fun received(payload: OfferRescuePayload) {
            Minecraft.getInstance().setScreenAndShow(CarRescueScreen(payload))
        }
    }
}
