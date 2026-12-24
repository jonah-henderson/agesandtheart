package co.voik.agesandtheart.locomotion.client

import net.minecraft.client.renderer.state.level.CameraRenderState
import com.mojang.blaze3d.platform.Lighting
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState
import net.minecraft.network.chat.Component
import net.minecraft.core.Direction
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** A car to be drawn in a [CarPreview]: its [blocks], and its [fittings] placed as they are. */
class PreviewedCar(val blocks: List<GhostBlock>, val fittings: CarFittings)

/**
 * A car drawn small and solid in a screen, turning slowly, as big as the frame holds at any angle: [car] says what is drawn,
 * [arrow] the boxes of an arrow drawn with it, placed as its blocks are, and [whenEmpty] what is said where there is nothing
 * to draw.
 */
class CarPreview(
    width: Int,
    height: Int,
    private val car: () -> PreviewedCar?,
    private val arrow: () -> List<AABB> = { emptyList() },
    private val whenEmpty: () -> Component,
) : AbstractWidget(0, 0, width, height, Component.empty()) {

    public override fun extractWidgetRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTick: Float) {
        graphics.fill(x, y, right, bottom, BACKGROUND)
        graphics.outline(x, y, width, height, EDGE)
        val shown = car()
        val drawn = shown?.blocks.orEmpty()
        if (shown == null || drawn.isEmpty()) {
            val font = Minecraft.getInstance().font
            val lines = font.split(whenEmpty(), width - TEXT_INSET * 2)
            val top = y + (height - lines.size * font.lineHeight) / 2
            lines.forEachIndexed { index, line ->
                graphics.centeredText(font, line, x + width / 2, top + index * font.lineHeight, QUIET_TEXT)
            }
            return
        }
        val arrowBoxes = arrow()
        val lowest = Vec3(drawn.minOf { it.corner.x }, drawn.minOf { it.corner.y }, drawn.minOf { it.corner.z })
        val highestBlock = Vec3(drawn.maxOf { it.corner.x } + 1, drawn.maxOf { it.corner.y } + 1, drawn.maxOf { it.corner.z } + 1)
        val highest = highestBlock.with(Direction.Axis.Y, maxOf(highestBlock.y, arrowBoxes.maxOfOrNull { it.maxY } ?: highestBlock.y))
        val middle = lowest.add(highest).scale(HALF)
        val across = highest.subtract(lowest).length()
        val blockSize = (minOf(width, height) - INSET * 2) / across.toFloat()
        val centred = drawn.map { GhostBlock(it.corner.subtract(middle), it.state, it.isWrong) }
        val centredArrow = arrowBoxes.map { it.move(middle.reverse()) }
        val turned = (System.currentTimeMillis() % TURNS_IN_MILLIS) * FULL_TURN / TURNS_IN_MILLIS
        val clip = graphics.scissorStack.peek()
        graphics.guiRenderState.addPicturesInPictureState(
            CarPreviewState(centred, shown.fittings, middle.reverse(), centredArrow, turned.toFloat(), x + 1, y + 1, right - 1, bottom - 1, blockSize, clip),
        )
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) = Unit

    override fun isMouseOver(mouseX: Double, mouseY: Double): Boolean = false

    private companion object {
        const val BACKGROUND = 0xA0000000.toInt()
        const val EDGE = 0xFF5A6E78.toInt()
        const val QUIET_TEXT = 0xFFA0A0A0.toInt()
        const val TEXT_INSET = 6
        const val INSET = 4
        const val HALF = 0.5
        const val TURNS_IN_MILLIS = 16_000L
        const val FULL_TURN = 360.0
    }
}

/** What a [CarPreview] draws this frame: its blocks about their middle, its fittings and how far they move to be about it too, how far turned, where in the screen, and how big a block is there. */
class CarPreviewState(
    val ghosts: List<GhostBlock>,
    val fittings: CarFittings,
    val fittingsMovedBy: Vec3,
    val arrow: List<AABB>,
    val turnedDegrees: Float,
    private val left: Int,
    private val top: Int,
    private val rightEdge: Int,
    private val bottomEdge: Int,
    private val blockSize: Float,
    private val scissor: ScreenRectangle?,
) : PictureInPictureRenderState {
    private val area: ScreenRectangle? = PictureInPictureRenderState.getBounds(left, top, rightEdge, bottomEdge, scissor)

    override fun x0(): Int = left
    override fun y0(): Int = top
    override fun x1(): Int = rightEdge
    override fun y1(): Int = bottomEdge
    override fun scale(): Float = blockSize
    override fun scissorArea(): ScreenRectangle? = scissor
    override fun bounds(): ScreenRectangle? = area
}

/** Draws a [CarPreviewState] into its own texture, looked at from a little above and turning about its middle. */
class CarPreviewRenderer : PictureInPictureRenderer<CarPreviewState>() {
    override fun getRenderStateClass(): Class<CarPreviewState> = CarPreviewState::class.java

    override fun renderToTexture(state: CarPreviewState, poseStack: PoseStack, collector: SubmitNodeCollector) {
        Minecraft.getInstance().gameRenderer.lighting().setupFor(Lighting.Entry.ITEMS_3D)
        poseStack.rotateDegrees(Axis.ZP, UPRIGHT)
        poseStack.rotateDegrees(Axis.XP, LOOKED_DOWN_AT)
        poseStack.rotateDegrees(Axis.YP, state.turnedDegrees)
        GhostBlocks.submit(state.ghosts, poseStack, collector, isSeenThrough = false)
        state.fittings.submit(poseStack, collector, CameraRenderState(), state.fittingsMovedBy)
        if (state.arrow.isNotEmpty()) {
            collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(TrackLook.GHOST)) { pose, buffer ->
                for (box in state.arrow) Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, box, ForwardArrow.COLOUR)
            }
        }
    }

    /** Its middle in the middle of the texture, where vanilla's are stood on the bottom edge. */
    override fun getTranslateY(height: Int, guiScale: Int): Float = height / 2f

    override fun getTextureLabel(): String = "agesandtheart_locomotion car preview"

    private companion object {
        const val UPRIGHT = 180f
        const val LOOKED_DOWN_AT = -25f
    }
}
