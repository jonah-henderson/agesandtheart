package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.panel.DoorButtons
import co.voik.agesandtheart.locomotion.panel.PanelAbilities
import co.voik.agesandtheart.locomotion.panel.PanelControl
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PanelPress
import co.voik.agesandtheart.locomotion.panel.PlacedControl
import co.voik.agesandtheart.locomotion.ride.OrientationMode
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.ride.SpeedLimit
import co.voik.agesandtheart.locomotion.track.Steering
import co.voik.agesandtheart.platform.Services
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import java.util.Optional
import kotlin.math.abs
import net.minecraft.network.chat.Component
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource

/**
 * A rider working a control on their car's panel. Each issues its command to the line, as anything else that works it does:
 * a stick moves the throttle a notch forward or back, setting off, easing to the notch's speed or braking at stop; the station selector
 * offers the line's stops to choose from; a lift's button sends the car to the stop of its number; compensation turns the
 * pace from one to the other. Displays work nothing, and a lamp clicked moves on to when it is next lit.
 */
data class WorkPanelPayload(val cell: BlockPos, val press: PanelPress) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<WorkPanelPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<WorkPanelPayload> = CustomPacketPayload.Type(Locomotion.id("work_panel"))
        val STREAM_CODEC: StreamCodec<ByteBuf, WorkPanelPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, WorkPanelPayload::cell,
            PanelPress.STREAM_CODEC, WorkPanelPayload::press,
            ::WorkPanelPayload,
        )

        /** Only from someone in the car, seated or standing, on a control its panel carries. */
        fun handle(player: ServerPlayer, payload: WorkPanelPayload) {
            val car = player.vehicle as? RailCar ?: MovingCarCollision.carAboard(player) ?: return
            val lines = RailLines.of(player.level())
            val line = lines[car.lineId] ?: return
            val press = payload.press
            val placed = line.panelAt(payload.cell).at(press.column, press.row) ?: return
            val isWhereItWasPressed = placed.column == press.column && placed.row == press.row
            if (!isWhereItWasPressed) return
            if (placed.control.isALamp) {
                val movedOn = placed.withLampMovedOn()
                lines.setPanel(line.id, payload.cell, line.panelAt(payload.cell).replacing(movedOn))
                lampMovedOn(player, movedOn, car.blockPosition())
                return
            }
            work(player, lines, line, placed.control, press.button, car.blockPosition())
        }

        /** [player] told what a lamp they clicked is set to now, heard at [heardAt]. */
        fun lampMovedOn(player: ServerPlayer, lamp: PlacedControl, heardAt: BlockPos) {
            player.sendOverlayMessage(CallButtonBlock.message(lamp.lamp.key))
            player.level().playSound(null, heardAt, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, CLICK_VOLUME, WORKED)
        }

        /** [player] working [control] on a panel of [line]'s car, by its [button], heard at [heardAt]. */
        fun work(player: ServerPlayer, lines: RailLines, line: RailLine, control: PanelControl, button: Int, heardAt: BlockPos) {
            val isWorked = CarCommands(player, lines, line).work(control, button) ?: return
            player.level().playSound(null, heardAt, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, CLICK_VOLUME, if (isWorked) WORKED else NOT_WORKED)
        }

        private const val CLICK_VOLUME = 0.4f
        private const val WORKED = 0.8f
        private const val NOT_WORKED = 0.5f
    }
}

/** What the controls on [line]'s panel do, worked by [rider], who is told on their screen what came of it where that is not plain. */
private class CarCommands(private val rider: ServerPlayer, private val lines: RailLines, private val line: RailLine) {
    private val level = rider.level()

