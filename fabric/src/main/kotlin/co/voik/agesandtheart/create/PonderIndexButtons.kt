package co.voik.agesandtheart.create

import co.voik.agesandtheart.client.ui.ItemIconButton
import com.zurrtum.create.client.catnip.gui.ScreenOpener
import com.zurrtum.create.client.ponder.foundation.ui.PonderIndexScreen
import net.fabricmc.fabric.api.client.screen.v1.Screens
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.PauseScreen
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
 * and left of the pause screen's Back to Game; and the button on Create's entry in Mod Menu ([CreateInModMenu]). The index's back arrow returns to the screen it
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
        val besideKey = when (screen) {
            is TitleScreen -> "menu.multiplayer"
            is PauseScreen -> "menu.returnToGame"
            else -> return
        }
        val widgets = Screens.getWidgets(screen)
        // Missing from the demo's title screen and a pause screen opened without its menu, which get no button.
        val beside = widgets.firstOrNull { it.message == Component.translatable(besideKey) } ?: return
        val icon = ItemStack(BuiltInRegistries.ITEM.getValue(ICON))
        val button = ItemIconButton(SIZE, TITLE, { icon }, ::open)
        button.setPosition(beside.x - GAP - SIZE, beside.y)
        button.setTooltip(Tooltip.create(TITLE))
        widgets.add(button)
    }
}
