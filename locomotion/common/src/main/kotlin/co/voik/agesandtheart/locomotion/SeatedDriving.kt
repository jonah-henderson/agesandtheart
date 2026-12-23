package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Seat
import co.voik.agesandtheart.locomotion.panel.PanelControl
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * A rider seated before a panel carrying a throttle and steering drives the car with their movement keys: forward held moves
 * the throttle lever on forward and back held moves it back, through stop and into reverse; left and right held move the
 * steering lever that way. The car takes each notch as its lever reaches it, and a lever let go settles into the nearest.
 */
class SeatedDriving {
    private val keysBefore = HashMap<UUID, Input>()

    /** Whether it still remembers a rider's keys, who may have left with a lever held. */
    val isHeedingAnyone: Boolean get() = keysBefore.isNotEmpty()

    /** [riders] of the car on line [lineId] heard at their keys, each seated in the seat [seatOf] says. */
    fun heed(riders: List<ServerPlayer>, lineId: Int, body: CarBody, seatOf: (ServerPlayer) -> Seat?, level: ServerLevel) {
        val lines = RailLines.of(level)
        val riderIds = riders.map { it.uuid }.toSet()
        val gone = keysBefore.filterKeys { it !in riderIds }
        gone.values.forEach { keys -> letGo(lines, lineId, keys, Input.EMPTY, level) }
        keysBefore.keys.retainAll(riderIds)
        for (rider in riders) {
            val keys = rider.lastClientInput
            val before = keysBefore.put(rider.uuid, keys) ?: Input.EMPTY
            val line = lines[lineId] ?: return
            seatOf(rider)?.let { throttleBefore(it, body, line::panelAt) } ?: continue
            letGo(lines, lineId, before, keys, level)
            hold(lines, lineId, before, keys, level)
        }
    }

    /** Each lever whose keys were held in [before] and are not in [keys] let go. */
    private fun letGo(lines: RailLines, lineId: Int, before: Input, keys: Input, level: ServerLevel) {
        for (lever in Lever.entries) {
            val wasHeld = heldWay(lever, before) != 0
            val isHeld = heldWay(lever, keys) != 0
            if (wasHeld && !isHeld) lines.letGoOfLever(lineId, lever, level)
        }
    }

    /** Each lever whose keys in [keys] newly hold it one way moved on toward its end that way. */
    private fun hold(lines: RailLines, lineId: Int, before: Input, keys: Input, level: ServerLevel) {
        for (lever in Lever.entries) {
            val way = heldWay(lever, keys)
            val isNewlyHeld = way != 0 && way != heldWay(lever, before)
            if (isNewlyHeld) lines.moveLever(lineId, lever, if (way > 0) lever.highest else lever.lowest, level)
        }
    }

    /** Which way [keys] hold [lever]: up its notches, down them, or neither where both or none of its keys are down. */
    private fun heldWay(lever: Lever, keys: Input): Int {
        val (up, down) = when (lever) {
            Lever.THROTTLE -> keys.forward to keys.backward
            Lever.STEERING -> keys.right to keys.left
        }
        return when {
            up == down -> 0
            up -> 1
            else -> -1
        }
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
                    val isOnItsUsersSide = fromThePanel.dot(panel.stance.facing.unitVec3) > 0
                    val isWithinReach = Vec3(fromThePanel.x, 0.0, fromThePanel.z).length() <= REACH
                    isOnItsUsersSide && isWithinReach
                }
                .sortedBy { middleOf(it.cell).distanceToSqr(seat.at) }
                .firstNotNullOfOrNull { panel ->
                    val controls = layoutOf(panel.cell).placed.map { it.control }
                    val throttle = controls.firstOrNull { it.isAThrottle }
                    throttle?.takeIf { PanelControl.STEERING in controls }
                }
        }
    }
}
