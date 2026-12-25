package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.ui.DecorationWidget
import co.voik.agesandtheart.client.ui.Palette
import co.voik.agesandtheart.client.ui.PanelSurface
import co.voik.agesandtheart.client.ui.RequirementsPanel
import co.voik.agesandtheart.desk.DeskSlots
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.ball.BoosterMenu
import co.voik.agesandtheart.locomotion.track.BoosterStrength
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractSliderButton
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.Tooltip
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.player.Inventory
import kotlin.math.roundToInt

/**
 * A booster's screen: how its power stands, a slider for its strength, locked past what the crystal powering it allows, and a
 * button that sets every connected booster alike.
 */
class BoosterScreen(menu: BoosterMenu, inventory: Inventory, title: Component) :
    AbstractContainerScreen<BoosterMenu>(menu, inventory, title, DeskSlots.PANEL_WIDTH, PANEL_HEIGHT) {

    /** What was last chosen, which goes to the server once it has been still a moment. */
    private var chosen = 0
    private var stillFor = 0
    private var isUnsent = false

    /** What the server last said it was. */
    private var heard: Int? = null

    private lateinit var slider: StrengthSlider
    private lateinit var applyToAll: Button
    private var explainedAs: Component? = null

    private val isOnTrack: Boolean get() = menu.percent != BoosterMenu.OFF_THE_TRACK
    private val shown: Int get() = chosen.coerceIn(0, menu.strongest)

    override fun init() {
        super.init()
        inventoryLabelY = OFFSCREEN
        addRenderableWidget(
            DecorationWidget(PanelSurface.RAISED).also {
                it.setPosition(leftPos, topPos)
                it.setSize(imageWidth, imageHeight)
            },
        )
        addRenderableWidget(RequirementsPanel(leftPos, topPos, translated("supercharged")) { menu.needs })
        slider = addRenderableWidget(StrengthSlider())
        applyToAll = addRenderableWidget(
            Button.builder(translated("apply_to_all")) { applyToAll() }
                .bounds(leftPos + MARGIN, topPos + APPLY_Y, imageWidth - 2 * MARGIN, CONTROL_HEIGHT)
                .build(),
        )
        explainedAs = null
        hear()
    }

    override fun containerTick() {
        super.containerTick()
        hear()
        if (isUnsent && ++stillFor >= SENT_ONCE_STILL_FOR) send()
    }

    /** Takes up what the server says of it, where that has changed. */
    private fun hear() {
        val told = menu.percent
        if (told != heard) {
            heard = told
            if (!isUnsent) chosen = told
        }
        slider.show()
        applyToAll.active = isOnTrack && menu.connected > 0
    }

    /** Says on the button what it would do now. */
    private fun explainApplyToAll() {
        val explained = translated(if (menu.connected == 1) "apply_to_all_one" else "apply_to_all_explained", menu.connected, shown)
        if (explained == explainedAs) return
        explainedAs = explained
        applyToAll.setTooltip(Tooltip.create(explained))
    }

    private fun choose(percent: Int) {
        chosen = percent
        isUnsent = true
        stillFor = 0
    }

    private fun send() {
        if (isUnsent) press(shown)
        isUnsent = false
    }

    private fun applyToAll() {
        send()
        press(BoosterMenu.APPLY_TO_ALL)
    }

    private fun press(button: Int) {
        Minecraft.getInstance().gameMode?.handleInventoryButtonClick(menu.containerId, button)
    }

    override fun onClose() {
        send()
        super.onClose()
    }

    override fun extractLabels(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        super.extractLabels(graphics, mouseX, mouseY)
        explainApplyToAll()
        graphics.text(font, translated("strength"), MARGIN, STRENGTH_LABEL_Y, Palette.TEXT, false)
    }

    private fun translated(what: String, vararg about: Any): Component =
        Component.translatable("container.${Locomotion.MOD_ID}.booster.$what", *about)

    /** The strength from none to the strongest there is, a hundredth at a time, by the arrow keys too. */
    private inner class StrengthSlider : AbstractSliderButton(
        leftPos + MARGIN, topPos + SLIDER_Y, imageWidth - 2 * MARGIN, CONTROL_HEIGHT, Component.empty(), 0.0,
    ) {
        fun show() {
            value = shareOf(shown)
            active = isOnTrack
            message = if (shown == 0) translated("brake") else translated("percent", shown)
        }

        private fun shareOf(percent: Int): Double = percent.toDouble() / BoosterStrength.WITH_SUPERCHARGED_CRYSTAL

        /** Where the handle's left edge is when it stands at [percent]. */
        private fun handleAt(percent: Int): Int = x + (shareOf(percent) * (width - HANDLE_WIDTH)).toInt()

        override fun setValue(newValue: Double) = super.setValue(newValue.coerceAtMost(shareOf(menu.strongest)))

        override fun applyValue() {
            val percent = (value * BoosterStrength.WITH_SUPERCHARGED_CRYSTAL).roundToInt()
            if (percent != shown) choose(percent)
        }

        override fun updateMessage() = show()

        override fun keyPressed(event: KeyEvent): Boolean {
            val steps = if (event.isLeft) -1 else if (event.isRight) 1 else 0
            if (steps == 0 || !canChangeValue) return super.keyPressed(event)
            setValue(shareOf(shown + steps))
            return true
        }

        override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, GROOVE, x, y, width, height)
            LIMITS.filter { it < menu.strongest }.forEach { limit ->
                val mark = handleAt(limit) + HANDLE_WIDTH / 2
                graphics.fill(mark, y + 1, mark + 1, bottom - 1, LIMIT_MARK)
            }
            val isLocked = menu.strongest < BoosterStrength.WITH_SUPERCHARGED_CRYSTAL
            if (isLocked) drawLocked(graphics, handleAt(menu.strongest) + HANDLE_WIDTH)
            val handle = if (active && (isHovered || canChangeValue)) HANDLE_HIGHLIGHTED else HANDLE
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, handle, handleAt(shown), y, HANDLE_WIDTH, height)
            extractScrollingStringOverContents(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE), message, TEXT_MARGIN)
            handleCursor(graphics)
        }

        /** Slanted stripes over the slider from [from] on. */
        private fun drawLocked(graphics: GuiGraphicsExtractor, from: Int) {
            val to = right - 1
            graphics.fill(from, y + 1, to, bottom - 1, LOCKED_DARK)
            for (row in y + 1..<bottom - 1) {
                val slant = (bottom - row) % STRIPES_EVERY
                for (stripe in from + slant - STRIPES_EVERY..<to step STRIPES_EVERY) {
                    val begins = stripe.coerceAtLeast(from)
                    val ends = (stripe + STRIPE_WIDTH).coerceAtMost(to)
                    if (begins < ends) graphics.fill(begins, row, ends, row + 1, LOCKED_LIGHT)
                }
            }
        }
    }

    private companion object {
        const val MARGIN = DeskSlots.INVENTORY_X
        const val STRENGTH_LABEL_Y = 22
        const val SLIDER_Y = 33
        const val APPLY_Y = 55
        const val CONTROL_HEIGHT = 16
        const val PANEL_HEIGHT = APPLY_Y + CONTROL_HEIGHT + MARGIN
        const val OFFSCREEN = 10_000

        /** How long the slider rests before what it shows is sent, in ticks, so that a drag changes the track once. */
        const val SENT_ONCE_STILL_FOR = 4

        /** Where the slider stops with less than the best crystal, marked once it may go past. */
        val LIMITS = listOf(BoosterStrength.FULL, BoosterStrength.WITH_CRYSTAL)

        const val TEXT_MARGIN = 2
        const val STRIPES_EVERY = 8
        const val STRIPE_WIDTH = 4
        const val LOCKED_DARK = 0xFF2E2E2E.toInt()
        const val LOCKED_LIGHT = 0xFF565656.toInt()
        const val LIMIT_MARK = 0xFF8B8B8B.toInt()

        val GROOVE: Identifier = Identifier.withDefaultNamespace("widget/slider")
        val HANDLE: Identifier = Identifier.withDefaultNamespace("widget/slider_handle")
        val HANDLE_HIGHLIGHTED: Identifier = Identifier.withDefaultNamespace("widget/slider_handle_highlighted")
    }
}
