package co.voik.agesandtheart.create

import co.voik.agesandtheart.client.ui.Palette
import com.zurrtum.create.client.catnip.gui.ScreenOpener
import com.zurrtum.create.client.ponder.foundation.ui.PonderIndexScreen
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractButton
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.screens.PauseScreen
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.InputWithModifiers
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.Items

/**
 * Ways into Create's Ponder Index, which Create Fly can open only by `/ponder index`: NeoForge's Create reaches it from
 * a menu button on the title screen and from its entry in the Mods list, and Create Fly ported neither.
 *
 * A button left of the pause screen's Back to Game, and the one on Create's entry in Mod Menu ([CreateInModMenu]). The
 * index's back arrow returns to the screen it was opened from.
 *
 * Loaded only with Create Fly installed.
 */
object PonderIndexButtons {
    private const val SIZE = 20
    private const val GAP = 4
    private val TITLE = Component.translatable("ponder.ui.index_title")
    private val GOGGLES = Identifier.fromNamespaceAndPath("create", "textures/item/goggles.png")

    /**
     * Whether items have their components, which they get on joining the first world after launch. The index is a page
     * of items and crashes without them, and Mod Menu can ask for it from the title screen.
     */
    private fun canShowItems() = Items.STONE.builtInRegistryHolder().areComponentsBound()

    fun open() {
        if (canShowItems()) ScreenOpener.transitionTo(PonderIndexScreen())
    }

    fun screenInitialised(screen: Screen) {
        if (screen !is PauseScreen) return
        val widgets = Screens.getWidgets(screen)
        // Missing from a pause screen opened without its menu, which gets no button.
        val beside = widgets.firstOrNull { it.message == Component.translatable("menu.returnToGame") } ?: return
        val button = GogglesButton()
        button.setPosition(beside.x - GAP - SIZE, beside.y)
        button.setTooltip(Tooltip.create(TITLE))
        widgets.add(button)
    }

    private class GogglesButton : AbstractButton(0, 0, SIZE, SIZE, TITLE) {
        override fun onPress(input: InputWithModifiers) = open()

        override fun extractContents(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
            extractDefaultSprite(graphics)
            val icon = Palette.ITEM
            val inset = (SIZE - icon) / 2
            graphics.blit(RenderPipelines.GUI_TEXTURED, GOGGLES, x + inset, y + inset, 0f, 0f, icon, icon, icon, icon)
        }

        override fun updateWidgetNarration(output: NarrationElementOutput) = defaultButtonNarrationText(output)
    }
}