    /** Whether [control] did what its [button] asks; null where it works nothing. */
    fun work(control: PanelControl, button: Int): Boolean? = when (control) {
        PanelControl.SINGLE_STICK_THROTTLE, PanelControl.TWIN_STICK_THROTTLE -> moveThrottle(if (button == PanelControl.PUSHED_FORWARD) 1 else -1)
        PanelControl.STATION_SELECTOR -> offerStops()
        PanelControl.LIFT_BUTTONS, PanelControl.LIFT_KEYPAD -> pressLiftButton(button)
        PanelControl.GO -> go()
        PanelControl.STOP -> stop()
        PanelControl.TURN_ROUND -> turnRound()
        PanelControl.STEERING -> steer(button)
        PanelControl.PRIORITY -> offerPriority()
        PanelControl.LOCK_ORIENTATION -> setOrientation(button)
        PanelControl.SWING_LOCK -> toggleHeldRigid()
        PanelControl.COMPENSATION -> offerCompensation()
        PanelControl.SPEED_LIMIT -> offerSpeedLimit()
        PanelControl.DOORS_AT_DOCKS -> toggleDoorsAtDocks()
        PanelControl.DOOR_BUTTONS -> workDoors(button)
        PanelControl.NEXT_STOP, PanelControl.SPEED_GAUGE -> null
        PanelControl.RED_LAMP, PanelControl.AMBER_LAMP, PanelControl.GREEN_LAMP, PanelControl.BLUE_LAMP, PanelControl.WHITE_LAMP -> null
    }

    private fun tell(what: String, vararg about: Any) = rider.sendOverlayMessage(CallButtonBlock.message(what, *about))

    private fun go(): Boolean {
        val isSent = lines.send(line.id, level)
        if (!isSent && lines.isHeld(line, level)) tell(RailLines.Called.HELD.key)
        return isSent
    }

    private fun stop(): Boolean = lines.stop(line.id, level)

    /** The throttle moved a notch [by] forward or back, the rider told where it now stands. */
    private fun moveThrottle(by: Int): Boolean {
        val isMoved = lines.setThrottle(line.id, line.throttle + by, level)
        val notch = lines[line.id]?.throttle ?: 0
        when {
            isMoved && notch == 0 -> tell("throttle_stop")
            isMoved -> tell(if (notch > 0) "throttle_forward" else "throttle_back", abs(notch), THROTTLE_NOTCHES)
            lines.isHeld(line, level) -> tell(RailLines.Called.HELD.key)
        }
        return isMoved
    }

    private fun turnRound(): Boolean {
        val isTurned = lines.turnRound(line.id, level)
        val hasOneBogey = lines.bodyOf(line, level).isOnASingleBogey(line.mounting)
        if (!isTurned && !hasOneBogey) tell("cannot_turn")
        return isTurned
    }

    private fun steer(button: Int): Boolean? {
        val steering = Steering.entries.getOrNull(button) ?: return null
        lines.steer(line.id, steering)
        tell("steering_${steering.serializedName}")
        return true
    }

    private fun setOrientation(button: Int): Boolean? {
        val mode = OrientationMode.entries.getOrNull(button) ?: return null
        val isSet = lines.setOrientationMode(line.id, mode, level)
        tell(if (isSet) "orientation_${mode.serializedName}" else "car_busy")
        return isSet
    }

    private fun toggleDoorsAtDocks(): Boolean {
        val isToggled = lines.toggleDoorsAtDocks(line.id)
        val opensThem = lines[line.id]?.body?.opensDoorsAtDocks == true
        if (isToggled) tell(if (opensThem) "doors_at_docks_on" else "doors_at_docks_off")
        return isToggled
    }

    private fun workDoors(button: Int): Boolean? {
        val sides = DoorButtons.sidesOf(button).ifEmpty { return null }
        val isWorked = lines.workDoors(line.id, sides, level)
        if (!isWorked) tell("no_doors_there")
        return isWorked
    }

    private fun offerSpeedLimit(): Boolean {
        Services.NETWORK.sendToPlayer(rider, ChooseSpeedLimitPayload(line.id, line.speedLimit))
        return true
    }

    private fun offerPriority(): Boolean {
        Services.NETWORK.sendToPlayer(rider, ChoosePriorityPayload(line.id, line.priority))
        return true
    }

