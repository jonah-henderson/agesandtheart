package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Rails
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackStyle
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
    var style: TrackStyle = TrackStyle.ONE_RAIL_HANGING
    var track: List<TrackPiece> = emptyList()
}

/** A joint of a track as it is drawn: where its middle is, which way is right and up there, and the light on it. */
class TrackPiece(val at: Vec3, val right: Vec3, val up: Vec3, val light: Int)

/**
 * A car as a plain box to sit in, hung by arms or standing on bogies, and with it the track it runs on: its rails and the
 * ties between two. All of it stands in for models of their own.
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
        val line = LinesSeen.line(entity.level(), entity.lineId)
        state.style = line?.style ?: TrackStyle.ONE_RAIL_HANGING
        state.track = line?.let { piecesOf(entity.lineId, it.track, entity.level()) }.orEmpty()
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
            val toward = track.towardAt(along)
            val right = toward.cross(UPRIGHT).normalize()
            TrackPiece(at, right, right.cross(toward), LightCoordsUtil.getLightCoords(level, BlockPos.containing(at)))
        }
        measured[line] = Measured(track, pieces, level.gameTime)
        return pieces
    }

    override fun submit(state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        submitTrack(state, poseStack, collector)
        val turned = state.turned ?: return
        poseStack.pushPose()
        // Its floor is where the entity is, and it turns about where it is held.
        poseStack.rotate(turned)
        submitBoxes(CABIN, state, poseStack, collector)
        poseStack.translate(-state.style.floor.x, -state.style.floor.y, -state.style.floor.z)
        submitBoxes(heldBy(state.style), state, poseStack, collector)
        poseStack.popPose()
        super.submit(state, poseStack, collector, camera)
    }

    private fun submitBoxes(boxes: List<Pair<Identifier, List<AABB>>>, state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector) {
        for ((texture, textured) in boxes) {
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(texture)) { pose, buffer ->
                textured.forEach { Boxes.box(pose, buffer, state.lightCoords, it) }
            }
        }
    }

    /** Its rails, and between two of them a tie every few pieces: above them where a car hangs, beneath where one stands. */
    private fun submitTrack(state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val here = Vec3(state.x, state.y, state.z)
        val rails = RailsDrawn.of(state.style)
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(TRACK)) { pose, buffer ->
            state.track.zipWithNext().forEachIndexed { index, (from, to) ->
                fun at(piece: TrackPiece, across: Double, down: Double) = piece.at.add(piece.right.scale(across)).subtract(piece.up.scale(down)).subtract(here)
                for (across in rails.across) {
                    Boxes.beam(pose, buffer, at(from, across, rails.drop), at(to, across, rails.drop), from.right, rails.thickness, from.light, to.light)
                }
                val hasATie = rails.across.size > 1 && index % PIECES_TO_A_TIE == 0
                if (hasATie) {
                    val onward = to.at.subtract(from.at).normalize()
                    val tieDrop = if (state.style.hold == Hold.STANDING) rails.thickness + TIE_THICKNESS / 2 else 0.0
                    val left = at(from, -rails.tieHalfLength, tieDrop)
                    Boxes.beam(pose, buffer, left, left.add(from.right.scale(2 * rails.tieHalfLength)), onward, TIE_THICKNESS, from.light, from.light)
                }
            }
        }
    }

    /** How a style's rails are drawn: how far to the right of the track's line each is, how thick, and how far below it. */
    private class RailsDrawn(val across: List<Double>, val thickness: Double, val drop: Double, val tieHalfLength: Double) {
        companion object {
            fun of(style: TrackStyle): RailsDrawn {
                val thickness = when (style.rails) {
                    Rails.ONE -> MONORAIL_THICKNESS
                    Rails.TWO -> RAIL_THICKNESS
                }
                val across = when (style.rails) {
                    Rails.ONE -> listOf(0.0)
                    Rails.TWO -> listOf(-RAILS_APART / 2, RAILS_APART / 2)
                }
                // A car standing rides on top of its rails; one hanging is held about them.
                val drop = if (style.hold == Hold.STANDING) thickness / 2 else 0.0
                val tieHalfLength = if (style.hold == Hold.STANDING) SLEEPER_HALF_LENGTH else RAILS_APART / 2
                return RailsDrawn(across, thickness, drop, tieHalfLength)
            }
        }
    }

    private companion object {
        val UPRIGHT = Vec3(0.0, 1.0, 0.0)

        const val PIECE_LENGTH = 1.0
        const val LIGHT_KEPT_FOR = 20L
        const val RAILS_APART = 0.9
        const val RAIL_THICKNESS = 0.14
        const val MONORAIL_THICKNESS = 0.3
        const val TIE_THICKNESS = 0.1
        const val SLEEPER_HALF_LENGTH = 0.75
        const val PIECES_TO_A_TIE = 3

        fun block(name: String): Identifier = Identifier.withDefaultNamespace("textures/block/$name.png")

        val TRACK = block("polished_deepslate")

        /** A box measured from the middle of the floor, as the whole cabin is. */
        fun fromTheFloor(minX: Double, minY: Double, minZ: Double, maxX: Double, maxY: Double, maxZ: Double) =
            AABB(minX, minY, minZ, maxX, maxY, maxZ)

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

        val HELD_AT: List<Double> = listOf(-CarPose.HANGER_REACH, CarPose.HANGER_REACH)

        /** Measured from where it is held, as everything that holds it is. */
        val ROOF_FROM_TRACK = ROOF - TrackStyle.HUNG_FLOOR_DROP

        /** An arm up from the roof to each of two rails, and the bar over both that each pair hangs by. */
        val ARMS_TO_TWO_RAILS: List<AABB> = HELD_AT.flatMap { along ->
            listOf(-RAILS_APART / 2, RAILS_APART / 2).map { across ->
                AABB(across - 0.06, ROOF_FROM_TRACK, along - 0.1, across + 0.06, 0.14, along + 0.1)
            } + AABB(-RAILS_APART / 2, 0.14, along - 0.1, RAILS_APART / 2, 0.26, along + 0.1)
        }

        /** An arm up beside one rail from the roof, hooked over its top. */
        val ARMS_TO_ONE_RAIL: List<AABB> = HELD_AT.flatMap { along ->
            val beside = MONORAIL_THICKNESS / 2 + 0.04
            listOf(
                AABB(beside, ROOF_FROM_TRACK, along - 0.1, beside + 0.12, MONORAIL_THICKNESS / 2 + 0.12, along + 0.1),
                AABB(-beside, MONORAIL_THICKNESS / 2, along - 0.1, beside + 0.12, MONORAIL_THICKNESS / 2 + 0.12, along + 0.1),
            )
        }

        /** Under the floor, a block standing on each of two rails, joined across. */
        val BOGIES_ON_TWO_RAILS: List<AABB> = HELD_AT.flatMap { along ->
            val floorBottom = TrackStyle.STANDING_FLOOR_RISE - WALL
            listOf(-RAILS_APART / 2, RAILS_APART / 2).map { across ->
                AABB(across - 0.1, 0.0, along - 0.3, across + 0.1, floorBottom, along + 0.3)
            } + AABB(-RAILS_APART / 2, floorBottom - 0.15, along - 0.08, RAILS_APART / 2, floorBottom, along + 0.08)
        }

        /** Under the floor, a block astride one rail, its sides reaching down past the rail's. */
        val BOGIES_ON_ONE_RAIL: List<AABB> = HELD_AT.flatMap { along ->
            val floorBottom = TrackStyle.STANDING_FLOOR_RISE - WALL
            val beside = MONORAIL_THICKNESS / 2 + 0.02
            listOf(
                AABB(-beside - 0.1, 0.0, along - 0.35, beside + 0.1, floorBottom, along + 0.35),
                AABB(-beside - 0.1, -MONORAIL_THICKNESS * 0.8, along - 0.3, -beside, 0.0, along + 0.3),
                AABB(beside, -MONORAIL_THICKNESS * 0.8, along - 0.3, beside + 0.1, 0.0, along + 0.3),
            )
        }

        val SEATS: List<AABB> = RailCar.SEATS.map { AABB(-0.3, -0.5, -0.25, 0.3, -0.02, 0.35).move(it) }

        val CABIN: List<Pair<Identifier, List<AABB>>> = listOf(
            block("cut_copper") to SHELL,
            block("dark_oak_planks") to SEATS,
        )

        /** What holds the car to its track, measured from where it is held. */
        fun heldBy(style: TrackStyle): List<Pair<Identifier, List<AABB>>> {
            val boxes = when (style.hold) {
                Hold.HANGING -> if (style.rails == Rails.ONE) ARMS_TO_ONE_RAIL else ARMS_TO_TWO_RAILS
                Hold.STANDING -> if (style.rails == Rails.ONE) BOGIES_ON_ONE_RAIL else BOGIES_ON_TWO_RAILS
            }
            return listOf(block("polished_blackstone") to boxes)
        }
    }
}
