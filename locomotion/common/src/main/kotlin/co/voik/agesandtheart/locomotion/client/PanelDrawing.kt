package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.panel.ControlText
import co.voik.agesandtheart.locomotion.panel.PanelFace
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PanelReadings
import co.voik.agesandtheart.locomotion.panel.PanelStance
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.resources.Identifier
import net.minecraft.network.chat.Component
import net.minecraft.util.LightCoordsUtil
import org.joml.Matrix4f
import org.joml.Quaternionf
import kotlin.math.sqrt

/** The controls on a panel's face, drawn into its block, its corner where the pose has it; the panel itself is its block's model. */
object PanelDrawing {
    private val PART_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/white_concrete.png")

    /** How far toward white the control a rider points at is drawn. */
    private const val POINTED_AT_LIGHTENED_BY = 0.4

    /** The controls on [layout], standing as [stance] has them, showing [readings] of the car they work where there is one, [pointedAt] drawn lighter. */
    fun submit(
        layout: PanelLayout,
        stance: PanelStance,
        light: Int,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        pointedAt: PlacedControl? = null,
        readings: PanelReadings? = null,
    ) {
        if (layout.isBlank) return
        poseStack.pushPose()
        poseStack.mulPose(Matrix4f(stance.toTheBlock))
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
        poseStack.popPose()
    }

    /** How far words going by may run past their room, into the screen's own margin, in cells. */
    private const val MARGIN = 0.08

    /** The font's line height in its own pixels. */
    private const val FONT_LINE = 9f

    /** How far past their room words may measure and still be said to fit, in the font's pixels: what the scale's rounding comes to. */
    private const val ROUNDED_BY = 0.01f
    private const val NO_BACKGROUND = 0
    private const val NO_OUTLINE = 0

    /** Lying flat on the face, reading from the user's left toward their right, its lines running toward them. */
    private val LYING_ON_THE_FACE = Quaternionf(0f, sqrt(0.5f), sqrt(0.5f), 0f)

    /** [text] written on its screen of the control placed at [placed]: centred where it fits, and otherwise going by. */
    private fun submitText(placed: PlacedControl, text: ControlText, poseStack: PoseStack, collector: SubmitNodeCollector) {
        if (text.text.isEmpty()) return
        val font = Minecraft.getInstance().font
        val room = PanelFace.widthOf(text.right - text.left)
        val width = font.width(text.text)
        fun scaleOf(line: Double) = PanelFace.depthOf(line) / FONT_LINE
        val scale = (room / width).coerceIn(scaleOf(text.least), scaleOf(text.largest)).toFloat()
        val roomInPixels = (room / scale).toFloat()
        val fits = width <= roomInPixels + ROUNDED_BY
        val seen = if (fits) listOf(WordsGoingBy.Seen(text.text, (roomInPixels - width) / 2))
        else WordsGoingBy.on(text.text, roomInPixels, (PanelFace.widthOf(MARGIN) / scale).toFloat(), font)
        val start = PanelFace.pointOf(placed, text.left, (text.top + text.bottom) / 2, text.high)
        poseStack.pushPose()
        poseStack.translate(start.x, start.y, start.z)
        poseStack.rotate(LYING_ON_THE_FACE)
        poseStack.scale(scale, -scale, scale)
        val y = -FONT_LINE / 2 + 1
        for (words in seen) collector.submitText(poseStack, words.at, y, Component.literal(words.words).visualOrderText, false, Font.DisplayMode.POLYGON_OFFSET, LightCoordsUtil.FULL_BRIGHT, text.colour, NO_BACKGROUND, NO_OUTLINE)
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
