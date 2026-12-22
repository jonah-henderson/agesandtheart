package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.ChooseSpeedLimitPayload
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.SetSpeedLimitPayload
import co.voik.agesandtheart.locomotion.SpeedLimitNames
import co.voik.agesandtheart.locomotion.ride.SpeedLimit
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** The speed limit control's screen: the most the car may go typed in blocks a second, or no limit. */
class SpeedLimitScreen(private val lineId: Int, private val limit: SpeedLimit?) : Screen(text("title")) {
    private val typed = EditBox(Minecraft.getInstance().font, WIDTH, Button.DEFAULT_HEIGHT, text("limit"))
    private val done = Button.builder(text("done")) { set(typedLimit()) }.width(WIDTH).build()

    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        val slowest = SpeedLimitNames.of(SpeedLimit(SpeedLimit.SLOWEST))
        val fastest = SpeedLimitNames.of(SpeedLimit(SpeedLimit.FASTEST))
        layout.addChild(StringWidget(text("limit_label", slowest, fastest), font))
        typed.setMaxLength(MOST_TYPED)
        typed.value = limit?.let(SpeedLimitNames::of).orEmpty()
        typed.setResponder { done.active = typedLimit() != null }
        done.active = typedLimit() != null
        layout.addChild(typed)
        layout.addChild(done)
        layout.addChild(Button.builder(text("none")) { set(null) }.width(WIDTH).build())
        layout.addChild(Button.builder(text("cancel")) { onClose() }.width(WIDTH).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
        setInitialFocus(typed)
    }

    /** The limit typed, where it is one a car may have: a comma taken for a point. */
    private fun typedLimit(): SpeedLimit? = typed.value.trim().replace(',', '.').toDoubleOrNull()?.let(SpeedLimit::of)

    private fun set(chosen: SpeedLimit?) {
        sendToServer(SetSpeedLimitPayload(lineId, chosen))
        onClose()
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val SPACING = 4
        private const val WIDTH = 200
        private const val MOST_TYPED = 5

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("speed_limit_screen.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: ChooseSpeedLimitPayload) {
            Minecraft.getInstance().setScreenAndShow(SpeedLimitScreen(payload.lineId, payload.limit))
        }
    }
}
