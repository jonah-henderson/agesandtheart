package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Quaternionf
import kotlin.math.ceil

class RailCarRenderState : EntityRenderState() {
    var turned: Quaternionf? = null
    var track: List<TrackPiece> = emptyList()
}

/** A joint of a track as it is drawn: where its middle is, which way is right there, and the light on it. */
class TrackPiece(val at: Vec3, val right: Vec3, val light: Int)

/**
 * A car as a plain box to sit in, hung by two pairs of arms, and with it the track it runs on: two cables and the ties
 * between them. All of it stands in for models of their own.
 *
 * The car is drawn between its last two ticks exactly as its riders' eyes are, so the cabin is still about them.
 */
class RailCarRenderer(context: EntityRendererProvider.Context) : EntityRenderer<RailCar, RailCarRenderState>(context) {

    /** Each line's track as last measured, and when its light was read. */
    private class Measured(val track: Track, val pieces: List<TrackPiece>, val lightReadAt: Long)

    private val measured = mutableMapOf<Int, Measured>()

    override fun createRenderState() = RailCarRenderState()

    override fun affectedByCulling(car: RailCar): Boolean = false

    override fun extractRenderState(entity: RailCar, state: RailCarRenderState, partialTicks: Float) {
        super.extractRenderState(entity, state, partialTicks)
        val now = entity.pose
        val before = entity.poseBefore
        state.turned = if (now != null && before != null) between(before, now, partialTicks) else null
        state.track = LinesSeen.line(entity.level(), entity.lineId)?.let { piecesOf(entity.lineId, it.track, entity.level()) }.orEmpty()
    }

    private fun between(before: CarPose, now: CarPose, partialTicks: Float): Quaternionf =
        Quaternionf(Quaterniond(before.turned).slerp(now.turned, partialTicks.toDouble()))

    private fun piecesOf(line: Int, track: Track, level: Level): List<TrackPiece> {
        val known = measured[line]
        val isFresh = known != null && known.track === track && level.gameTime - known.lightReadAt in 0..<LIGHT_KEPT_FOR
        if (known != null && isFresh) return known.pieces
        val count = ceil(track.length / PIECE_LENGTH).toInt()
        val pieces = (0..count).map { piece ->
            val along = track.length * piece / count
            val at = track.pointAt(along)
            val right = track.towardAt(along).cross(UPRIGHT).normalize()
            TrackPiece(at, right, LightCoordsUtil.getLightCoords(level, BlockPos.containing(at)))
        }
        measured[line] = Measured(track, pieces, level.gameTime)
        return pieces
    }

    override fun submit(state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val here = Vec3(state.x, state.y, state.z)
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(TRACK)) { pose, buffer ->
            state.track.zipWithNext().forEachIndexed { index, (from, to) ->
                for (side in listOf(-CABLES_APART / 2, CABLES_APART / 2)) {
                    val near = from.at.add(from.right.scale(side)).subtract(here)
                    val far = to.at.add(to.right.scale(side)).subtract(here)
                    Boxes.beam(pose, buffer, near, far, from.right, CABLE_THICKNESS, from.light, to.light)
                }
                if (index % PIECES_TO_A_TIE == 0) {
                    val onward = to.at.subtract(from.at).normalize()
                    val left = from.at.subtract(from.right.scale(CABLES_APART / 2)).subtract(here)
                    Boxes.beam(pose, buffer, left, left.add(from.right.scale(CABLES_APART)), onward, TIE_THICKNESS, from.light, from.light)
                }
            }
        }
        val turned = state.turned ?: return
        poseStack.pushPose()
        // Its floor is where the entity is; it turns about where it is held.
        poseStack.rotate(turned)
        poseStack.translate(0.0, RailCar.FLOOR_DROP, 0.0)
        for ((texture, boxes) in CAR) {
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(texture)) { pose, buffer ->
                boxes.forEach { Boxes.box(pose, buffer, state.lightCoords, it) }
            }
        }
        poseStack.popPose()
        super.submit(state, poseStack, collector, camera)
    }

    private companion object {
        val UPRIGHT = Vec3(0.0, 1.0, 0.0)

        const val PIECE_LENGTH = 1.0
        const val LIGHT_KEPT_FOR = 20L
        const val CABLES_APART = 0.9
        const val CABLE_THICKNESS = 0.14
        const val TIE_THICKNESS = 0.1
        const val PIECES_TO_A_TIE = 3

        fun block(name: String): Identifier = Identifier.withDefaultNamespace("textures/block/$name.png")

        val TRACK = block("polished_deepslate")

        /** A box measured from the middle of the floor. */
        fun fromTheFloor(minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double) =
            AABB(minX, minY, minZ, maxX, maxY, maxZ).move(RailCar.FLOOR)

        const val HALF_WIDTH = 1.0
        const val FRONT = -1.5
        const val BACK = 1.5
        const val ROOF = 2.4
        const val SILL = 0.9
        const val LINTEL = 2.1
        const val WALL = 0.1
        const val POST = 0.15

        /** The cabin's floor, roof, back, sides up to the sill and above the windows, posts and nose. */
        val SHELL: List<AABB> = buildList {
            add(fromTheFloor(-HALF_WIDTH, -WALL, FRONT, HALF_WIDTH, 0.0, BACK))
            add(fromTheFloor(-HALF_WIDTH, ROOF, FRONT, HALF_WIDTH, ROOF + WALL, BACK))
            add(fromTheFloor(-HALF_WIDTH, 0.0, BACK - WALL, HALF_WIDTH, ROOF, BACK))
            add(fromTheFloor(-HALF_WIDTH, 0.0, FRONT, HALF_WIDTH, SILL - 0.2, FRONT + WALL))
            add(fromTheFloor(-HALF_WIDTH, LINTEL, FRONT, HALF_WIDTH, ROOF, FRONT + WALL))
            for (left in listOf(-HALF_WIDTH, HALF_WIDTH - WALL)) {
                add(fromTheFloor(left, 0.0, FRONT, left + WALL, SILL, BACK))
                add(fromTheFloor(left, LINTEL, FRONT, left + WALL, ROOF, BACK))
            }
            for (left in listOf(-HALF_WIDTH, HALF_WIDTH - POST)) add(fromTheFloor(left, 0.0, FRONT, left + POST, ROOF, FRONT + POST))
        }

        /** The arms that hold it from the track, and the bar each pair hangs by. */
        val ARMS: List<AABB> = listOf(-CarPose.HANGER_REACH, CarPose.HANGER_REACH).flatMap { along ->
            listOf(-CABLES_APART / 2, CABLES_APART / 2).map { across ->
                AABB(across - 0.06, ROOF - RailCar.FLOOR_DROP, along - 0.1, across + 0.06, 0.14, along + 0.1)
            } + AABB(-CABLES_APART / 2, 0.14, along - 0.1, CABLES_APART / 2, 0.26, along + 0.1)
        }

        val SEATS: List<AABB> = RailCar.SEATS.map { AABB(-0.3, -0.5, -0.25, 0.3, -0.02, 0.35).move(it) }

        val CAR: List<Pair<Identifier, List<AABB>>> = listOf(
            block("cut_copper") to SHELL,
            block("polished_blackstone") to ARMS,
            block("dark_oak_planks") to SEATS,
        )
    }
}
