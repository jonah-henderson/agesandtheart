package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.Shaking
import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.math.Axis
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.resources.model.ModelBakery
import net.minecraft.core.Direction
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sin

/** How far a struck body is tipped this frame, and along which line, as a boat rocks when struck. */
class Wobble(val degrees: Float, private val towardX: Float, private val towardZ: Float) {

    /** Tips [poseStack] about the level line square to the blow, top first away from it, about the pose's origin. */
    fun apply(poseStack: PoseStack) {
        if (degrees == 0.0f) return
        poseStack.rotateDegrees(Axis.of(Vector3f(towardZ, 0.0f, -towardX)), degrees)
    }

    companion object {
        val STILL = Wobble(0.0f, 1.0f, 0.0f)

        /** A boat's swing for [shaking], made smaller by [smallness] for a larger body. */
        fun of(shaking: Shaking, partialTicks: Float, smallness: Float = 1.0f): Wobble {
            val ticksLeft = shaking.ticksLeft - partialTicks
            if (ticksLeft <= 0.0f) return STILL
            val strength = (shaking.strength - partialTicks).coerceAtLeast(0.0f)
            val degrees = sin(ticksLeft) * ticksLeft * strength / BOAT_SWING_DIVISOR * shaking.firstWay * smallness
            return Wobble(degrees, cos(shaking.bearing), sin(shaking.bearing))
        }

        /** What a boat's rocking divides its damage by. */
        private const val BOAT_SWING_DIVISOR = 10.0f
    }
}

/** Vanilla's mining cracks, drawn over a body as far as it is broken. */
object Cracks {
    const val NONE = -1
    private const val STAGES = 10

    /** Which of the ten breaking stages to draw for [brokenShare], or [NONE], as vanilla reads a block's mining progress. */
    fun stageOf(brokenShare: Float): Int =
        if (brokenShare <= 0.0f) NONE else (brokenShare * STAGES).toInt().coerceIn(0, STAGES - 1)

    /**
     * The cracks over the unit cell at the pose's origin, through vanilla's crumbling render type — drawn as plain
     * geometry, since the breaking-block submission draws nothing for a block an entity submits, and a hair larger
     * than the cell, so its faces never cover them.
     */
    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, stage: Int) {
        if (stage == NONE) return
        collector.order(AFTER_THE_BLOCKS).submitCustomGeometry(poseStack, ModelBakery.DESTROY_TYPES[stage]) { pose, buffer ->
            UnitCube.draw(pose, buffer, STAND_OUT)
        }
    }

    /** After the body's own blocks, which would otherwise cover them. */
    const val AFTER_THE_BLOCKS = 1

    private const val STAND_OUT = 1.006f
}

/** The unit cell drawn as plain geometry, full bright, every face outward. */
object UnitCube {

    /** The cell from its corner at the origin, scaled by [scale] about its middle. */
    fun draw(pose: PoseStack.Pose, buffer: VertexConsumer, scale: Float) {
        for (face in Direction.entries) {
            val normal = face.unitVec3f
            for ((corner, uv) in CORNERS.getValue(face).zip(UVS)) {
                buffer.addVertex(
                    pose,
                    MIDDLE + (corner.x() - MIDDLE) * scale,
                    MIDDLE + (corner.y() - MIDDLE) * scale,
                    MIDDLE + (corner.z() - MIDDLE) * scale,
                )
                    .setColor(WHITE)
                    .setUv(uv.first, uv.second)
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(FULL_BRIGHT)
                    .setNormal(pose, normal.x(), normal.y(), normal.z())
            }
        }
    }

    private const val MIDDLE = 0.5f
    private const val WHITE = -1

    /** Full block and sky light, packed: what a draw is lit at to be unlit by the world. */
    private const val FULL_BRIGHT = (15 shl 20) or (15 shl 4)

    /** Each face wound so it faces outward where back faces are culled, and each face's texture corners. */
    private val CORNERS: Map<Direction, List<Vector3f>> = mapOf(
        Direction.DOWN to listOf(Vector3f(1f, 0f, 0f), Vector3f(1f, 0f, 1f), Vector3f(0f, 0f, 1f), Vector3f(0f, 0f, 0f)),
        Direction.UP to listOf(Vector3f(0f, 1f, 1f), Vector3f(1f, 1f, 1f), Vector3f(1f, 1f, 0f), Vector3f(0f, 1f, 0f)),
        Direction.NORTH to listOf(Vector3f(0f, 1f, 0f), Vector3f(1f, 1f, 0f), Vector3f(1f, 0f, 0f), Vector3f(0f, 0f, 0f)),
        Direction.SOUTH to listOf(Vector3f(1f, 0f, 1f), Vector3f(1f, 1f, 1f), Vector3f(0f, 1f, 1f), Vector3f(0f, 0f, 1f)),
        Direction.WEST to listOf(Vector3f(0f, 0f, 1f), Vector3f(0f, 1f, 1f), Vector3f(0f, 1f, 0f), Vector3f(0f, 0f, 0f)),
        Direction.EAST to listOf(Vector3f(1f, 1f, 0f), Vector3f(1f, 1f, 1f), Vector3f(1f, 0f, 1f), Vector3f(1f, 0f, 0f)),
    )
    private val UVS: List<Pair<Float, Float>> = listOf(0f to 0f, 0f to 1f, 1f to 1f, 1f to 0f)
}
