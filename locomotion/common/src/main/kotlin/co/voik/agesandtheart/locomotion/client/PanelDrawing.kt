package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.panel.ControlText
import co.voik.agesandtheart.locomotion.panel.PanelFace
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PanelReadings
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.resources.Identifier
import net.minecraft.network.chat.Component
import net.minecraft.util.LightCoordsUtil
import org.joml.Quaternionf
import kotlin.math.sqrt

/** A panel's face and the controls on it, drawn into a panel's block as its model has it facing north, at [poseStack]'s corner. */
object PanelDrawing {
    private val PART_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/white_concrete.png")
    private val PLATE_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/polished_blackstone.png")

    /** How far toward white the control a rider points at is drawn. */
    private const val POINTED_AT_LIGHTENED_BY = 0.4

    /**
     * The controls on [layout], showing [readings] of the car they work where there is one, [pointedAt] drawn lighter, and
     * the plate under them where the block's model does not draw it.
     */
    fun submit(
        layout: PanelLayout,
        light: Int,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        drawsThePlate: Boolean,
        pointedAt: PlacedControl? = null,
        readings: PanelReadings? = null,
    ) {
        poseStack.pushPose()
        poseStack.translate(0.0, PanelFace.PIVOT_Y, PanelFace.PIVOT_Z)
        poseStack.rotateDegrees(Axis.XP, PanelFace.TILT_DEGREES)
        poseStack.translate(0.0, -PanelFace.PIVOT_Y, -PanelFace.PIVOT_Z)
        if (drawsThePlate) {
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(PLATE_TEXTURE)) { pose, buffer ->
                Boxes.box(pose, buffer, light, PanelFace.PLATE)
            }
        }
        if (!layout.isBlank) {
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(PART_TEXTURE)) { pose, buffer ->
                for (placed in layout.placed) {
                    for (part in placed.partsShowing(readings)) {
                        val partLight = if (part.glows) LightCoordsUtil.FULL_BRIGHT else light
                        val colour = if (placed == pointedAt) lightened(part.colour) else part.colour
                        Boxes.solid(pose, buffer, partLight, partLight, PanelFace.cornersOf(placed, part), colour)
                    }
                }
            }
            for (placed in layout.placed) {
                for (text in placed.control.textsShowing(readings)) submitText(placed, text, poseStack, collector)
            }
        }
        poseStack.popPose()
    }

    /** How much of a screen's depth its writing stands, and the font's line height in its own pixels. */
    private const val TEXT_SHARE_OF_SCREEN = 0.55
    private const val FONT_LINE = 9f
    private const val NO_BACKGROUND = 0
    private const val NO_OUTLINE = 0

    /** Lying flat on the face, reading from the user's left toward their right, its lines running toward them. */
    private val LYING_ON_THE_FACE = Quaternionf(0f, sqrt(0.5f), sqrt(0.5f), 0f)

    /** [text] written on its screen of the control placed at [placed], centred and cut to fit. */
    private fun submitText(placed: PlacedControl, text: ControlText, poseStack: PoseStack, collector: SubmitNodeCollector) {
        if (text.text.isEmpty()) return
        val font = Minecraft.getInstance().font
        val scale = (PanelFace.depthOf(text.bottom - text.top) * TEXT_SHARE_OF_SCREEN / FONT_LINE).toFloat()
        val roomInPixels = (PanelFace.widthOf(text.right - text.left) / scale).toInt()
        val fitted = font.plainSubstrByWidth(text.text, roomInPixels)
        val start = PanelFace.pointOf(placed, text.left, (text.top + text.bottom) / 2, text.high)
        poseStack.pushPose()
        poseStack.translate(start.x, start.y, start.z)
        poseStack.rotate(LYING_ON_THE_FACE)
        poseStack.scale(scale, -scale, scale)
        val x = (roomInPixels - font.width(fitted)) / 2f
        val y = -FONT_LINE / 2 + 1
        val sequence = Component.literal(fitted).visualOrderText
        collector.submitText(poseStack, x, y, sequence, false, Font.DisplayMode.POLYGON_OFFSET, LightCoordsUtil.FULL_BRIGHT, text.colour, NO_BACKGROUND, NO_OUTLINE)
        poseStack.popPose()
    }

    private fun lightened(colour: Int): Int {
        fun channel(shift: Int): Int {
            val value = (colour shr shift) and 0xFF
            return (value + ((0xFF - value) * POINTED_AT_LIGHTENED_BY).toInt()) shl shift
        }
        return (colour and 0xFF000000.toInt()) or channel(16) or channel(8) or channel(0)
    }
}
