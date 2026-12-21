package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.ShowCarPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component

/** An anchor's own screen: which car on a line through it is shown standing there, and how far toward the next anchor. */
class AnchorScreen(private val anchor: BlockPos, private val controls: CarHintControls) : Screen(Component.translatable("hint.${Locomotion.MOD_ID}.anchor_title")) {
    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        Minecraft.getInstance().level?.let { layout.addChild(OrientationBoundaryButton.of(it, anchor, DONE_WIDTH)) }
        layout.addChild(controls.layout(font))
        layout.addChild(Button.builder(Component.translatable("dock.${Locomotion.MOD_ID}.done")) { onClose() }.width(DONE_WIDTH).build())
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
            Minecraft.getInstance().setScreenAndShow(AnchorScreen(payload.anchor, CarHintControls(level, payload.anchor, isADock = false)))
        }
    }
}