    private fun offerStops(): Boolean {
        val stops = lines.stopsOn(line, level)
        if (stops.isEmpty()) {
            tell("no_stops")
            return false
        }
        Services.NETWORK.sendToPlayer(rider, ChooseStopPayload(line.id, stops.map { it.name.orEmpty() }, stops.map(Stop::isReachable)))
        return true
    }

    /** A lift's button numbered [number], and nothing at all where there are fewer stops, as its button is not shown. */
    private fun pressLiftButton(number: Int): Boolean? {
        val isShown = number <= lines.stopsOn(line, level).size
        return if (isShown) goToStop(number) else null
    }

    private fun goToStop(number: Int): Boolean {
        val called = lines.sendToStop(line.id, number, level) ?: return false.also { tell("no_stop_numbered", number) }
        val isTaken = called == RailLines.Called.COMING || called == RailLines.Called.WAITING
        if (!isTaken) tell(called.key)
        return isTaken
    }

    private fun toggleHeldRigid(): Boolean {
        val couldSwing = line.panelAbilities.canSwing
        if (!couldSwing) {
            tell("does_not_swing")
            return false
        }
        val isToggled = lines.toggleHeldRigid(line.id, level)
        if (isToggled) tell(if (line.isHeldRigid) "swings_free" else "held_rigid")
        return isToggled
    }

    private fun offerCompensation(): Boolean {
        Services.NETWORK.sendToPlayer(rider, ChooseCompensationPayload(line.id, line.pace))
        return true
    }

    companion object {
        /** Sends the car on [line] to its stop [number], from a choice its [rider] made, telling them what came of it. */
        fun goToStop(rider: ServerPlayer, lines: RailLines, line: RailLine, number: Int): Boolean =
            CarCommands(rider, lines, line).goToStop(number)
    }
}

/** The stops on line [lineId] for a rider to choose among, each by name, or blank to be shown by its number. */
data class ChooseStopPayload(val lineId: Int, val stopNames: List<String>, val reachable: List<Boolean>) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<ChooseStopPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<ChooseStopPayload> = CustomPacketPayload.Type(Locomotion.id("choose_stop"))
        val STREAM_CODEC: StreamCodec<ByteBuf, ChooseStopPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ChooseStopPayload::lineId,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), ChooseStopPayload::stopNames,
            ByteBufCodecs.BOOL.apply(ByteBufCodecs.list()), ChooseStopPayload::reachable,
            ::ChooseStopPayload,
        )
    }
}

/** A rider sending their car to the stop [number] on line [lineId], chosen from the station selector. */
data class GoToStopPayload(val lineId: Int, val number: Int) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<GoToStopPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<GoToStopPayload> = CustomPacketPayload.Type(Locomotion.id("go_to_stop"))
        val STREAM_CODEC: StreamCodec<ByteBuf, GoToStopPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, GoToStopPayload::lineId,
            ByteBufCodecs.VAR_INT, GoToStopPayload::number,
            ::GoToStopPayload,
        )

        /** Only from someone riding that line's car. */
        fun handle(player: ServerPlayer, payload: GoToStopPayload) {
            val car = player.vehicle as? RailCar ?: return
            if (car.lineId != payload.lineId) return
            val lines = RailLines.of(player.level())
            val line = lines[car.lineId] ?: return
            CarCommands.goToStop(player, lines, line, payload.number)
        }
    }
}

/** The priority of the car on line [lineId], for a rider to change. */
data class ChoosePriorityPayload(val lineId: Int, val priority: Priority) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<ChoosePriorityPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<ChoosePriorityPayload> = CustomPacketPayload.Type(Locomotion.id("choose_priority"))
        val STREAM_CODEC: StreamCodec<ByteBuf, ChoosePriorityPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ChoosePriorityPayload::lineId,
            Priority.STREAM_CODEC, ChoosePriorityPayload::priority,
            ::ChoosePriorityPayload,
        )
    }
}

