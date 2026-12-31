package co.voik.agesandtheart.locomotion.client

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The turning compass over the crosshair, at a size that can be read, with an arrow to the anchor it is of: for one whose
 * compass drawn about it would run off the screen or be too small to read. It is drawn with what goes over the level, as the
 * hand is, so that nothing in the world covers it and it does not bob.
 */
object CompassOverCrosshair {
    private var isShown = false

    /** Whether [marker]'s compass is drawn over the crosshair, as the camera is now, rather than about the anchor. */
    fun isNeededFor(marker: TurningMarker): Boolean {
        isShown = !canBeReadInPlace(marker)
        return isShown
    }

    /** Once over the crosshair, it has to fit with a little to spare to go back, so that it does not flicker between the two. */
    private fun canBeReadInPlace(marker: TurningMarker): Boolean {
        val spare = if (isShown) SPARE_TO_GO_BACK else 1.0
        val at = seenFromTheCamera(marker.at)
        val isAroundOrBehindTheCamera = at.z <= TurningCompass.SPHERE_RADIUS * spare
        if (isAroundOrBehindTheCamera) return false
        val window = Minecraft.getInstance().window
        val pixelsABlock = window.guiScaledHeight / (2 * at.z * halfHeightABlockOff(worldFov()))
        val isTooSmall = pixelsABlock < SMALLEST_READ * spare
        val seenRadius = TurningCompass.seenRadiusFrom(at.length())
        val right = (at.x + TurningCompass.reachRight(marker.lines, seenRadius) * spare) * pixelsABlock
        val left = (at.x - seenRadius * spare) * pixelsABlock
        val top = (at.y + seenRadius * spare) * pixelsABlock
        val bottom = (at.y - seenRadius * spare) * pixelsABlock
        val isWithinTheSides = left >= -window.guiScaledWidth / 2.0 && right <= window.guiScaledWidth / 2.0
        val isWithinTopAndBottom = bottom >= -window.guiScaledHeight / 2.0 && top <= window.guiScaledHeight / 2.0
        return !isTooSmall && isWithinTheSides && isWithinTopAndBottom
    }

    /** Draws it, in the space of the camera, where it is needed. */
    @JvmStatic
    fun submit(collector: SubmitNodeCollector, view: CameraRenderState, isHudHidden: Boolean) {
        val marker = TrackLayingView.marker ?: return
        if (isHudHidden || !isNeededFor(marker)) return
        val pixelsABlock = pixelsABlockFor(marker)
        val pixelsAwayAtOneBlock = Minecraft.getInstance().window.guiScaledHeight / (2 * halfHeightABlockOff(view.hudFov))
        val scale = (pixelsABlock * AWAY / pixelsAwayAtOneBlock).toFloat()
        val poseStack = PoseStack()
        poseStack.translate(0.0, 0.0, -AWAY)
        poseStack.scale(scale, scale, scale)
        poseStack.pushPose()
        poseStack.rotate(cameraRotation().conjugate(Quaternionf()))
        TurningCompass.submitDial(marker, Vec3.ZERO, poseStack, collector)
        poseStack.popPose()
        TurningCompass.submitText(marker.lines, TurningCompass.CLEAR_OF_THE_DIAL, poseStack, collector)
        submitArrow(marker, pixelsABlock, poseStack, collector)
    }

    /** How large a block of the compass is drawn, in the interface's pixels: smaller where the window has no room for it. */
    private fun pixelsABlockFor(marker: TurningMarker): Double {
        val window = Minecraft.getInstance().window
        val reach = TurningCompass.CLEAR_OF_THE_DIAL
        val roomAcross = window.guiScaledWidth / 2.0 / max(TurningCompass.reachRight(marker.lines, reach), reach)
        val roomUp = window.guiScaledHeight / 2.0 / reach
        return min(PIXELS_A_BLOCK, min(roomAcross, roomUp) * ROOM_USED)
    }

    /** An arrow from the crosshair to where the anchor is seen, or as far toward it as the compass reaches. */
    private fun submitArrow(marker: TurningMarker, pixelsABlock: Double, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val at = seenFromTheCamera(marker.at)
        val sideways = sqrt(at.x * at.x + at.y * at.y)
        val toward = if (sideways > NONE) Vec3(at.x / sideways, at.y / sideways, 0.0) else DOWN
        val pixelsOff = Minecraft.getInstance().window.guiScaledHeight * sideways / (2 * at.z * halfHeightABlockOff(worldFov()))
        val isAhead = at.z > NONE
        val length = if (isAhead) min(pixelsOff / pixelsABlock, TurningCompass.SPHERE_RADIUS) else TurningCompass.SPHERE_RADIUS
        if (length < SHORTEST_ARROW) return
        val tip = toward.scale(length)
        val across = Vec3(-toward.y, toward.x, 0.0)
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(TrackLook.LAID)) { pose, buffer ->
            fun stroke(from: Vec3) = Boxes.beam(pose, buffer, from, tip, TOWARD_THE_EYE, ARROW_THICKNESS, TurningCompass.LIGHT, TurningCompass.LIGHT)
            stroke(Vec3.ZERO)
            val barbs = tip.subtract(toward.scale(ARROW_HEAD))
            stroke(barbs.add(across.scale(ARROW_HEAD / 2)))
            stroke(barbs.subtract(across.scale(ARROW_HEAD / 2)))
        }
    }

    /** [point] from the camera: how far right, how far up and how far ahead. */
    private fun seenFromTheCamera(point: Vec3): Vec3 {
        val away = point.subtract(Minecraft.getInstance().gameRenderer.mainCamera().position())
        val seen = Vector3f(away.x.toFloat(), away.y.toFloat(), away.z.toFloat()).rotate(cameraRotation().conjugate(Quaternionf()))
        return Vec3(seen.x.toDouble(), seen.y.toDouble(), -seen.z.toDouble())
    }

    private fun cameraRotation(): Quaternionf = Minecraft.getInstance().gameRenderer.mainCamera().rotation()

    private fun worldFov(): Float = Minecraft.getInstance().gameRenderer.mainCamera().fov

    /** Half the height seen a block ahead, in blocks, by a camera seeing [fov] degrees up and down. */
    private fun halfHeightABlockOff(fov: Float): Double = tan(Math.toRadians(fov / 2.0))

    /** A block of the compass over the crosshair, in the interface's pixels, which makes its text as large as the interface's own. */
    private const val PIXELS_A_BLOCK = 40.0

    /** The smallest a block of a compass in the world may be seen, in the interface's pixels: its text at half the interface's. */
    private const val SMALLEST_READ = 20.0

    private const val SPARE_TO_GO_BACK = 1.1

    /** How much of the room from the crosshair to the edge of the window it may take up. */
    private const val ROOM_USED = 0.95

    /** How far before the camera it is drawn, in blocks: nearer than the hand. */
    private const val AWAY = 0.3

    private const val ARROW_THICKNESS = 0.04
    private const val ARROW_HEAD = 0.2
    private const val SHORTEST_ARROW = 0.3
    private const val NONE = 1.0e-6
    private val DOWN = Vec3(0.0, -1.0, 0.0)
    private val TOWARD_THE_EYE = Vec3(0.0, 0.0, 1.0)
}
