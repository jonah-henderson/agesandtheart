package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.track.Axis
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.network.chat.Component
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The axis an anchor's keys work, drawn about it: a ring marked at every step a press takes, for its yaw (level about it), its
 * pitch (a half ring up and down the way it aims) or its roll (across the way it aims); or a ruler a block either side of
 * the anchor, marked at every step, for where its track is moved to. A pointer shows where it stands, and floating text
 * beside it says the axis, its value and the step.
 */
object TurningCompass {

    /** Draws it about the anchor, its text turned to the camera. */
    fun submit(marker: TurningMarker, origin: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val centre = marker.at.subtract(origin)
        val camera = Minecraft.getInstance().gameRenderer.mainCamera()
        submitDial(marker, centre, poseStack, collector)
        poseStack.pushPose()
        poseStack.translate(centre.x, centre.y, centre.z)
        poseStack.rotate(camera.rotation())
        submitText(marker.lines, seenRadiusFrom(camera.position().distanceTo(marker.at)), poseStack, collector)
        poseStack.popPose()
    }

    /** Its ring or ruler and its pointer, about [centre]. */
    fun submitDial(marker: TurningMarker, centre: Vec3, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val paint = Paint(CompassColours.of(marker.axis))
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(TrackLook.LAID)) { pose, buffer ->
            when (marker.axis) {
                Axis.YAW -> yawRing(marker, centre, paint, pose, buffer)
                Axis.PITCH -> pitchArc(marker, centre, paint, pose, buffer)
                Axis.ROLL -> rollRing(marker, centre, paint, pose, buffer)
                Axis.EAST, Axis.UP, Axis.SOUTH -> ruler(marker, centre, paint, pose, buffer)
            }
        }
    }

    /** The colours a compass for one axis is drawn in: its rim darker, its ticks and pointer bright. */
    private class Paint(colours: CompassColours) {
        val rim = OPAQUE or colours.darker
        val ticks = OPAQUE or colours.bright
        val pointer = OPAQUE or colours.bright
    }

    private fun yawRing(marker: TurningMarker, centre: Vec3, paint: Paint, pose: PoseStack.Pose, buffer: VertexConsumer) {
        ring(centre, SOUTH, EAST, WHOLE_RING, marker, UPRIGHT, paint, pose, buffer)
        val level = Vec3(marker.aim.x, 0.0, marker.aim.z)
        if (level.lengthSqr() > NONE) pointer(centre, level.normalize(), UPRIGHT, paint, pose, buffer)
    }

    private fun pitchArc(marker: TurningMarker, centre: Vec3, paint: Paint, pose: PoseStack.Pose, buffer: VertexConsumer) {
        val level = Vec3(marker.aim.x, 0.0, marker.aim.z).takeIf { it.lengthSqr() > NONE }?.normalize() ?: SOUTH
        val across = level.cross(UPRIGHT)
        ring(centre, level, UPRIGHT, HALF_RING, marker, across, paint, pose, buffer)
        pointer(centre, marker.aim, across, paint, pose, buffer)
    }

    private fun rollRing(marker: TurningMarker, centre: Vec3, paint: Paint, pose: PoseStack.Pose, buffer: VertexConsumer) {
        val aim = marker.aim
        val levelRight = (if (abs(aim.y) > NEARLY_UPRIGHT) NORTH else aim.cross(UPRIGHT)).normalize()
        val levelUp = levelRight.cross(aim)
        ring(centre, levelUp, levelRight, WHOLE_RING, marker, aim, paint, pose, buffer)
        val rolledUp = levelUp.scale(cos(marker.roll)).add(levelRight.scale(sin(marker.roll)))
        pointer(centre, rolledUp, aim, paint, pose, buffer)
    }

    /**
     * A ring about [centre] in the plane of [zero] and [quarter], a tick at [zero] and every step a press takes either way,
     * as far as [reach] radians each way; [facing] is square to its plane.
     */
    private fun ring(centre: Vec3, zero: Vec3, quarter: Vec3, reach: Double, marker: TurningMarker, facing: Vec3, paint: Paint, pose: PoseStack.Pose, buffer: VertexConsumer) {
        fun towards(angle: Double): Vec3 = zero.scale(cos(angle)).add(quarter.scale(sin(angle)))
        val sides = (RING_SIDES * reach / WHOLE_RING).toInt().coerceAtLeast(1)
        val rim = (0..sides).map { side -> centre.add(towards(-reach + 2 * reach * side / sides).scale(RADIUS)) }
        for ((from, to) in rim.zipWithNext()) Boxes.beam(pose, buffer, from, to, facing, RIM_THICKNESS, LIGHT, LIGHT, paint.rim)
        val tickRadians = Math.toRadians(marker.stride * marker.axis.stepDegrees)
        val ticks = floor(reach / tickRadians + NONE).toInt()
        for (tick in -ticks..ticks) {
            val angle = tick * tickRadians
            val isAQuarter = abs(Math.toDegrees(angle) % QUARTER_DEGREES) < NONE
            val outward = towards(angle)
            val length = if (isAQuarter) LONG_TICK else TICK
            Boxes.beam(pose, buffer, centre.add(outward.scale(RADIUS)), centre.add(outward.scale(RADIUS + length)), facing, TICK_THICKNESS, LIGHT, LIGHT, paint.ticks)
        }
    }

    private fun pointer(centre: Vec3, toward: Vec3, facing: Vec3, paint: Paint, pose: PoseStack.Pose, buffer: VertexConsumer) {
        val tip = centre.add(toward.normalize().scale(RADIUS + LONG_TICK))
        Boxes.beam(pose, buffer, centre, tip, facing, POINTER_THICKNESS, LIGHT, LIGHT, paint.pointer)
    }

    /** A rule a block either side of where the anchor holds its track unmoved, along the axis moved, a tick at every step a press takes. */
    private fun ruler(marker: TurningMarker, centre: Vec3, paint: Paint, pose: PoseStack.Pose, buffer: VertexConsumer) {
        val along = when (marker.axis) {
            Axis.EAST -> EAST
            Axis.UP -> UPRIGHT
            else -> SOUTH
        }
        val sideways = if (marker.axis == Axis.UP) EAST else UPRIGHT
        val unmoved = centre.subtract(along.scale(marker.steps / SIXTEENTHS))
        Boxes.beam(pose, buffer, unmoved.subtract(along), unmoved.add(along), sideways, RIM_THICKNESS, LIGHT, LIGHT, paint.rim)
        val ticks = marker.axis.mostSteps / marker.stride
        for (tick in -ticks..ticks) {
            val sixteenths = tick * marker.stride
            val length = when {
                sixteenths % SIXTEENTHS.toInt() == 0 -> LONG_TICK
                sixteenths % QUARTER_BLOCK == 0 -> TICK
                else -> TICK / 2
            }
            val at = unmoved.add(along.scale(sixteenths / SIXTEENTHS))
            Boxes.beam(pose, buffer, at, at.add(sideways.scale(length)), along.cross(sideways), TICK_THICKNESS, LIGHT, LIGHT, paint.ticks)
        }
        Boxes.beam(pose, buffer, centre.subtract(sideways.scale(LONG_TICK)), centre.add(sideways.scale(LONG_TICK)), along.cross(sideways), POINTER_THICKNESS, LIGHT, LIGHT, paint.pointer)
    }

    /**
     * [lines] round the outside of the compass's sphere as the camera sees it, [seenRadius] wide, at a pose that faces the camera:
     * the first a [FIRST_LINE_DEGREES] turn clockwise from straight up the screen and each after it [LINE_STEP_DEGREES] on,
     * running outward from the sphere and seen through what stands before them.
     */
    fun submitText(lines: List<Component>, seenRadius: Double, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val font = Minecraft.getInstance().font
        for ((index, line) in lines.withIndex()) {
            val clockwise = clockwiseOf(index)
            poseStack.pushPose()
            poseStack.translate(seenRadius * sin(clockwise), seenRadius * cos(clockwise), 0.0)
            poseStack.scale(TEXT_SCALE, -TEXT_SCALE, TEXT_SCALE)
            val y = -font.lineHeight / 2f
            val text = line.visualOrderText
            collector.submitText(poseStack, 0f, y, text, false, Font.DisplayMode.SEE_THROUGH, LightCoordsUtil.FULL_BRIGHT, SEEN_THROUGH, BACKGROUND, NO_OUTLINE)
            collector.submitText(poseStack, 0f, y, text, false, Font.DisplayMode.NORMAL, LightCoordsUtil.FULL_BRIGHT, TEXT, NO_BACKGROUND, NO_OUTLINE)
            poseStack.popPose()
        }
    }

    /** How far right of its middle [lines] reach, standing round a sphere [seenRadius] wide, in blocks. */
    fun reachRight(lines: List<Component>, seenRadius: Double): Double {
        val font = Minecraft.getInstance().font
        val ends = lines.mapIndexed { index, line -> seenRadius * sin(clockwiseOf(index)) + font.width(line) * TEXT_SCALE }
        return ends.maxOrNull()?.coerceAtLeast(seenRadius) ?: seenRadius
    }

    /** How wide its sphere, clear of the text, looks from [away] in the plane through its middle: wider than it is from nearby. */
    fun seenRadiusFrom(away: Double): Double =
        if (away > CLEAR_OF_THE_DIAL) CLEAR_OF_THE_DIAL * away / sqrt(away * away - CLEAR_OF_THE_DIAL * CLEAR_OF_THE_DIAL) else CLEAR_OF_THE_DIAL

    /** How far clockwise from straight up the screen the line at [index] stands, in radians. */
    private fun clockwiseOf(index: Int): Double = Math.toRadians(FIRST_LINE_DEGREES + index * LINE_STEP_DEGREES)

    private val UPRIGHT = Vec3(0.0, 1.0, 0.0)
    private val SOUTH = Vec3(0.0, 0.0, 1.0)
    private val NORTH = Vec3(0.0, 0.0, -1.0)
    private val EAST = Vec3(1.0, 0.0, 0.0)

    /** How far a ring reaches either way from its zero, in radians: all the way round, or a quarter turn each way. */
    private const val WHOLE_RING = Math.PI
    private const val HALF_RING = Math.PI / 2
    private const val QUARTER_DEGREES = 90.0
    private const val NONE = 1.0e-6
    private const val NEARLY_UPRIGHT = 0.999
    private const val SIXTEENTHS = 16.0
    private const val QUARTER_BLOCK = 4

    private const val RADIUS = 1.0
    private const val RING_SIDES = 48
    private const val RIM_THICKNESS = 0.025
    private const val TICK = 0.12
    private const val LONG_TICK = 0.24
    private const val TICK_THICKNESS = 0.03
    private const val POINTER_THICKNESS = 0.05

    val LIGHT = LightCoordsUtil.FULL_BRIGHT
    private val OPAQUE = 0xFF000000.toInt()

    /** The sphere the text stands round: the rings with their longest ticks; how far beyond it the text begins, and where each line sits. */
    const val SPHERE_RADIUS = RADIUS + LONG_TICK
    private const val TEXT_CLEARANCE = 0.1
    const val CLEAR_OF_THE_DIAL = SPHERE_RADIUS + TEXT_CLEARANCE
    private const val FIRST_LINE_DEGREES = 45.0
    private const val LINE_STEP_DEGREES = 15.0
    private const val TEXT_SCALE = 0.025f
    private val TEXT = 0xFFFFFFFF.toInt()
    private val SEEN_THROUGH = 0x60FFFFFF
    private val BACKGROUND = 0x40000000
    private const val NO_BACKGROUND = 0
    private const val NO_OUTLINE = 0
}
