package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarPose
import io.netty.buffer.ByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * The car's own controls, until it has an instrument panel: each a box in front of its first seat, measured from the middle of
 * its floor, that a rider clicks. *Go* sends the car to the stop chosen, or else the way it faces to the next dock;
 * *stop* brakes it where it is; *turn* turns it right round, at a dock only; *lock* keeps it upright and facing as it is
 * whatever its track does, or lets it turn with its track again; and *stops* chooses each of the line's stops in turn.
 */
enum class CarControl(val box: AABB) {
    GO(AABB(-0.36, 0.78, -1.06, -0.24, 1.18, -0.94)),
    STOP(AABB(-0.08, 0.8, -1.08, 0.08, 0.9, -0.92)),
    TURN(AABB(0.2, 0.84, -1.1, 0.4, 1.04, -0.9)),
    LOCK(AABB(-0.52, 0.8, -1.06, -0.42, 0.88, -0.94)),
    STOPS(AABB(0.44, 0.8, -1.06, 0.52, 0.92, -0.94)),
    ;

    companion object {
        /** What the controls stand on. */
        val CONSOLE = AABB(-0.55, 0.0, -1.4, 0.55, 0.8, -0.9)

        /** How far a rider's hand reaches in the car, in blocks. */
        private const val REACH = 3.0

        /** The control a rider at [eye] looking along [look] points at in a car standing as [pose], if any. */
        fun aimedAt(pose: CarPose, eye: Vec3, look: Vec3): CarControl? {
            val from = pose.fromFloorOf(eye)
            val to = from.add(pose.turnedBack(look).scale(REACH))
            return entries
                .mapNotNull { control -> control.box.clip(from, to).orElse(null)?.let { control to it.distanceToSqr(from) } }
                .minByOrNull { it.second }
                ?.first
        }
    }
}

/** A rider working one of their car's controls. */
data class WorkControlPayload(val control: CarControl) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<WorkControlPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<WorkControlPayload> = CustomPacketPayload.Type(Locomotion.id("work_control"))
        val STREAM_CODEC: StreamCodec<ByteBuf, WorkControlPayload> =
            ByteBufCodecs.idMapper({ CarControl.entries[it] }, CarControl::ordinal).map(::WorkControlPayload, WorkControlPayload::control)

        /** Only from someone riding the car. Each control issues its command to the line, as anything else that works it does. */
        fun handle(player: ServerPlayer, payload: WorkControlPayload) {
            val car = player.vehicle as? RailCar ?: return
            val level = player.level()
            val lines = RailLines.of(level)
            val line = lines[car.lineId] ?: return
            val chosen = line.chosenStop
            val isWorked = when (payload.control) {
                CarControl.GO -> if (chosen != null) goToChosen(player, lines, line, chosen) else lines.send(line.id, level)
                CarControl.STOP -> lines.stop(line.id, level)
                CarControl.TURN -> lines.dockStoodAt(line, level) != null && lines.turnRound(line.id, level)
                CarControl.LOCK -> lines.toggleLock(line.id, level)
                CarControl.STOPS -> chooseNextStop(player, lines, line)
            }
            val isTurnedAwayFromADock = payload.control == CarControl.TURN && !isWorked && lines.dockStoodAt(line, level) == null
            if (isTurnedAwayFromADock) player.sendOverlayMessage(CallButtonBlock.message("turns_at_docks"))
            val isHeldBack = payload.control == CarControl.GO && !isWorked && lines.isHeld(line, level)
            if (isHeldBack) player.sendOverlayMessage(CallButtonBlock.message(RailLines.Called.HELD.key))
            level.playSound(null, car.blockPosition(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, CLICK_VOLUME, if (isWorked) WORKED else NOT_WORKED)
        }

        private fun goToChosen(player: ServerPlayer, lines: RailLines, line: RailLine, chosen: Int): Boolean {
            val called = lines.sendToStop(line.id, chosen, player.level()) ?: return false
            if (called != RailLines.Called.COMING) player.sendOverlayMessage(CallButtonBlock.message(called.key))
            return called == RailLines.Called.COMING
        }

        private fun chooseNextStop(player: ServerPlayer, lines: RailLines, line: RailLine): Boolean {
            val (stop, chosen, stops) = lines.chooseNextStop(line.id, player.level())
                ?: return false.also { player.sendOverlayMessage(CallButtonBlock.message("no_stops")) }
            player.sendOverlayMessage(CallButtonBlock.message("stop_chosen", stop.called(chosen), chosen, stops))
            return true
        }

        private const val CLICK_VOLUME = 0.4f
        private const val WORKED = 0.8f
        private const val NOT_WORKED = 0.5f
    }
}
