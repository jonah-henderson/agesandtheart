package co.voik.agesandtheart.create

import co.voik.agesandtheart.client.ui.ItemIconButton
import com.zurrtum.create.client.catnip.gui.ScreenOpener
import com.zurrtum.create.client.ponder.foundation.ui.PonderIndexScreen
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.TitleScreen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

/**
 * Ways into Create's Ponder Index, which Create Fly can open only by `/ponder index`: NeoForge's Create reaches it from
 * a menu button on the title screen and from its entry in the Mods list, and Create Fly ported neither.
 *
 * A cogwheel button left of the title screen's Multiplayer button, where Create's own menu button stands by default,
 * and the button on Create's entry in Mod Menu ([CreateInModMenu]). The index's back arrow returns to the screen it
 * was opened from.
 *
 * Loaded only with Create Fly installed.
 */
object PonderIndexButtons {
    private const val SIZE = 20
    private const val GAP = 4
    private val TITLE = Component.translatable("ponder.ui.index_title")
    private val ICON = Identifier.fromNamespaceAndPath("create", "cogwheel")

    fun open() = ScreenOpener.transitionTo(PonderIndexScreen())

    fun screenInitialised(screen: Screen) {
        if (screen !is TitleScreen) return
        val widgets = Screens.getWidgets(screen)
        // Missing from the demo's title screen, which has no Multiplayer button and gets no index.
        val multiplayer = widgets.firstOrNull { it.message == Component.translatable("menu.multiplayer") } ?: return
        val icon = ItemStack(BuiltInRegistries.ITEM.getValue(ICON))
        val button = ItemIconButton(SIZE, TITLE, { icon }, ::open)
        button.setPosition(multiplayer.x - GAP - SIZE, multiplayer.y)
        button.setTooltip(Tooltip.create(TITLE))
        widgets.add(button)
    }
}