/** A rider setting the priority of the car on line [lineId], chosen from the priority control. */
data class SetPriorityPayload(val lineId: Int, val priority: Priority) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetPriorityPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetPriorityPayload> = CustomPacketPayload.Type(Locomotion.id("set_priority"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetPriorityPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetPriorityPayload::lineId,
            Priority.STREAM_CODEC, SetPriorityPayload::priority,
            ::SetPriorityPayload,
        )

        /** Only from someone in that line's car, seated or standing. */
        fun handle(player: ServerPlayer, payload: SetPriorityPayload) {
            val car = player.vehicle as? RailCar ?: MovingCarCollision.carAboard(player) ?: return
            if (car.lineId != payload.lineId) return
            val lines = RailLines.of(player.level())
            if (!lines.setPriority(payload.lineId, payload.priority)) return
            val set = lines[payload.lineId]?.priority ?: return
            player.sendOverlayMessage(CallButtonBlock.message("priority_set", PriorityNames.of(set.yieldsTo), set.number))
        }
    }
}

/** How rough the rides of the car on line [lineId] are, for a rider to change. */
data class ChooseCompensationPayload(val lineId: Int, val pace: Pace) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<ChooseCompensationPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<ChooseCompensationPayload> = CustomPacketPayload.Type(Locomotion.id("choose_compensation"))
        val STREAM_CODEC: StreamCodec<ByteBuf, ChooseCompensationPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ChooseCompensationPayload::lineId,
            Pace.STREAM_CODEC, ChooseCompensationPayload::pace,
            ::ChooseCompensationPayload,
        )
    }
}

/** A rider setting how rough the rides of the car on line [lineId] are, from the compensation control. */
data class SetCompensationPayload(val lineId: Int, val pace: Pace) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetCompensationPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetCompensationPayload> = CustomPacketPayload.Type(Locomotion.id("set_compensation"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetCompensationPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetCompensationPayload::lineId,
            Pace.STREAM_CODEC, SetCompensationPayload::pace,
            ::SetCompensationPayload,
        )

        /** Only from someone in that line's car, seated or standing. */
        fun handle(player: ServerPlayer, payload: SetCompensationPayload) {
            val car = player.vehicle as? RailCar ?: MovingCarCollision.carAboard(player) ?: return
            if (car.lineId != payload.lineId) return
            if (!RailLines.of(player.level()).setPace(payload.lineId, payload.pace)) return
            player.sendOverlayMessage(CallButtonBlock.message("compensation_set", CompensationNames.of(payload.pace)))
        }
    }
}

/** How rough a pace is, in words for a player, by fifths from perfectly smooth to rough. */
object CompensationNames {
    private val BANDS = listOf("perfectly_smooth", "smooth", "steady", "lively", "rough")

    fun of(pace: Pace): Component {
        val band = (pace.compensation * BANDS.size).toInt().coerceAtMost(BANDS.size - 1)
        return Component.translatable("compensation.${Locomotion.MOD_ID}.${BANDS[band]}")
    }
}

/** The speed limit of the car on line [lineId], or none, for a rider to change. */
data class ChooseSpeedLimitPayload(val lineId: Int, val limit: SpeedLimit?) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<ChooseSpeedLimitPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<ChooseSpeedLimitPayload> = CustomPacketPayload.Type(Locomotion.id("choose_speed_limit"))
        val STREAM_CODEC: StreamCodec<ByteBuf, ChooseSpeedLimitPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ChooseSpeedLimitPayload::lineId,
            SpeedLimit.OPTIONAL_STREAM_CODEC, { Optional.ofNullable(it.limit) },
            { lineId, limit -> ChooseSpeedLimitPayload(lineId, limit.orElse(null)) },
        )
    }
}

