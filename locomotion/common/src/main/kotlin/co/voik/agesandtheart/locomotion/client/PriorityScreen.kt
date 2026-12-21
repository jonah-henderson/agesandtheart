package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.ChoosePriorityPayload
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.Priority
import co.voik.agesandtheart.locomotion.PriorityNames
import co.voik.agesandtheart.locomotion.SetPriorityPayload
import co.voik.agesandtheart.locomotion.YieldsTo
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.CycleButton
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** The priority control's screen: what the car gives way to, and its number typed in. */
class PriorityScreen(private val lineId: Int, private val priority: Priority) : Screen(text("title")) {
    private var yieldsTo = priority.yieldsTo
    private val number = EditBox(Minecraft.getInstance().font, WIDTH, Button.DEFAULT_HEIGHT, text("number"))
    private val done = Button.builder(text("done")) { set() }.width(WIDTH).build()

    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        val category = CycleButton.builder(PriorityNames::of, yieldsTo)
            .withValues(YieldsTo.entries)
            .create(0, 0, WIDTH, Button.DEFAULT_HEIGHT, text("yields_to")) { _, chosen -> yieldsTo = chosen }
        layout.addChild(category)
        layout.addChild(StringWidget(text("number_label", Priority.LOWEST, Priority.HIGHEST), font))
        number.setMaxLength(Priority.HIGHEST.toString().length)
        number.value = priority.number.toString()
        number.setResponder { done.active = typedNumber() != null }
        layout.addChild(number)
        layout.addChild(done)
        layout.addChild(Button.builder(text("cancel")) { onClose() }.width(WIDTH).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
        setInitialFocus(number)
    }

    /** The number typed, where it is one a priority may have. */
    private fun typedNumber(): Int? = number.value.toIntOrNull()?.takeIf { it in Priority.LOWEST..Priority.HIGHEST }

    private fun set() {
        val typed = typedNumber() ?: return
        sendToServer(SetPriorityPayload(lineId, Priority(yieldsTo, typed)))
        onClose()
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val SPACING = 4
        private const val WIDTH = 200

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("priority_screen.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: ChoosePriorityPayload) {
            Minecraft.getInstance().setScreenAndShow(PriorityScreen(payload.lineId, payload.priority))
        }
    }
}
