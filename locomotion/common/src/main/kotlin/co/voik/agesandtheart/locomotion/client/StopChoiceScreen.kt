package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.CallButtonBlock
import co.voik.agesandtheart.locomotion.ChooseStopPayload
import co.voik.agesandtheart.locomotion.GoToStopPayload
import co.voik.agesandtheart.locomotion.Locomotion
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/**
 * The station selector's screen: the stops on the car's track, narrowed by what is typed into its search, each a button
 * sending the car there, greyed out where it has no bogeys to reach it. Only as many as fit are shown; typing narrows the
 * rest into view.
 */
class StopChoiceScreen(private val lineId: Int, stopNames: List<String>, reachable: List<Boolean>) : Screen(text("title")) {
    private data class Choice(val number: Int, val shown: Component, val isReachable: Boolean)

    private val choices = stopNames.mapIndexed { index, name ->
        val shown = if (name.isEmpty()) CallButtonBlock.message("stop_number", index + 1) else Component.literal(name)
        Choice(index + 1, shown, reachable.getOrElse(index) { true })
    }
    private val search = EditBox(Minecraft.getInstance().font, CHOICE_WIDTH, Button.DEFAULT_HEIGHT, text("search"))
    private val buttons = mutableListOf<Button>()
    private var matching: List<Choice> = choices

    override fun init() {
        val layout = LinearLayout.vertical().spacing(SPACING)
        layout.addChild(StringWidget(title, font))
        search.setHint(text("search"))
        search.setResponder { showMatching() }
        layout.addChild(search)
        val shownAtOnce = ((height - FRAME_HEIGHT) / (Button.DEFAULT_HEIGHT + SPACING)).coerceIn(1, MOST_SHOWN)
        buttons.clear()
        repeat(shownAtOnce) { index ->
            val button = Button.builder(Component.empty()) { matching.getOrNull(index)?.let(::choose) }.width(CHOICE_WIDTH).build()
            buttons += button
            layout.addChild(button)
        }
        layout.addChild(Button.builder(text("cancel")) { onClose() }.width(CHOICE_WIDTH).build())
        layout.arrangeElements()
        FrameLayout.centerInRectangle(layout, rectangle)
        layout.visitWidgets(::addRenderableWidget)
        showMatching()
        setInitialFocus(search)
    }

    private fun showMatching() {
        val typed = search.value.trim()
        fun matches(choice: Choice) = choice.shown.string.contains(typed, ignoreCase = true) || "${choice.number}" == typed
        matching = choices.filter(::matches)
        buttons.forEachIndexed { index, button ->
            val choice = matching.getOrNull(index)
            button.visible = choice != null
            button.active = choice?.isReachable == true
            if (choice != null) button.message = text("choice", choice.number, choice.shown)
        }
    }

    private fun choose(choice: Choice) {
        sendToServer(GoToStopPayload(lineId, choice.number))
        onClose()
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val SPACING = 4
        private const val CHOICE_WIDTH = 200
        private const val MOST_SHOWN = 8

        /** The title, the search, the cancel button and the room about them, in pixels. */
        private const val FRAME_HEIGHT = 90

        private fun text(what: String, vararg about: Any): Component =
            Component.translatable("stop_choice.${Locomotion.MOD_ID}.$what", *about)

        fun received(payload: ChooseStopPayload) {
            Minecraft.getInstance().setScreenAndShow(StopChoiceScreen(payload.lineId, payload.stopNames, payload.reachable))
        }
    }
}