/** A rider setting the speed limit of the car on line [lineId], or taking it off, from the speed limit control. */
data class SetSpeedLimitPayload(val lineId: Int, val limit: SpeedLimit?) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetSpeedLimitPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetSpeedLimitPayload> = CustomPacketPayload.Type(Locomotion.id("set_speed_limit"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetSpeedLimitPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetSpeedLimitPayload::lineId,
            SpeedLimit.OPTIONAL_STREAM_CODEC, { Optional.ofNullable(it.limit) },
            { lineId, limit -> SetSpeedLimitPayload(lineId, limit.orElse(null)) },
        )

        /** Only from someone in that line's car, seated or standing. */
        fun handle(player: ServerPlayer, payload: SetSpeedLimitPayload) {
            val car = player.vehicle as? RailCar ?: MovingCarCollision.carAboard(player) ?: return
            if (car.lineId != payload.lineId) return
            if (!RailLines.of(player.level()).setSpeedLimit(payload.lineId, payload.limit)) return
            val told = payload.limit?.let { CallButtonBlock.message("speed_limit_set", SpeedLimitNames.of(it)) } ?: CallButtonBlock.message("speed_limit_none")
            player.sendOverlayMessage(told)
        }
    }
}

/** How a speed limit is written for a player: in blocks a second, a half shown only where there is one. */
object SpeedLimitNames {
    fun of(limit: SpeedLimit): String {
        val isWhole = limit.halfBlocksPerSecond % 2 == 0
        return if (isWhole) (limit.halfBlocksPerSecond / 2).toString() else limit.blocksPerSecond.toString()
    }
}

/** What each category of priority is called. */
object PriorityNames {
    fun of(yieldsTo: YieldsTo): Component = Component.translatable("priority.${Locomotion.MOD_ID}.${yieldsTo.serializedName}")
}

/** Opens the editor of the panel in [cell] of the car on line [lineId], showing what it carries now and offering what applies to the car. */
data class EditCarPanelPayload(val lineId: Int, val cell: BlockPos, val layout: PanelLayout, val abilities: PanelAbilities) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<EditCarPanelPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<EditCarPanelPayload> = CustomPacketPayload.Type(Locomotion.id("edit_car_panel"))
        val STREAM_CODEC: StreamCodec<ByteBuf, EditCarPanelPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, EditCarPanelPayload::lineId,
            BlockPos.STREAM_CODEC, EditCarPanelPayload::cell,
            ByteBufCodecs.fromCodec(PanelLayout.CODEC), EditCarPanelPayload::layout,
            PanelAbilities.STREAM_CODEC, EditCarPanelPayload::abilities,
            ::EditCarPanelPayload,
        )
    }
}

/** A player setting what the panel in [cell] of the car on line [lineId] carries, from its editor. */
data class SetCarPanelPayload(val lineId: Int, val cell: BlockPos, val layout: PanelLayout) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<SetCarPanelPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<SetCarPanelPayload> = CustomPacketPayload.Type(Locomotion.id("set_car_panel"))
        val STREAM_CODEC: StreamCodec<ByteBuf, SetCarPanelPayload> = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SetCarPanelPayload::lineId,
            BlockPos.STREAM_CODEC, SetCarPanelPayload::cell,
            ByteBufCodecs.fromCodec(PanelLayout.CODEC), SetCarPanelPayload::layout,
            ::SetCarPanelPayload,
        )

        /** How near the car a player must be to set its panel, in blocks. */
        private const val NEAR_ENOUGH = 8.0

        /** Only from someone near that line's car. */
        fun handle(player: ServerPlayer, payload: SetCarPanelPayload) {
            val level = player.level()
            val lines = RailLines.of(level)
            val line = lines[payload.lineId] ?: return
            val carIsAt = line.poseAt(level.gameTime.toDouble()).placeFromFloor()
            val isNearEnough = carIsAt.distanceToSqr(player.position()) < NEAR_ENOUGH * NEAR_ENOUGH
            if (isNearEnough) lines.setPanel(line.id, payload.cell, payload.layout)
        }
    }
}
