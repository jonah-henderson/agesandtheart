package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Seat
import co.voik.agesandtheart.locomotion.panel.PanelCategory
import co.voik.agesandtheart.locomotion.panel.PanelControl
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.track.Steering
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * A rider seated before a panel carrying a throttle and steering drives the car with their movement keys: forward pushes
 * the throttle forward and back pulls it back, and left and right turn the steering a step that way, each as a press on
 * the panel would. A key works once as it goes down.
 */
class SeatedDriving {
    private val keysBefore = HashMap<UUID, Input>()

    /** [riders] of the car on line [lineId] heard at their keys, each seated in the seat [seatOf] says. */
    fun heed(riders: List<ServerPlayer>, lineId: Int, body: CarBody, seatOf: (ServerPlayer) -> Seat?, heardAt: BlockPos) {
        keysBefore.keys.retainAll(riders.map { it.uuid }.toSet())
        for (rider in riders) {
            val keys = rider.lastClientInput
            val before = keysBefore.put(rider.uuid, keys) ?: Input.EMPTY
            val lines = RailLines.of(rider.level())
            val line = lines[lineId] ?: return
            val throttle = seatOf(rider)?.let { throttleBefore(it, body, line::panelAt) } ?: continue
            fun pressed(isDown: (Input) -> Boolean) = isDown(keys) && !isDown(before)
            when {
                pressed(Input::forward) -> WorkPanelPayload.work(rider, lines, line, throttle, PanelControl.PUSHED_FORWARD, heardAt)
                pressed(Input::backward) -> WorkPanelPayload.work(rider, lines, line, throttle, PanelControl.PULLED_BACK, heardAt)
                pressed(Input::left) -> steer(rider, lines, line, towardTheLeft = true, heardAt)
                pressed(Input::right) -> steer(rider, lines, line, towardTheLeft = false, heardAt)
            }
        }
    }

    private fun steer(rider: ServerPlayer, lines: RailLines, line: RailLine, towardTheLeft: Boolean, heardAt: BlockPos) {
        val step = if (towardTheLeft) -1 else 1
        val steered = Steering.entries[(line.steering.ordinal + step).coerceIn(0, Steering.entries.lastIndex)]
        WorkPanelPayload.work(rider, lines, line, PanelControl.STEERING, steered.ordinal, heardAt)
    }

    companion object {
        /** How far from a panel a seat may be and still face it, in blocks. */
        private const val REACH = 3.0
        private const val HALF_A_BLOCK = 0.5

        /**
         * The throttle a rider in [seat] drives by, on the nearest panel of [body] that faces the seat within reach and
         * carries a throttle and steering, its layout as [layoutOf] gives it; null where none does.
         */
        fun throttleBefore(seat: Seat, body: CarBody, layoutOf: (BlockPos) -> PanelLayout): PanelControl? {
            fun middleOf(cell: BlockPos): Vec3 = body.fromFloor(cell).add(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK)
            return body.panels
                .filter { panel ->
                    val fromThePanel = seat.at.subtract(middleOf(panel.cell))
                    val isOnItsUsersSide = fromThePanel.dot(panel.facing.unitVec3) > 0
                    val isWithinReach = Vec3(fromThePanel.x, 0.0, fromThePanel.z).length() <= REACH
                    isOnItsUsersSide && isWithinReach
                }
                .sortedBy { middleOf(it.cell).distanceToSqr(seat.at) }
                .firstNotNullOfOrNull { panel ->
                    val controls = layoutOf(panel.cell).placed.map { it.control }
                    val throttle = controls.firstOrNull { it.category == PanelCategory.THROTTLES }
                    throttle?.takeIf { PanelControl.STEERING in controls }
                }
        }
    }
}
