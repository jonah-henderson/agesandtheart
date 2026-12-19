package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.panel.PanelFace
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil

/** A panel's face and the controls on it, drawn into a panel's block as its model has it facing north, at [poseStack]'s corner. */
object PanelDrawing {
    private val PART_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/white_concrete.png")
    private val PLATE_TEXTURE: Identifier = Identifier.withDefaultNamespace("textures/block/polished_blackstone.png")

    /** How far toward white the control a rider points at is drawn. */
    private const val POINTED_AT_LIGHTENED_BY = 0.4

    /** The controls on [layout], [pointedAt] drawn lighter, and the plate under them where the block's model does not draw it. */
    fun submit(
        layout: PanelLayout,
        light: Int,
        poseStack: PoseStack,
        collector: SubmitNodeCollector,
        drawsThePlate: Boolean,
        pointedAt: PlacedControl? = null,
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
                    for (part in placed.control.parts) {
                        val partLight = if (part.glows) LightCoordsUtil.FULL_BRIGHT else light
                        val colour = if (placed == pointedAt) lightened(part.colour) else part.colour
                        Boxes.box(pose, buffer, partLight, PanelFace.boxOf(placed, part), colour)
                    }
                }
            }
        }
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
