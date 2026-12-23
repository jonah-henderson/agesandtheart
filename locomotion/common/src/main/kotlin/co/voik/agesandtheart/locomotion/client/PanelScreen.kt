package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.client.ui.DecoratedBox
import co.voik.agesandtheart.client.ui.Insets
import co.voik.agesandtheart.client.ui.PanelSurface
import co.voik.agesandtheart.locomotion.EditCarPanelPayload
import co.voik.agesandtheart.locomotion.EditPanelPayload
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.SetCarPanelPayload
import co.voik.agesandtheart.locomotion.SetPanelPayload
import co.voik.agesandtheart.locomotion.panel.PanelAbilities
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.StringWidget
import net.minecraft.client.gui.layouts.FrameLayout
import net.minecraft.client.gui.layouts.LinearLayout
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.roundToInt

/**
 * A panel's editor: the catalogue of controls on the left, dragged onto the panel's face on the right. A control is moved by
 * dragging it, taken off by dragging it away or right-clicking it, and clicked to change its mode where it has modes, as a
 * lamp's setting. What the face shows is [saved] as the screen is
 * closed: to a panel's block, or to the debug car's panel. Controls that do not apply to what the panel controls are shown
 * but cannot be placed.
 */
class PanelScreen(layout: PanelLayout, abilities: PanelAbilities, private val saved: (PanelLayout) -> Unit) : Screen(text("title")) {
    private val editing = PanelEditing(layout, abilities)
    private val face = PanelFaceWidget(editing)

    override fun init() {
        val columns = LinearLayout.horizontal().spacing(SPACING)
        val catalogueHeight = face.height + Button.DEFAULT_HEIGHT + font.lineHeight + 2 * SPACING
        val catalogue = DecoratedBox(PanelSurface.RAISED, CATALOGUE_PADDING)
        catalogue.holding(ControlCatalogue(editing, CATALOGUE_WIDTH, catalogueHeight))
        columns.addChild(catalogue)
        val right = LinearLayout.vertical().spacing(SPACING)
        right.addChild(StringWidget(title, font))
        right.addChild(face)
        val buttons = LinearLayout.horizontal().spacing(SPACING)
        val buttonWidth = (face.width - SPACING) / 2
        buttons.addChild(Button.builder(text("clear")) { editing.layout = PanelLayout.BLANK }.width(buttonWidth).build())
        buttons.addChild(Button.builder(text("done")) { onClose() }.width(buttonWidth).build())
        right.addChild(buttons)
        columns.addChild(right)
        columns.arrangeElements()
        FrameLayout.centerInRectangle(columns, rectangle)
        columns.visitWidgets(::addRenderableWidget)
    }

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, a: Float) {
        super.extractRenderState(graphics, mouseX, mouseY, a)
        val held = editing.held ?: return
        val left = mouseX - (held.grabAcross * PanelFaceWidget.CELL).roundToInt()
        val top = mouseY - (held.grabDown * PanelFaceWidget.CELL).roundToInt()
        ControlIcons.draw(graphics, held.control, left, top, PanelFaceWidget.CELL, isHeld = true)
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        editing.dragTo(event.x(), event.y())
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (editing.clickPressed()) {
            isDragging = false
            return true
        }
        val held = editing.held ?: return super.mouseReleased(event)
        editing.letGo(face.landingFor(held, event.x(), event.y()))
        isDragging = false
        return true
    }

    override fun onClose() {
        editing.held = null
        editing.pressed = null
        saved(editing.layout)
        super.onClose()
    }

    override fun isPauseScreen(): Boolean = false

    companion object {
        private const val SPACING = 6
        private const val CATALOGUE_WIDTH = 150
        private val CATALOGUE_PADDING = Insets(4, 4, 4, 4)

        private fun text(what: String): Component = Component.translatable("panel.${Locomotion.MOD_ID}.$what")

        fun received(payload: EditPanelPayload) {
            Minecraft.getInstance().setScreenAndShow(PanelScreen(payload.layout, PanelAbilities.ANY_CAR) { sendToServer(SetPanelPayload(payload.panel, it)) })
        }

        fun receivedForACar(payload: EditCarPanelPayload) {
            Minecraft.getInstance().setScreenAndShow(PanelScreen(payload.layout, payload.abilities) { sendToServer(SetCarPanelPayload(payload.lineId, payload.cell, it)) })
        }
    }
}
