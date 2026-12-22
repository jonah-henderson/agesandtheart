package co.voik.agesandtheart.locomotion.panel

import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.THROTTLE_NOTCHES
import co.voik.agesandtheart.locomotion.ride.OrientationMode
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.ride.SpeedLimit
import co.voik.agesandtheart.locomotion.track.Routes
import co.voik.agesandtheart.locomotion.track.Steering
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import kotlin.math.floor

/**
 * What a car's controls show of it at a moment: where each is set, how fast the car goes as a share of its pace's top speed,
 * how far it is turned round, where it is going, and whether it moves or waits. Every client holds the line it reads.
 */
data class PanelReadings(
    val throttleShare: Double,
    val steering: Steering,
    val orientation: OrientationMode,
    val isHeldRigid: Boolean,
    val isRough: Boolean,
    val speedLimitShare: Double,
    val opensDoorsAtDocks: Boolean,
    val priorityNumber: Int,
    val speedShare: Double,
    val turnedRound: Double,
    val nextStop: String?,
    val numberOfStopHeadedFor: Int?,
    val isMoving: Boolean,
    val isAccelerating: Boolean,
    val isDecelerating: Boolean,
    val isWaiting: Boolean,
    val time: Double,
) {
    /** Whether a flashing lamp is lit now. */
    val isFlashLit: Boolean get() = floor(time / FLASH_TICKS).toLong() % 2 == 0L

    companion object {
        private const val FLASH_TICKS = 8.0

        /** How far back speed is compared with to tell speeding up from slowing down, in ticks, and the least change that counts. */
        private const val SPEED_CHANGE_OVER = 1.0
        private const val LEAST_SPEED_CHANGE = 1.0e-4

        /** What [line]'s controls show at [time], its stops as [network] has them. */
        fun of(line: RailLine, network: TrackNetwork, time: Double): PanelReadings {
            val isAtRest = line.car.isAtRest(line.track, time)
            val headedFor = line.legs.lastOrNull()?.route?.lastOrNull()?.takeIf { !isAtRest && it in network.stops }
            fun numberOf(stop: BlockPos): Int? {
                val from = line.route.firstOrNull() ?: return null
                val stopsInOrder = Routes.reachedInOrder(network, from).filter { it in network.stops }
                return stopsInOrder.indexOf(stop).takeIf { it >= 0 }?.plus(1)
            }
            val numberOfStop = headedFor?.let(::numberOf)
            val speed = line.car.speedAt(line.track, time)
            val speedChange = if (isAtRest) 0.0 else speed - line.car.speedAt(line.track, time - SPEED_CHANGE_OVER)
            val limitShare = line.speedLimit?.let { it.halfBlocksPerSecond.toDouble() / SpeedLimit.FASTEST } ?: 1.0
            return PanelReadings(
                throttleShare = line.throttle.toDouble() / THROTTLE_NOTCHES,
                steering = line.steering,
                orientation = line.orientationMode,
                isHeldRigid = line.isHeldRigid,
                isRough = line.pace == Pace.ROUGH,
                speedLimitShare = limitShare,
                opensDoorsAtDocks = line.body?.opensDoorsAtDocks ?: true,
                priorityNumber = line.priority.number,
                speedShare = (speed / line.pace.topSpeed).coerceIn(0.0, 1.0),
                turnedRound = line.car.turnedRoundAt(time),
                nextStop = headedFor?.let { network.nameOf(it) ?: numberOfStop?.toString() },
                numberOfStopHeadedFor = numberOfStop,
                isMoving = !isAtRest,
                isAccelerating = speedChange > LEAST_SPEED_CHANGE,
                isDecelerating = speedChange < -LEAST_SPEED_CHANGE,
                isWaiting = line.waiting != null,
                time = time,
            )
        }
    }
}
