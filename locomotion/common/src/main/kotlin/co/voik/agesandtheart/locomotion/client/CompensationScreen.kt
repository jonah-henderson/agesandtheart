package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.ChooseCompensationPayload
import co.voik.agesandtheart.locomotion.CompensationNames
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.SetCompensationPayload
import co.voik.agesandtheart.locomotion.ride.Pace
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** The compensation control's screen: a slider from perfectly smooth to rough, named in words as it moves. */
class CompensationScreen(private val lineId: Int, pace: Pace) : Screen(text("title")) {
    private var chosen: Pace = pace

    private inner class RoughnessSlider : AbstractSliderButton(0, 0, WIDTH, Button.DEFAULT_HEIGHT, CompensationNames.of(chosen), chosen.compensation) {
        override fun updateMessage() {
            message = CompensationNames.of(chosen)
        }

        override fun applyValue() {
            chosen = Pace.of(value)
        }
    }

    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        layout.addChild(StringWidget(text("ends"), font))
        layout.addChild(RoughnessSlider())
        layout.addChild(Button.builder(text("done")) { set() }.width(WIDTH).build())
        layout.addChild(Button.builder(text("cancel")) { onClose() }.width(WIDTH).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
    }

    private fun set() {
        sendToServer(SetCompensationPayload(lineId, chosen))
        onClose()
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val SPACING = 4
        private const val WIDTH = 200

        private fun text(what: String): Component = Component.translatable("compensation_screen.${Locomotion.MOD_ID}.$what")

        fun received(payload: ChooseCompensationPayload) {
            Minecraft.getInstance().setScreenAndShow(CompensationScreen(payload.lineId, payload.pace))
        }
    }
}
