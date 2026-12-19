package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.CarControl
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.entity.EntityRenderer
import net.minecraft.client.renderer.entity.EntityRendererProvider
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.AABB
import org.joml.Quaterniond
import org.joml.Quaternionf

class RailCarRenderState : EntityRenderState() {
    var turned: Quaternionf? = null
    var mountings: List<Mounting> = listOf(Mounting(Gauge.ONE_RAIL, Hold.HANGING))
    var pointedAt: CarControl? = null
    var isLocked: Boolean = false
}

/**
 * A car as a plain box to sit in, hung by arms or standing on bogies. All of it stands in for models of their own.
 *
 * The car is drawn between its last two ticks exactly as its riders' eyes are, so the cabin is still about them.
 */
class RailCarRenderer(context: EntityRendererProvider.Context) : EntityRenderer<RailCar, RailCarRenderState>(context) {

    override fun createRenderState() = RailCarRenderState()

    override fun affectedByCulling(car: RailCar): Boolean = false

    override fun extractRenderState(entity: RailCar, state: RailCarRenderState, partialTicks: Float) {
        super.extractRenderState(entity, state, partialTicks)
        val now = entity.pose
        val before = entity.poseBefore
        state.turned = if (now != null && before != null) between(before, now, partialTicks) else null
        val line = LinesSeen.line(entity.level(), entity.lineId)
        state.mountings = line?.legs?.map { it.mounting }?.distinct() ?: listOf(Mounting(Gauge.ONE_RAIL, Hold.HANGING))
        state.isLocked = line?.lock != null
        val isRiddenHere = Minecraft.getInstance().player?.vehicle === entity
        state.pointedAt = if (isRiddenHere) CarControlsView.pointedAt else null
    }

    private fun between(before: CarPose, now: CarPose, partialTicks: Float): Quaternionf =
        Quaternionf(Quaterniond(before.turned).slerp(now.turned, partialTicks.toDouble()))

    override fun submit(state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        val turned = state.turned ?: return
        poseStack.pushPose()
        // Its floor is where the entity is, and it turns about where it is held.
        poseStack.rotate(turned)
        submitBoxes(CABIN, state, poseStack, collector)
        submitControls(state, poseStack, collector)
        for (mounting in state.mountings) {
            val floor = mounting.floor
            poseStack.pushPose()
            poseStack.translate(-floor.x, -floor.y, -floor.z)
            submitBoxes(heldBy(mounting), state, poseStack, collector)
            poseStack.popPose()
        }
        poseStack.popPose()
        super.submit(state, poseStack, collector, camera)
    }

    /** The console and its controls, the one a rider points at drawn bright. */
    private fun submitControls(state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector) {
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(CONSOLE_TEXTURE)) { pose, buffer ->
            Boxes.box(pose, buffer, state.lightCoords, CarControl.CONSOLE)
        }
        for (control in CarControl.entries) {
            val colour = if (control == state.pointedAt) Boxes.WHITE else RESTING_CONTROL
            val isPushedIn = control == CarControl.LOCK && state.isLocked
            val box = if (isPushedIn) control.box.move(0.0, -PUSHED_IN_BY, 0.0) else control.box
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(CONTROL_TEXTURES.getValue(control))) { pose, buffer ->
                Boxes.box(pose, buffer, state.lightCoords, box, colour)
            }
        }
    }

    private fun submitBoxes(boxes: List<Pair<Identifier, List<AABB>>>, state: RailCarRenderState, poseStack: PoseStack, collector: SubmitNodeCollector) {
        for ((texture, textured) in boxes) {
            collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(texture)) { pose, buffer ->
                textured.forEach { Boxes.box(pose, buffer, state.lightCoords, it) }
            }
        }
    }

    private companion object {
        val MONORAIL_THICKNESS = Gauge.ONE_RAIL.thickness

        fun block(name: String): Identifier = Identifier.withDefaultNamespace("textures/block/$name.png")

        val CONSOLE_TEXTURE = block("polished_blackstone")
        val CONTROL_TEXTURES: Map<CarControl, Identifier> = mapOf(
            CarControl.GO to block("gold_block"),
            CarControl.STOP to block("redstone_block"),
            CarControl.TURN to block("copper_block"),
            CarControl.LOCK to block("lapis_block"),
            CarControl.STOPS to block("emerald_block"),
        )

        /** How far the lock sinks into the console while the car's orientation is locked. */
        const val PUSHED_IN_BY = 0.06
        val RESTING_CONTROL = 0xFFA0A0A0.toInt()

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
        val ROOF_FROM_TRACK = ROOF - Mounting.HUNG_FLOOR_DROP

        /**
         * As Riven's maglev is held: above its two rails a unit riding them, a shoe down on each, and a stalk from the unit
         * down between them to the roof.
         */
        fun hungFromTwoRails(gauge: Gauge): List<AABB> = HELD_AT.flatMap { along ->
            val railTop = gauge.thickness / 2
            val outermost = gauge.railsApart / 2 + gauge.thickness
            gauge.across.map { across ->
                AABB(across - gauge.thickness, railTop, along - 0.2, across + gauge.thickness, railTop + 0.08, along + 0.2)
            } + listOf(
                AABB(-outermost, railTop + 0.08, along - 0.15, outermost, railTop + 0.24, along + 0.15),
                AABB(-0.08, ROOF_FROM_TRACK, along - 0.08, 0.08, railTop + 0.08, along + 0.08),
            )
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
        fun bogiesOnTwoRails(gauge: Gauge): List<AABB> = HELD_AT.flatMap { along ->
            val floorBottom = Mounting.STANDING_FLOOR_RISE - WALL
            val halfApart = gauge.railsApart / 2
            gauge.across.map { across ->
                AABB(across - 0.1, 0.0, along - 0.3, across + 0.1, floorBottom, along + 0.3)
            } + AABB(-halfApart, floorBottom - 0.15, along - 0.08, halfApart, floorBottom, along + 0.08)
        }

        /** Under the floor, a block astride one rail, its sides reaching down past the rail's. */
        val BOGIES_ON_ONE_RAIL: List<AABB> = HELD_AT.flatMap { along ->
            val floorBottom = Mounting.STANDING_FLOOR_RISE - WALL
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
        fun heldBy(mounting: Mounting): List<Pair<Identifier, List<AABB>>> {
            val gauge = mounting.gauge
            val boxes = when (mounting.hold) {
                Hold.HANGING -> if (gauge.hasTwoRails) hungFromTwoRails(gauge) else ARMS_TO_ONE_RAIL
                Hold.STANDING -> if (gauge.hasTwoRails) bogiesOnTwoRails(gauge) else BOGIES_ON_ONE_RAIL
            }
            return listOf(block("polished_blackstone") to boxes)
        }
    }
}
