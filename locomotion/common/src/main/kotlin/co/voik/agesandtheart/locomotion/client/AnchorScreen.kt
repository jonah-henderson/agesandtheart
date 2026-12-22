package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.ShowCarPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** An anchor's own screen: what every anchor's screen holds, the dock's Anchor tab the same. */
class AnchorScreen(private val controls: CarHintControls) : Screen(Component.translatable("hint.${Locomotion.MOD_ID}.anchor_title")) {
    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(controls.layout(font))
        layout.addChild(
            Button.builder(Component.translatable("dock.${Locomotion.MOD_ID}.done")) { onClose() }.width(DONE_WIDTH).build(),
        ) { it.alignHorizontallyCenter() }
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val SPACING = 6
        private const val DONE_WIDTH = 150

        fun received(payload: ShowCarPayload) {
            val level = Minecraft.getInstance().level ?: return
            Minecraft.getInstance().setScreenAndShow(AnchorScreen(CarHintControls(level, payload.anchor, isADock = false)))
        }
    }
}
