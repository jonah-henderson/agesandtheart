package co.voik.agesandtheart.locomotion

import net.minecraft.world.level.ChunkPos
import co.voik.agesandtheart.locomotion.body.StandingCar
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.locomotion.body.BodyCushion
import co.voik.agesandtheart.locomotion.body.BodyPanel
import co.voik.agesandtheart.locomotion.body.CarBodies
import co.voik.agesandtheart.locomotion.body.PlatformPlates
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarsTakenApart
import co.voik.agesandtheart.locomotion.body.CarDoors
import co.voik.agesandtheart.locomotion.body.CarsAsBlocks
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.body.SavedTogether
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.StandingCars
import co.voik.agesandtheart.locomotion.panel.CarPanels
import co.voik.agesandtheart.locomotion.panel.ControlsFollow
import co.voik.agesandtheart.locomotion.panel.LinePanel
import co.voik.agesandtheart.locomotion.panel.PanelAbilities
import co.voik.agesandtheart.locomotion.panel.PanelFacing
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.ride.BogeyWheels
import co.voik.agesandtheart.locomotion.ride.CarOnTrack
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.ride.SpeedLimit
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.ClearAhead
import co.voik.agesandtheart.locomotion.ride.Lock
import co.voik.agesandtheart.locomotion.ride.LockAlong
import co.voik.agesandtheart.locomotion.ride.OrientationMode
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.ride.WheelStance
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.DoorSide
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Legs
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.Routes
import co.voik.agesandtheart.locomotion.track.Steering
import co.voik.agesandtheart.locomotion.track.SpanBetween
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TurnAcross
import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import java.util.Optional
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.UUIDUtil
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.game.ClientboundHurtAnimationPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.level.TicketType
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import net.minecraft.world.phys.Vec3

/**
 * One stretch of a line with no transfer in it: the anchors of [route], laid as [track], and the car mounted on it as
 * [mounting], facing the way [besideFacing] says where that holds it beside the track; and the [turn] it makes crossing
 * between this leg and the one before it, if any.
 */
data class Leg(val route: List<BlockPos>, val track: Track, val mounting: Mounting, val besideFacing: Direction? = null, val turn: TurnAcross? = null) {
    companion object {
        val CODEC: Codec<Leg> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.listOf().fieldOf("route").forGetter(Leg::route),
                Track.CODEC.fieldOf("track").forGetter(Leg::track),
                Mounting.CODEC.fieldOf("mounting").forGetter(Leg::mounting),
                Direction.CODEC.optionalFieldOf("beside_facing").forGetter { Optional.ofNullable(it.besideFacing) },
                TurnAcross.CODEC.optionalFieldOf("turn").forGetter { Optional.ofNullable(it.turn) },
            ).apply(instance) { route, track, mounting, facing, turn -> Leg(route, track, mounting, facing.orElse(null), turn.orElse(null)) }
        }
    }
}

/**
 * How a car was mounted on the track through [route], facing as [besideFacing] says where held beside it: kept from each
 * leg it has run on, for a later journey onto that track across a transfer to be mounted the same way.
 */
/** Where a car turned round as it stood at [dock]: [at] blocks along leg [leg]. */
data class TurnedAtDock(val dock: BlockPos, val leg: Int, val at: Double) {
    companion object {
        val CODEC: Codec<TurnedAtDock> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("dock").forGetter(TurnedAtDock::dock),
                Codec.INT.fieldOf("leg").forGetter(TurnedAtDock::leg),
                Codec.DOUBLE.fieldOf("at").forGetter(TurnedAtDock::at),
            ).apply(instance, ::TurnedAtDock)
        }
    }
}

data class KnownMounting(val route: List<BlockPos>, val mounting: Mounting, val besideFacing: Direction? = null) {
    companion object {
        fun of(leg: Leg) = KnownMounting(leg.route, leg.mounting, leg.besideFacing)

        /** How the first of [lines] known to ride the span [link] rides it. */
        fun on(link: Link, lines: List<RailLine>): KnownMounting? = lines.firstNotNullOfOrNull { line ->
            line.knownMountings.firstOrNull { it.mounting.gauge == link.gauge && link.from.anchor in it.route && link.to.anchor in it.route }
        }

        val CODEC: Codec<KnownMounting> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.listOf().fieldOf("route").forGetter(KnownMounting::route),
                Mounting.CODEC.fieldOf("mounting").forGetter(KnownMounting::mounting),
                Direction.CODEC.optionalFieldOf("beside_facing").forGetter { Optional.ofNullable(it.besideFacing) },
            ).apply(instance) { route, mounting, facing -> KnownMounting(route, mounting, facing.orElse(null)) }
        }
    }
}

/** Where a car is bound for: [at] blocks along leg [leg]. */
data class Bound(val leg: Int, val at: Double) {
    companion object {
        val CODEC: Codec<Bound> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("leg").forGetter(Bound::leg),
                Codec.DOUBLE.fieldOf("at").forGetter(Bound::at),
            ).apply(instance, ::Bound)
        }
    }
}

/**
 * Where a car waits to go, its way being booked by another car: on to [carryingOnTo] on the legs it has, braked there on
 * its way; to the dock at [dock]; or where it has neither, on the way it faces, or backwards where [isBackwards]. It sets
 * off by itself once its way is clear.
 */
data class Waiting(val dock: BlockPos? = null, val isBackwards: Boolean = false, val carryingOnTo: Bound? = null) {
    companion object {
        val CODEC: Codec<Waiting> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.optionalFieldOf("dock").forGetter { Optional.ofNullable(it.dock) },
                Codec.BOOL.optionalFieldOf("backwards", false).forGetter(Waiting::isBackwards),
                Bound.CODEC.optionalFieldOf("carrying_on_to").forGetter { Optional.ofNullable(it.carryingOnTo) },
            ).apply(instance) { dock, isBackwards, carryingOnTo -> Waiting(dock.orElse(null), isBackwards, carryingOnTo.orElse(null)) }
        }
    }
}

/** A stop on the track a car is on: the dock at [dock], called [name] where it was given one, and whether the car can reach it. */
data class Stop(val dock: BlockPos, val name: String?, val isReachable: Boolean = true) {

    /** What it is called: its name, or stop [number], counted from one. */
    fun called(number: Int): Component = name?.let(Component::literal) ?: CallButtonBlock.message("stop_number", number)
}

/**
 * The body numbered [id] a line's car is built of; how it is held by each way it is mounted, there being bogeys for it;
 * what each of its panels carries; and whether it was made at a dock on track running up.
 */
data class LineBody(
    val id: Int,
    val holdings: List<Holding>,
    val panels: List<LinePanel>,
    val changed: Map<BlockPos, BlockState> = emptyMap(),
    val opensDoorsAtDocks: Boolean = true,
    val wasMadeOnAShaft: Boolean = false,
) {
    companion object {
        private val CHANGED_CODEC: Codec<Map<BlockPos, BlockState>> = ChangedBlock.CODEC.listOf().xmap(
            { changed -> changed.associate { it.cell to it.state } },
            { changed -> changed.map { (cell, state) -> ChangedBlock(cell, state) } },
        )

        val CODEC: Codec<LineBody> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("id").forGetter(LineBody::id),
                Holding.CODEC.listOf().fieldOf("holdings").forGetter(LineBody::holdings),
                LinePanel.CODEC.listOf().optionalFieldOf("panels", emptyList()).forGetter(LineBody::panels),
                CHANGED_CODEC.optionalFieldOf("changed", emptyMap()).forGetter(LineBody::changed),
                Codec.BOOL.optionalFieldOf("opens_doors_at_docks", true).forGetter(LineBody::opensDoorsAtDocks),
                Codec.BOOL.optionalFieldOf("made_on_a_shaft", false).forGetter(LineBody::wasMadeOnAShaft),
            ).apply(instance, ::LineBody)
        }
    }
}

/** The doors in [cells] of a car, to be opened or shut at game time [at]. */
private class DoorsDue(val cells: Set<BlockPos>, val opens: Boolean, val at: Long)

/** A block of a car's body changed on board in transit, as a door opened by hand: its [cell] and the [state] it is now. */
data class ChangedBlock(val cell: BlockPos, val state: BlockState) {
    companion object {
        val CODEC: Codec<ChangedBlock> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("cell").forGetter(ChangedBlock::cell),
                SavedBlocks.STATE_OR_AIR.fieldOf("state").forGetter(ChangedBlock::state),
            ).apply(instance, ::ChangedBlock)
        }
    }
}

/** Which of its car's seats [rider] took. */
data class TakenSeat(val rider: UUID, val seat: Int) {
    companion object {
        val CODEC: Codec<TakenSeat> = RecordCodecBuilder.create { instance ->
            instance.group(
                UUIDUtil.CODEC.fieldOf("rider").forGetter(TakenSeat::rider),
                Codec.INT.fieldOf("seat").forGetter(TakenSeat::seat),
            ).apply(instance, ::TakenSeat)
        }
    }
}

/** A car crossing the transfer from the leg it is on to leg [toLeg], begun at [departed]. */
data class Crossing(val toLeg: Int, val departed: Long) {
    companion object {
        val CODEC: Codec<Crossing> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("to_leg").forGetter(Crossing::toLeg),
                Codec.LONG.fieldOf("departed").forGetter(Crossing::departed),
            ).apply(instance, ::Crossing)
        }
    }
}

/**
 * A car and the legs of track its journey runs on, laid again for each journey from where it stands, joined end to end by
 * transfers and each run the way it goes; the leg it is on, where it is bound beyond it and any transfer it is crossing;
 * the pace it is run at and the most it may go; which way it steers at a switch when nothing routes it; what it gives way to; and the players
 * sitting in it, whether or not they are here.
 */
/** How many notches a throttle has each way of stop. */
const val THROTTLE_NOTCHES = 4

data class RailLine(
    val id: Int,
    val legs: List<Leg>,
    val pace: Pace,
    val car: CarState = CarState(),
    val onLeg: Int = 0,
    val bound: Bound? = null,
    val crossing: Crossing? = null,
    val lockAlong: LockAlong = LockAlong.NONE,
    val seated: List<UUID> = emptyList(),
    val isHeldRigid: Boolean = false,
    val body: LineBody? = null,
    val takenSeats: List<TakenSeat> = emptyList(),
    val steering: Steering = Steering.STRAIGHT,
    val knownMountings: List<KnownMounting> = legs.map(KnownMounting::of),
    val waiting: Waiting? = null,
    val departedFrom: BlockPos? = null,
    val priority: Priority = Priority.USUAL,
    val orientationMode: OrientationMode = OrientationMode.AUTO,
    val turnedAtDock: TurnedAtDock? = null,
    val speedLimit: SpeedLimit? = null,
    val throttle: Int = 0,
    val isTurnKnobTurned: Boolean = false,
    val throttleLever: LeverMotion? = null,
    val steeringLever: LeverMotion? = null,
) {
    val leg: Leg get() = legs[onLeg]

    /** Where its throttle lever stands at [time], in notches forward of stop. */
    fun throttleLeverAt(time: Double): Double = LeverMotion.positionOf(Lever.THROTTLE, throttle, throttleLever, time)

    /** Where its steering lever stands at [time], from left to right as [Steering] numbers them. */
    fun steeringLeverAt(time: Double): Double = LeverMotion.positionOf(Lever.STEERING, steering.ordinal, steeringLever, time)

    /**
     * How far round its panel's turning knob stands at [time], from nothing to half a turn: turned each time its car is turned
     * round, and kept however the track it is laid along afterwards runs.
     */
    fun turnKnobAt(time: Double): Double {
        val turning = car.turningDoneAt(time)
        return if (isTurnKnobTurned) turning else 1 - turning
    }

    /**
     * The most its car may go on the journeys it sets off on, in blocks a tick: the throttle's notch, a share of its speed
     * limit or else of its pace's top speed; or the speed limit where the throttle is at stop.
     */
    val journeySpeedLimit: Double?
        get() {
            val limit = speedLimit?.blocksPerTick
            if (throttle == 0) return limit
            return (limit ?: pace.topSpeed) * abs(throttle) / THROTTLE_NOTCHES
        }
    val route: List<BlockPos> get() = leg.route
    val track: Track get() = leg.track
    val mounting: Mounting get() = leg.mounting
    val panelAbilities: PanelAbilities get() = body?.holdings?.takeIf { it.isNotEmpty() }?.let { holdings -> PanelAbilities(canSwing = holdings.any { it.mounting.swings }) } ?: abilitiesOf(legs)

    /** How the car is held by [mounting]: as its body is, or as the debug car is where its body has no bogey for it. */
    fun holdingFor(mounting: Mounting): Holding = body?.holdings?.firstOrNull { it.mounting == mounting } ?: Holding.of(mounting)

    /** The seat [rider] took, if they took one. */
    fun seatOf(rider: UUID): Int? = takenSeats.firstOrNull { it.rider == rider }?.seat

    /** What the panel in [cell] of its body carries; blank where it has none there. */
    fun panelAt(cell: BlockPos): PanelLayout = body?.panels?.firstOrNull { it.cell == cell }?.layout ?: PanelLayout.BLANK

    /** Which way the controls of [layout] point at [time], on a panel of its car whose user looks along [look], in the world. */
    fun facingOf(layout: PanelLayout, look: Vec3, time: Double): PanelFacing {
        if (layout.follows == ControlsFollow.CAR) return PanelFacing.AS_THE_CAR
        val onward = track.towardAt(car.distanceAt(track, time)).scale(if (car.facesOnward) 1.0 else -1.0)
        return PanelFacing.of(look, poseAt(time), onward)
    }

    /** [facingOf] the panel [panel] of its body. */
    fun facingOf(panel: BodyPanel, time: Double): PanelFacing =
        facingOf(panelAt(panel.cell), poseAt(time).turned(panel.stance.facing.opposite.unitVec3), time)

    /** How it was last mounted on the track through [run]: as one of its legs is, or as it is known to have been. */
    fun mountingKnownFor(run: Chain): KnownMounting? =
        legs.firstOrNull { run.sharesASpanWith(it.route) }?.let(KnownMounting::of) ?: knownMountings.firstOrNull { run.sharesASpanWith(it.route) }

    /** It laid along [laid], knowing how it is mounted on each as well as what else it knew. */
    fun laidAlong(laid: List<Leg>): RailLine {
        val learned = laid.map(KnownMounting::of)
        fun isRelearned(known: KnownMounting) = laid.any { Chain(known.route, it.mounting.gauge).sharesASpanWith(it.route) }
        val kept = (learned + knownMountings.filterNot(::isRelearned)).take(MOST_MOUNTINGS_KNOWN)
        return copy(legs = laid, knownMountings = kept)
    }

    /** Every way it is mounted, along its legs. */
    val mountings: List<Mounting> get() = legs.map(Leg::mounting).distinct()

    /** Whether [anchor] is on any of its legs. */
    fun runsThrough(anchor: BlockPos): Boolean = legs.any { anchor in it.route }

    /** Whether the car is standing still, crossing nothing and bound nowhere. */
    fun isAtRest(time: Double): Boolean = crossing == null && bound == null && car.isAtRest(track, time)

    fun poseAt(time: Double): CarPose {
        val crossing = crossing ?: return poseOnTrackAt(time)
        val from = poseOnTrackAt(time)
        val to = arrivedAcross(crossing).poseAt(time)
        if (turnIn(crossing) != null) return turningAcross(crossing, from, to, time)
        val moving = movedAcross(crossing, from, to, time)
        return if (isTurningOnATurntable(crossing)) CarPose.pivotedBetween(from, to, moving) else CarPose.between(from, to, moving)
    }

    /** The turn its car makes in [crossing], which the later of the two legs it joins says. */
    private fun turnIn(crossing: Crossing): TurnAcross? = legs[maxOf(crossing.toLeg, onLeg)].turn

    /** Whether the car turns in [crossing] on the leg it leaves, before it slides, rather than on the one it reaches. */
    private fun turnsBeforeItSlides(turn: TurnAcross, crossing: Crossing): Boolean = turn.isOnTheLegBefore == (crossing.toLeg > onLeg)

    /** The two poses the car slides between in [crossing], which it turns before or after, from [from] to [to]. */
    private fun slideIn(turn: TurnAcross, crossing: Crossing, from: CarPose, to: CarPose): Pair<CarPose, CarPose> =
        if (turnsBeforeItSlides(turn, crossing)) CarPose.turnedAs(from, to.turned) to to else from to CarPose.turnedAs(to, from.turned)

    private fun turningAcross(crossing: Crossing, from: CarPose, to: CarPose, time: Double): CarPose {
        val turn = turnIn(crossing) ?: return from
        val (setsOff, arrives) = slideIn(turn, crossing, from, to)
        val moved = time - crossing.departed - CROSSING_PAUSE
        val slidingTicks = slidingTicksBetween(setsOff, arrives)
        val turningTicks = turningTicksBetween(from, to)
        fun partOf(ticks: Double, after: Double) = if (ticks > 0.0) ((moved - after) / ticks).coerceIn(0.0, 1.0) else 1.0
        if (turnsBeforeItSlides(turn, crossing)) {
            val isStillTurning = moved < turningTicks
            return if (isStillTurning) CarPose.pivotedBetween(from, setsOff, partOf(turningTicks, after = 0.0))
            else CarPose.between(setsOff, arrives, partOf(slidingTicks, after = turningTicks))
        }
        val isStillSliding = moved < slidingTicks
        return if (isStillSliding) CarPose.between(setsOff, arrives, partOf(slidingTicks, after = 0.0))
        else CarPose.pivotedBetween(arrives, to, partOf(turningTicks, after = slidingTicks))
    }

    /** This line with everything under way in it begun [ticks] sooner. */
    fun begunSooner(ticks: Long): RailLine = copy(
        car = car.copy(journey = car.journey?.begunSooner(ticks), turnedAt = car.turnedAt?.minus(ticks)),
        crossing = crossing?.let { it.copy(departed = it.departed - ticks) },
        throttleLever = throttleLever?.let { it.copy(startedAt = it.startedAt - ticks) },
        steeringLever = steeringLever?.let { it.copy(startedAt = it.startedAt - ticks) },
    )

    /** How far through [crossing]'s move the car is at [time], from nothing to the whole of it, the stop at each end aside. */
    fun crossedAt(crossing: Crossing, time: Double): Double {
        val from = poseOnTrackAt(time)
        return movedAcross(crossing, from, arrivedAcross(crossing).poseAt(time), time)
    }

    private fun movedAcross(crossing: Crossing, from: CarPose, to: CarPose, time: Double): Double =
        ((time - crossing.departed - CROSSING_PAUSE) / movingTicksAcross(crossing, from, to)).coerceIn(0.0, 1.0)

    /** Whether [crossing] is a turn on a turntable, from one leg onto the next at the same anchor, rather than a transfer. */
    fun isTurningOnATurntable(crossing: Crossing): Boolean {
        val reached = legs[crossing.toLeg]
        val isOnward = crossing.toLeg > onLeg
        return if (isOnward) leg.route.last() == reached.route.first() else leg.route.first() == reached.route.last()
    }

    /** Where the car is on the leg it is on, kept turned as it was locked where its orientation is locked there. */
    private fun poseOnTrackAt(time: Double): CarPose {
        val onTrack = CarPose.of(track, holdingFor(mounting), car, time, isHeldRigid, leg.besideFacing)
        return lockNow(time)?.applyTo(onTrack, car, time) ?: onTrack
    }

    /**
     * How the wheels of the bogeys the car rides on at [time], built of [body] and standing as [pose], stand under their plates,
     * by cell. While it crosses to another leg they go from how they stood on the one to how they will on the other.
     */
    fun wheelsAt(body: CarBody, pose: CarPose, time: Double): Map<BlockPos, WheelStance> {
        val crossing = crossing ?: return BogeyWheels.of(body, track, holdingFor(mounting), car.distanceAt(track, time), pose, leg.besideFacing)
        val arrived = arrivedAcross(crossing)
        val leaving = copy(crossing = null).wheelsAt(body, poseOnTrackAt(time), time)
        val reaching = arrived.wheelsAt(body, arrived.poseAt(time), time)
        val crossed = crossedAt(crossing, time)
        return (leaving.keys + reaching.keys).associateWith { cell ->
            (leaving[cell] ?: WheelStance.AS_BUILT).toward(reaching[cell] ?: WheelStance.AS_BUILT, crossed)
        }
    }

    /** The car's orientation lock where it is at [time], if it is locked. */
    fun lockNow(time: Double): Lock? = lockAlong.lockAt(car.distanceAt(track, time))

    /** How long crossing [crossing] takes, in ticks, a stop at each end included. */
    fun ticksToCross(crossing: Crossing, time: Double): Double {
        val from = poseOnTrackAt(time)
        val to = arrivedAcross(crossing).poseAt(time)
        return CROSSING_PAUSE * 2 + movingTicksAcross(crossing, from, to)
    }

    /** Whether its car faces onward along leg [legIndex] once it is there, having turned at the transfers between as each leg says. */
    fun facesOnwardOn(legIndex: Int): Boolean {
        val crossed = legs.subList(minOf(onLeg, legIndex) + 1, maxOf(onLeg, legIndex) + 1)
        val timesTurnedRound = crossed.count { it.turn?.facesTheOtherWay == true }
        return if (timesTurnedRound % 2 == 0) car.facesOnward else !car.facesOnward
    }

    /**
     * This line with its car across [crossing], standing at the end of the leg it reached: locked as it was, or, where it
     * turned as it crossed, upright as that leg holds it.
     */
    fun arrivedAcross(crossing: Crossing): RailLine {
        val reached = legs[crossing.toLeg]
        val isOnward = crossing.toLeg > onLeg
        val hasTurned = turnIn(crossing) != null
        val arrived = CarState(facesOnward = facesOnwardOn(crossing.toLeg), standingAt = if (isOnward) 0.0 else reached.track.length)
        val lockAtTheEnd = lockAlong.lockAt(car.journey?.to ?: car.standingAt)
        fun heldThere() = CarPose.of(reached.track, holdingFor(reached.mounting), arrived, 0.0, isHeldRigid = true, besideFacing = reached.besideFacing)
        val lock = if (lockAtTheEnd != null && hasTurned) Lock.upright(heldThere(), arrived.facesOnward) else lockAtTheEnd
        return copy(onLeg = crossing.toLeg, crossing = null, car = arrived, lockAlong = LockAlong(lock))
    }

    /** How long the car moves for in [crossing], in ticks: as long as it slides, and before or after that as long as it turns. */
    private fun movingTicksAcross(crossing: Crossing, from: CarPose, to: CarPose): Double {
        val turn = turnIn(crossing) ?: return slidingTicksBetween(from, to)
        val (setsOff, arrives) = slideIn(turn, crossing, from, to)
        return slidingTicksBetween(setsOff, arrives) + turningTicksBetween(from, to)
    }

    private fun slidingTicksBetween(from: CarPose, to: CarPose): Double =
        maxOf(CROSSING_TAKES_AT_LEAST, from.placeFromFloor().distanceTo(to.placeFromFloor()) / CROSSING_SPEED)

    private fun turningTicksBetween(from: CarPose, to: CarPose): Double = from.turnTo(to) / PI * CarState.TURN_TICKS

    companion object {
        /** How long a car waits at each end of a transfer, in ticks; how fast it crosses, in blocks a tick; and how long that takes at least. */
        const val CROSSING_PAUSE = 10.0
        private const val CROSSING_SPEED = 0.08
        private const val CROSSING_TAKES_AT_LEAST = 20.0

        fun abilitiesOf(legs: List<Leg>) = PanelAbilities(canSwing = legs.any { it.mounting.swings })

        private const val MOST_MOUNTINGS_KNOWN = 64

        /** The one leg a line saved before transfers ran on, read and never written. */
        private val LEG_BEFORE_TRANSFERS: MapCodec<Optional<Leg>> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                BlockPos.CODEC.listOf().optionalFieldOf("route", emptyList()).forGetter { emptyList() },
                Track.CODEC.optionalFieldOf("track").forGetter { Optional.empty() },
                Mounting.CODEC.optionalFieldOf("mounting").forGetter { Optional.empty() },
                Mounting.BEFORE_GAUGES.optionalFieldOf("style").forGetter { Optional.empty() },
            ).apply(instance) { route, track, mounting, style ->
                track.map { laid -> Leg(route, laid, mounting.or { style }.orElse(Mounting(Gauge.ONE_RAIL, Hold.HANGING))) }
            }
        }

        val CODEC: Codec<RailLine> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.INT.fieldOf("id").forGetter(RailLine::id),
                Leg.CODEC.listOf().optionalFieldOf("legs", emptyList()).forGetter(RailLine::legs),
                LEG_BEFORE_TRANSFERS.forGetter { Optional.empty() },
                HowItRuns.MAP_CODEC.forGetter {
                    HowItRuns(it.steering, it.priority, it.orientationMode, Optional.ofNullable(it.speedLimit), it.throttle, Optional.ofNullable(it.throttleLever), Optional.ofNullable(it.steeringLever))
                },
                KnownMounting.CODEC.listOf().optionalFieldOf("known_mountings", emptyList()).forGetter(RailLine::knownMountings),
                Pace.CODEC.fieldOf("pace").forGetter(RailLine::pace),
                CarState.CODEC.fieldOf("car").forGetter(RailLine::car),
                Codec.INT.optionalFieldOf("on_leg", 0).forGetter(RailLine::onLeg),
                Bound.CODEC.optionalFieldOf("bound").forGetter { Optional.ofNullable(it.bound) },
                Crossing.CODEC.optionalFieldOf("crossing").forGetter { Optional.ofNullable(it.crossing) },
                LockAlong.MAP_CODEC.forGetter(RailLine::lockAlong),
                UUIDUtil.CODEC.listOf().optionalFieldOf("seated", emptyList()).forGetter(RailLine::seated),
                Codec.BOOL.optionalFieldOf("held_rigid", false).forGetter(RailLine::isHeldRigid),
                LineBody.CODEC.optionalFieldOf("body").forGetter { Optional.ofNullable(it.body) },
                TakenSeat.CODEC.listOf().optionalFieldOf("taken_seats", emptyList()).forGetter(RailLine::takenSeats),
                WhereItGoes.MAP_CODEC.forGetter { WhereItGoes(it.waiting, it.departedFrom, it.turnedAtDock, it.isTurnKnobTurned) },
            ).apply(instance) { id, legs, legBeforeTransfers, runs, known, pace, car, onLeg, bound, crossing, lockAlong, seated, isHeldRigid, body, takenSeats, goes ->
                val allLegs = legs.ifEmpty { legBeforeTransfers.map { listOf(it) }.orElse(emptyList()) }
                RailLine(
                    id, allLegs, pace, car, onLeg.coerceIn(0, maxOf(allLegs.lastIndex, 0)),
                    bound.orElse(null), crossing.orElse(null), lockAlong, seated, isHeldRigid,
                    body.orElse(null), takenSeats, runs.steering, known.ifEmpty { allLegs.map(KnownMounting::of) }, goes.waiting, goes.departedFrom,
                    runs.priority, runs.orientationMode, goes.turnedAtDock, runs.speedLimit.orElse(null), runs.throttle,
                    goes.isTurnKnobTurned, runs.throttleLever.orElse(null), runs.steeringLever.orElse(null),
                )
            }
        }
    }
}

/**
 * How a line's car runs where nothing routes it: which way it steers, what it gives way to, and how its orientation is
 * set. Saved as [WhereItGoes] is.
 */
private data class HowItRuns(
    val steering: Steering,
    val priority: Priority,
    val orientationMode: OrientationMode,
    val speedLimit: Optional<SpeedLimit>,
    val throttle: Int,
    val throttleLever: Optional<LeverMotion>,
    val steeringLever: Optional<LeverMotion>,
) {
    companion object {
        val MAP_CODEC: MapCodec<HowItRuns> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                Steering.CODEC.optionalFieldOf("steering", Steering.STRAIGHT).forGetter(HowItRuns::steering),
                Priority.MAP_CODEC.forGetter(HowItRuns::priority),
                OrientationMode.CODEC.optionalFieldOf("orientation", OrientationMode.AUTO).forGetter(HowItRuns::orientationMode),
                SpeedLimit.CODEC.optionalFieldOf("speed_limit").forGetter(HowItRuns::speedLimit),
                Codec.intRange(-THROTTLE_NOTCHES, THROTTLE_NOTCHES).optionalFieldOf("throttle", 0).forGetter(HowItRuns::throttle),
                LeverMotion.CODEC.optionalFieldOf("throttle_lever").forGetter(HowItRuns::throttleLever),
                LeverMotion.CODEC.optionalFieldOf("steering_lever").forGetter(HowItRuns::steeringLever),
            ).apply(instance, ::HowItRuns)
        }
    }
}

/**
 * What a line keeps of where its car goes: what it waits to do, the dock it last left, where it turned round at a dock, and
 * whether its turning knob stands turned. Saved as one, as a record holds at most sixteen fields, each under its own name
 * beside the line's others.
 */
private data class WhereItGoes(val waiting: Waiting?, val departedFrom: BlockPos?, val turnedAtDock: TurnedAtDock?, val isTurnKnobTurned: Boolean) {
    companion object {
        val MAP_CODEC: MapCodec<WhereItGoes> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                Waiting.CODEC.optionalFieldOf("waiting").forGetter { Optional.ofNullable(it.waiting) },
                BlockPos.CODEC.optionalFieldOf("departed_from").forGetter { Optional.ofNullable(it.departedFrom) },
                TurnedAtDock.CODEC.optionalFieldOf("turned_at_dock").forGetter { Optional.ofNullable(it.turnedAtDock) },
                Codec.BOOL.optionalFieldOf("turn_knob_turned", false).forGetter(WhereItGoes::isTurnKnobTurned),
            ).apply(instance) { waiting, departedFrom, turned, isTurnKnobTurned ->
                WhereItGoes(waiting.orElse(null), departedFrom.orElse(null), turned.orElse(null), isTurnKnobTurned)
            }
        }
    }
}

/**
 * Every line in a level, saved with it. A line is the whole truth of its car: a [RailCar] is only its body, stood where the
 * line says it is while that place is loaded, so a car crosses ground nobody is near and arrives on time.
 */
class RailLines private constructor(saved: List<RailLine>, private val savedAt: Long? = null) : SavedData() {
    private val byId: MutableMap<Int, RailLine> = saved.associateByTo(LinkedHashMap(), RailLine::id)
    private val bodies = mutableMapOf<Int, RailCar>()
    private val whatCarsCarry = WhatCarsCarry()

    /** What each car carries as priority weighs it, worked out at most once a tick: by line, and the tick it was worked out. */
    private val carriedThisTick = HashMap<Int, Carried>()
    private var carriedAt = -1L

    /** The order cars began to wait in, by line, for equals to go in turn; and the next to be handed out. */
    private val waitedSince = HashMap<Int, Long>()
    private var nextToWait = 0L

    /** The level these lines are in, once it has asked for them. */
    private var levelServed: ServerLevel? = null

    private val savedTogether = SavedTogether()

    /** The lines whose cars have been seen standing as blocks since the level opened. */
    private val seenStanding = mutableSetOf<Int>()

    /** The lines whose cars have come to rest at a dock, as blocks or as they are, and not set off since. */
    private val arrivedAtDocks = mutableSetOf<Int>()

    /** Doors to be opened or shut in a moment, by line: at once, clients would never see them as they were, nor see them move. */
    private val doorsDue = mutableMapOf<Int, DoorsDue>()

    /** Whether waiting cars are being tried, so a send among them does not try them again first. */
    private var isTryingTheWaiting = false

    /** Which lines' plans share which track, for the checks before setting off. */
    private val planIndex = PlanIndex()

    /** The track each car at rest stands on, for routes round it. */
    private val standingBodies = HashMap<Int, StandingBody>()

    /** Each car whose journey blocks have cut short, until it has come to rest and the players near are told. */
    private val cutShort = HashMap<Int, CutShort>()

    /** What was last told of a car cut short on its way to a dock, by that dock. */
    private val cutShortOnTheWayTo = HashMap<BlockPos, ToldCutShort>()

    /** A car's journey ended short of where it was bound: [why], as a message's key, and the [dock] it was bound for, if one. */
    private class CutShort(val why: String, val dock: BlockPos?)

    /** [why] a car was cut short, as the players near it were told at tick [at]. */
    private class ToldCutShort(val why: Component, val at: Long)

    /** The way ahead each moving car last found clear of blocks. */
    private val clearAhead = HashMap<Int, ClearAhead>()

    /** Each line's plan, kept while the line and the network stand as they are. */
    private val linePlans = HashMap<Int, LinePlan>()

    /** What planning has cost here, for `/locomotion plans`. */
    val planCosts = PlanCosts()

    /** Cars kept running for `/locomotion stress`, if any. */
    var stressTraffic: StressTraffic? = null

    /** The docks a car stands at, as last looked: what a comparator reading a dock reads. */
    private var docksStoodAt: Set<BlockPos> = emptySet()

    /** Who has logged out of a car and not been seated again: everyone, as a level opens. */
    private val away: MutableSet<UUID> = saved.flatMapTo(mutableSetOf(), RailLine::seated)

    /** The revision bodies were last looked after at. */
    private var bodiesKeptAt = -1

    /** Raised by every change clients have to hear of. */
    var revision = 0
        private set

    val all: List<RailLine> get() = byId.values.toList()

    operator fun get(id: Int): RailLine? = byId[id]

    /**
     * A car built of [body] put on [legs], mounted on each as [mountings] says and facing as [besideFacings] says where held
     * beside it, standing [along] on from [anchor] on the leg it started from and facing onward where [facesOnward], its panels carrying what
     * [layouts] says of each.
     */
    fun place(
        legs: Legs,
        network: TrackNetwork,
        mountings: List<Mounting>,
        anchor: BlockPos,
        pace: Pace,
        body: CarBody,
        level: ServerLevel,
        along: Double = 0.0,
        layouts: Map<BlockPos, PanelLayout> = emptyMap(),
        besideFacings: List<Direction?> = emptyList(),
        facesOnward: Boolean = true,
        isMadeOnAShaft: Boolean = false,
    ): RailLine? {
        val laid = legs.chains.zip(mountings).mapIndexed { index, (chain, mounting) ->
            Leg(chain.anchors, network.trackOf(chain), mounting, besideFacings.getOrNull(index))
        }
        val startedOn = laid.getOrNull(legs.startedFrom) ?: return null
        val standingAt = startedOn.track.distanceToPoint(startedOn.route.indexOf(anchor).takeIf { it >= 0 } ?: return null) + along
        val line = RailLine(
            id = (byId.keys.maxOrNull() ?: 0) + 1,
            legs = laid,
            pace = pace,
            car = CarState(facesOnward = facesOnward, standingAt = standingAt),
            onLeg = legs.startedFrom,
            body = kept(body, level, RailLine.abilitiesOf(laid).withBody(body), layouts).copy(wasMadeOnAShaft = isMadeOnAShaft),
        )
        keep(line)
        return line
    }

    /**
     * [body] kept with the level's bodies, as a line holds it, each of its panels carrying what [layouts] says, or else the
     * first layout, as far as [abilities] let it.
     */
    private fun kept(body: CarBody, level: ServerLevel, abilities: PanelAbilities, layouts: Map<BlockPos, PanelLayout> = emptyMap()): LineBody {
        fun layoutOf(cell: BlockPos) = layouts[cell]?.takeIf { it != PanelLayout.BLANK } ?: CarPanels.FIRST_LAYOUT
        val panels = body.panels.map { LinePanel(it.cell, layoutOf(it.cell).tidied(abilities)) }
        return LineBody(CarBodies.of(level).add(body), body.holdings, panels)
    }

    /** What [line]'s car can do, for the controls its panels may carry. */
    fun abilitiesOf(line: RailLine, level: ServerLevel): PanelAbilities = line.panelAbilities.withBody(bodyOf(line, level))

    /** The body the car on [line] is built of, as changed on board: the debug car's until it is given one. */
    fun bodyOf(line: RailLine, level: ServerLevel): CarBody =
        line.body?.let { kept -> CarBodies.of(level)[kept.id]?.withChanged(kept.changed) } ?: CarBody.debug(line.mountings)

    /** Whether [place] is within [reach] blocks of any part of [line]'s car, or in it. */
    fun isWithin(reach: Double, place: Vec3, line: RailLine, level: ServerLevel): Boolean {
        val inTheCar = line.poseAt(level.gameTime.toDouble()).fromFloorOf(place)
        return bodyOf(line, level).bounds.distanceToSqr(inTheCar) < reach * reach
    }

    /** The car on [line] as it rides the leg it is on, for its room. */
    private fun onTrack(line: RailLine, level: ServerLevel) = CarOnTrack(bodyOf(line, level), line.holdingFor(line.mounting), line.leg.besideFacing, line.car.facesOnward)

    /**
     * Gives every car without a body the debug car's, as it does one still built as the debug car was before it had seats; and
     * lets go of every body no car is built of.
     */
    private fun keepBodies(level: ServerLevel) {
        fun isAnOldDebugCar(body: CarBody, line: RailLine) =
            body.seats.isEmpty() && body.cushions.isEmpty() && body.blocks.keys == CarBody.debug(line.mountings).blocks.keys
        fun needsABody(line: RailLine) = line.body?.let { CarBodies.of(level)[it.id] }?.let { !isAnOldDebugCar(it, line) } != true
        for (line in all.filter(::needsABody)) {
            val debugBody = CarBody.debug(line.mountings)
            keep(line.copy(body = kept(debugBody, level, line.panelAbilities.withBody(debugBody))))
        }
        CarBodies.of(level).keepOnly(all.mapNotNullTo(mutableSetOf()) { it.body?.id })
    }

    /**
     * Moves every car to follow [network] as it now is. A car whose way runs through none of [anchorsChanged] carries on; so
     * does one whose track is laid as it was; any other is stood at the anchor it was nearest, on the track through it now, facing as it did; and one whose track under it is gone, an anchor
     * or a span it stands on, breaks down into its blocks where it is, or where it stands as blocks away from any dock, is
     * left as them.
     */
    fun followTrack(network: TrackNetwork, level: ServerLevel, anchorsChanged: Set<BlockPos>) {
        val time = level.gameTime.toDouble()
        val toSeat = mutableListOf<Pair<Int, Map<ServerPlayer, BodyCushion>>>()
        fun runsThroughAChange(line: RailLine) = line.legs.any { leg -> leg.route.any(anchorsChanged::contains) }
        for (line in all.filter(::runsThroughAChange)) {
            val standing = StandingCars.of(level)[line.id]
            val hasLostItsTrack = hasLostTheTrackUnderIt(line, network, time)
            if (standing == null && hasLostItsTrack) {
                breakDown(line, level)
                byId.remove(line.id)
                continue
            }
            if (hasLostItsTrack && !stoodAtADock(line, level)) {
                StandingCars.of(level).forget(line.id)
                byId.remove(line.id)
                continue
            }
            val followed = followed(line, network, time)
            val stillStands = followed != null && Squared.of(followed.poseAt(time), bodyOf(line, level)) == standing?.squared
            val mustBeTakenUp = standing != null && followed !== line && !stillStands
            val found = if (mustBeTakenUp && followed != null) departing(line, level)?.found else null
            when {
                found != null && followed != null -> {
                    toSeat += line.id to CarsAsBlocks.takeUp(found, level)
                    StandingCars.of(level).forget(line.id)
                    byId[line.id] = followed.copy(body = keptOnLeaving(followed, found, level))
                }
                mustBeTakenUp || followed == null -> {
                    StandingCars.of(level).forget(line.id)
                    byId.remove(line.id)
                }
                else -> byId[line.id] = followed
            }
        }
        changed()
        for ((id, riders) in toSeat) seatOnTheCar(id, riders, level)
    }

    /** Whether an anchor or a span of track the car on [line] stands on at [time] is no longer in [network]. */
    private fun hasLostTheTrackUnderIt(line: RailLine, network: TrackNetwork, time: Double): Boolean {
        val here = line.car.distanceAt(line.track, time)
        val route = line.route
        fun distanceOf(index: Int) = line.track.distanceToPoint(index)
        fun isUnderIt(index: Int): Boolean {
            val isPastItsStart = distanceOf(index) - UNDER_IT_WITHIN <= here
            val isBeforeItsEnd = here <= distanceOf(index + 1) + UNDER_IT_WITHIN
            return isPastItsStart && isBeforeItsEnd
        }
        fun isStillLaid(from: BlockPos, to: BlockPos): Boolean {
            val areAnchored = from in network.anchors && to in network.anchors
            return areAnchored && network.linksAt(from).any { it.touches(to) && it.gauge == line.leg.mounting.gauge }
        }
        return (0..<route.lastIndex).filter(::isUnderIt).any { !isStillLaid(route[it], route[it + 1]) }
    }

    /** Whether every leg of [line] is laid in [network] as it was, and the transfers and turntables between them are there. */
    private fun isLaidAsItWas(line: RailLine, network: TrackNetwork): Boolean {
        fun isLaid(leg: Leg): Boolean {
            val gauge = leg.mounting.gauge
            val areLinked = leg.route.all { it in network.anchors } &&
                leg.route.zipWithNext().all { (from, to) -> network.linksAt(from).any { it.touches(to) && it.gauge == gauge } }
            return areLinked && network.trackOf(Chain(leg.route, gauge)).points == leg.track.points
        }
        fun isJoinedTo(before: Leg, after: Leg): Boolean {
            val end = before.route.last()
            val isTurnedOnATurntable = end == after.route.first() && network.isATurntable(end)
            return isTurnedOnATurntable || network.transferAt(end)?.anchorAcrossFrom(end) == after.route.first()
        }
        return line.legs.all(::isLaid) && line.legs.zipWithNext().all { (before, after) -> isJoinedTo(before, after) }
    }

    /** The car on [line] broken down where it is: its blocks dropped as broken, what they held with them, and its cushions. */
    private fun breakDown(line: RailLine, level: ServerLevel) {
        val pose = line.poseAt(level.gameTime.toDouble())
        CarsAsBlocks.breakDown(bodyOf(line, level), pose, level)
    }

    /**
     * [line] as [network] now lays it: itself where every leg is laid as it was and the transfers between them are there;
     * otherwise its car stood at the anchor it was nearest, on the track through it now with no transfer, as far off it as it
     * was, its next journey to find its way on from there.
     */
    private fun followed(line: RailLine, network: TrackNetwork, time: Double): RailLine? {
        if (isLaidAsItWas(line, network)) return line
        val here = line.car.distanceAt(line.track, time)
        val byNearness = line.route.indices.sortedBy { abs(line.track.distanceToPoint(it) - here) }
        val gauge = line.mounting.gauge
        fun spanFromATurntable(index: Int): Chain? {
            val next = line.route.getOrNull(index + 1) ?: line.route.getOrNull(index - 1) ?: return null
            val isStillLaid = network.linksAt(line.route[index]).any { it.touches(next) && it.gauge == gauge }
            return if (isStillLaid) Chain(listOf(line.route[index], next), gauge).orientedLike(line.route) else null
        }
        fun chainThrough(index: Int): Chain? {
            if (network.isATurntable(line.route[index])) return spanFromATurntable(index)
            val legs = network.legsThrough(line.route[index], gauge, line.route) ?: return null
            return legs.chains[legs.startedFrom]
        }
        val isEveryAnchorATurntable = line.route.all(network::isATurntable)
        fun mayStandBy(index: Int) = (isEveryAnchorATurntable || !network.isATurntable(line.route[index])) && chainThrough(index) != null
        val nearestIndex = byNearness.firstOrNull(::mayStandBy) ?: return null
        val nearest = line.route[nearestIndex]
        val offTheAnchor = here - line.track.distanceToPoint(nearestIndex)
        val chain = chainThrough(nearestIndex) ?: return null
        val known = line.mountingKnownFor(chain)
        val startedOn = Leg(chain.anchors, network.trackOf(chain), known?.mounting ?: line.mounting, known?.besideFacing ?: line.leg.besideFacing)
        val anchorAt = startedOn.track.distanceToPoint(startedOn.route.indexOf(nearest))
        val runsTheSameWay = startedOn.track.towardAt(anchorAt).dot(line.track.towardAt(here)) >= 0
        val standingAt = (anchorAt + if (runsTheSameWay) offTheAnchor else -offTheAnchor).coerceIn(0.0, startedOn.track.length)
        val facing = line.track.towardAt(here).scale(if (line.car.facesOnward) 1.0 else -1.0)
        val facesOnward = startedOn.track.towardAt(standingAt).dot(facing) >= 0
        return line.laidAlong(listOf(startedOn)).copy(
            onLeg = 0,
            bound = null,
            crossing = null,
            car = CarState(facesOnward = facesOnward, standingAt = standingAt),
        )
    }

    fun remove(id: Int): Boolean {
        waitedSince.remove(id)
        val isGone = byId.remove(id) != null
        if (isGone) changed()
        return isGone
    }

    /**
     * Sends the car on line [id] the way it faces, or backwards where [isBackwards], to the next dock or turntable or the end of its
     * track, steering at each switch as it is set to and across any transfer on the way, as far as it has room; false where it
     * is busy, has no track that way, or something is already in its way. Where another car has booked its way, it waits
     * to go.
     */
    fun send(id: Int, level: ServerLevel, isBackwards: Boolean = false): Boolean {
        letTheHigherGoFirst(id, level)
        val line = byId[id] ?: return false
        val time = level.gameTime
        if (!line.isAtRest(time.toDouble()) || isHeld(line, level)) return false
        val isStoppedByABend = isStoppedByABend(line, level, isBackwards)
        val routed = goingOnward(line, level, isBackwards)
        if (routed == null) {
            if (isStoppedByABend) tellNear(line, level, CANNOT_BEND_KEY)
            return false
        }
        if (isBookedByAnother(routed, level) || !hasItsCushionsLoaded(line, level)) return waitToGo(line, Waiting(isBackwards = isBackwards))
        val departure = departing(routed, level) ?: return false
        val headed = headedFor(routed, level, departure)
        if (!isUnderWay(headed, line)) return false
        if (isStoppedByABend) cutShort.putIfAbsent(id, CutShort(CANNOT_BEND_KEY, dock = null))
        setOff(departure, headed, level)
        return true
    }

    /**
     * Brakes the car on line [id] to a halt, as sharply as its pace stops, at the nearest place it stands square to the world
     * where there is one, and stops it going on any further; one crossing a transfer waits at the far end, and one waiting to
     * go on waits no more. False where it is not moving or waiting.
     */
    fun stop(id: Int, level: ServerLevel): Boolean = halt(id, level, isToStay = true)

    /** Halts the car on line [id] as [stop] does; where it is not [isToStay], wherever it comes to rest. */
    private fun halt(id: Int, level: ServerLevel, isToStay: Boolean): Boolean {
        val line = byId[id] ?: return false
        cutShort.remove(id)
        if (line.crossing != null) {
            keep(line.copy(bound = null, waiting = null, throttle = 0))
            return true
        }
        val isStoppingAlready = line.isAtRest(level.gameTime.toDouble()) || line.car.journey?.brakingFrom != null
        if (line.waiting != null && isStoppingAlready) {
            val freed = line.copy(waiting = null, throttle = 0)
            keep(if (isToStay) comingToRestSquare(freed, level) else freed)
            return true
        }
        val stopped = line.car.stopped(level.gameTime, line.track, line.pace) ?: return false
        val going = line.copy(bound = null, waiting = null, throttle = 0)
        val halted = if (isToStay) comingToRestSquare(going, level) else going.copy(car = stopped)
        keep(halted)
        brakeThoseBehind(halted, level)
        return true
    }

    /**
     * [line], bound nowhere, with its car coming to rest square to the world: braking to the nearest such place on its way, or
     * settling onto one from rest or a crawl; or braking to a halt as it can where there is none.
     */
    private fun comingToRestSquare(line: RailLine, level: ServerLevel): RailLine {
        val time = level.gameTime
        val stopAt = line.car.stoppingPlace(time, line.track, line.pace) ?: return settled(line, level)
        val here = line.car.distanceAt(line.track, time.toDouble())
        val to = line.car.journey?.to ?: return line
        val speed = line.car.speedAt(line.track, time.toDouble())
        fun isOnItsWay(at: Double) = if (to >= here) at > here && at <= to + SAME_PLACE else at < here && at >= to - SAME_PLACE
        fun isSoonReached(at: Double) = 2 * abs(at - here) <= speed * line.pace.stopTicks * LONGEST_STOP
        val square = RestingPlaces.squareNear(line, bodyOf(line, level), stopAt, level).firstOrNull { isOnItsWay(it) && isSoonReached(it) }
        if (square != null) return line.copy(car = line.car.stoppedShort(time, line.track, line.pace, square))
        val isAtACrawl = abs(stopAt - here) < HALF_A_BLOCK
        val maySettle = isAtACrawl && RestingPlaces.squareNear(line, bodyOf(line, level), here, level).isNotEmpty()
        if (maySettle) return settled(line.copy(car = line.car.stoppedShort(time, line.track, line.pace, here)), level)
        return line.copy(car = line.car.stoppedShort(time, line.track, line.pace, stopAt))
    }

    /**
     * [line] with its car, at rest, easing onto the nearest place it stands square to the world, where it has room
     * and would meet no other car; as it is where it stands square already, or there is no such place.
     */
    private fun settled(line: RailLine, level: ServerLevel): RailLine {
        val time = level.gameTime
        if (StandingCars.of(level)[line.id] != null || !line.isAtRest(time.toDouble())) return line
        val here = line.car.distanceAt(line.track, time.toDouble())
        val places = RestingPlaces.squareNear(line, bodyOf(line, level), here, level)
        val isSquareAlready = places.any { abs(it - here) < SAME_RUN }
        if (isSquareAlready) return line
        fun hasRoom(at: Double) = CarRoom.firstBlocked(line.track, onTrack(line, level), level, here, at, level::isLoaded, line.lockAlong) == null
        return places.filter(::hasRoom)
            .map { line.copy(car = line.car.settlingTo(time, line.track, line.pace, it)) }
            .firstOrNull { !meetsAnother(it, level) } ?: line
    }

    /** Whether [line]'s car, going as it now does, would meet any other. */
    private fun meetsAnother(line: RailLine, level: ServerLevel): Boolean {
        val plan = planOf(line, level)
        return othersThatMayClash(line.id, plan, level).any { plan.bodiesMeet(planOf(it, level)) }
    }

    /**
     * Every dock on the track the car on [line] is on, in the lasting order [Routes.reachedInOrder] gives: its stops, numbered
     * from one, each saying whether the car can reach it, having the bogeys to be held all the way there.
     */
    fun stopsOn(line: RailLine, level: ServerLevel): List<Stop> {
        val network = Tracks.of(level).network
        val from = line.route.firstOrNull() ?: return emptyList()
        val here = line.car.distanceAt(line.track, level.gameTime.toDouble())
        val reachable = LineRoutes.reachable(line, network, bodyOf(line, level), here)
        return network.stopsInOrderFrom(from)
            .map { Stop(it, network.nameOf(it), isReachable = it in reachable) }
    }

    /**
     * The car on [line] going on the way it faces, or backwards where [isBackwards], with nowhere to go: to the first dock or
     * turntable it reaches, not one it stands at, steering at each switch as it is set to, or else the end of its track;
     * bound for where it would rest there, held at the pivot on a turntable. Null where it has no way on.
     */
    private fun goingOnward(line: RailLine, level: ServerLevel, isBackwards: Boolean): RailLine? {
        val network = Tracks.of(level).network
        val time = level.gameTime.toDouble()
        val here = line.car.distanceAt(line.track, time)
        val body = bodyOf(line, level)
        val setting = LineRoutes.facingSetting(line, network, here, isBackwards) ?: return null
        val standingAt = stopsUnder(line, body, here, level)
        fun isStop(anchor: BlockPos) = isAStop(anchor, network) && anchor !in standingAt
        val rider = LineRoutes.riderOf(body)
        val runs = Routes.onward(network, setting, line.steering, rider, ::isStop)
        val routed = LineRoutes.goingBy(line, runs, network, here, rider) ?: return null
        val lastLeg = routed.legs.lastIndex
        val reached = runs.last().chain.anchors.last()
        val end = LineRoutes.boundAt(routed, reached)?.takeIf { isStop(reached) } ?: Bound(lastLeg, routed.legs[lastLeg].track.length)
        val stop = if (network.isATurntable(reached)) end else restingPlaceAt(routed, end, level, isOnward = true)
        val isThereAlready = stop.leg == routed.onLeg && abs(routed.car.distanceAt(routed.track, time) - stop.at) < AT_A_DOCK
        return if (isThereAlready) null else routed.copy(bound = stop)
    }

    private fun isAStop(anchor: BlockPos, network: TrackNetwork): Boolean = network.isADock(anchor) || network.isATurntable(anchor)

    /** The anchors the car on [line], built of [body], stands over [here], which are no stops for it as it goes on. */
    private fun stopsUnder(line: RailLine, body: CarBody, here: Double, level: ServerLevel): Set<BlockPos> {
        val spanned = RestingPlaces.endsAlongTheTrack(line, body, line.onLeg, here)
        fun isUnderIt(index: Int) = line.track.distanceToPoint(index) in (spanned.start - PAST_A_STOP)..(spanned.endInclusive + PAST_A_STOP)
        return line.route.indices.filter(::isUnderIt).map(line.route::get).toSet() + listOfNotNull(dockStoodAt(line, level))
    }

    /** Whether the car on [line], going on as [goingOnward] says, goes only as far as a bend it has too many bogeys to take. */
    private fun isStoppedByABend(line: RailLine, level: ServerLevel, isBackwards: Boolean): Boolean {
        val body = bodyOf(line, level)
        if (!body.hasTooManyBogeysToBend(line.mounting)) return false
        val network = Tracks.of(level).network
        val here = line.car.distanceAt(line.track, level.gameTime.toDouble())
        val setting = LineRoutes.facingSetting(line, network, here, isBackwards) ?: return false
        val standingAt = stopsUnder(line, body, here, level)
        fun isStop(anchor: BlockPos) = isAStop(anchor, network) && anchor !in standingAt
        val runs = Routes.onward(network, setting, line.steering, LineRoutes.riderOf(body), ::isStop)
        val asIfItCouldBend = Routes.onward(network, setting, line.steering, LineRoutes.riderOf(body, whateverItsBogeys = true), ::isStop)
        return runs.sumOf { it.chain.anchors.size } < asIfItCouldBend.sumOf { it.chain.anchors.size }
    }

    /** Why no car reaches [dock] along track that one of [lines] is on: a bend one has too many bogeys to take, or a bogey wanting. */
    private fun whyNoneReaches(dock: BlockPos, lines: Collection<RailLine>, level: ServerLevel): Called {
        val network = Tracks.of(level).network
        val time = level.gameTime.toDouble()
        fun isKeptByABend(line: RailLine) = LineRoutes.isKeptByABendFrom(dock, line, network, bodyOf(line, level), line.car.distanceAt(line.track, time))
        return if (lines.any(::isKeptByABend)) Called.CANNOT_BEND else Called.CANNOT_REACH
    }

    /** How a call to [dock] went, and what its caller is told of it, by key; nothing where the call button shows it. */
    enum class Called(val key: String?) {
        COMING(null),
        THERE_ALREADY(null),
        BUSY("car_busy"),
        BLOCKED("car_blocked"),
        WAITING("car_waiting"),
        HELD(HELD_KEY),
        CANNOT_LEAVE("car_cannot_leave"),
        CANNOT_REACH("car_cannot_reach"),
        CANNOT_BEND(CANNOT_BEND_KEY),
        NO_CAR("no_car"),
    }

    /**
     * Sends the car that can reach [dock] there, by the shortest way, across any transfer on the way and as far as it has
     * room. A car on track that reaches the dock but without the bogeys to be held all the way there cannot come.
     */
    fun callTo(dock: BlockPos, level: ServerLevel): Called {
        val network = Tracks.of(level).network
        val time = level.gameTime.toDouble()
        val routes = all.mapNotNull { line -> routedTo(line, dock, network, level, time) }
        fun lengthOf(route: RailLine) = route.legs.sumOf { it.track.length }
        fun isFree(route: RailLine) = route.isAtRest(time) && route.waiting == null
        val routed = routes.filter(::isFree).minByOrNull(::lengthOf) ?: routes.minByOrNull(::lengthOf)
            ?: return if (lineReaching(dock, level) != null) whyNoneReaches(dock, all, level) else Called.NO_CAR
        letTheHigherGoFirst(routed.id, level)
        return sendTo(routed, dock, level)
    }

    /** Sends the car on line [id] to [dock] by the shortest way it can ride there. */
    fun sendToDock(id: Int, dock: BlockPos, level: ServerLevel): Called {
        letTheHigherGoFirst(id, level)
        val line = byId[id] ?: return Called.NO_CAR
        val routed = routedTo(line, dock, Tracks.of(level).network, level, level.gameTime.toDouble()) ?: return whyNoneReaches(dock, listOf(line), level)
        return sendTo(routed, dock, level)
    }

    /** Sends the car on line [id] to its stop [number], counted from one, as [stopsOn] numbers them; null where it has no such stop. */
    fun sendToStop(id: Int, number: Int, level: ServerLevel): Called? {
        letTheHigherGoFirst(id, level)
        val line = byId[id] ?: return Called.NO_CAR
        val stop = stopsOn(line, level).getOrNull(number - 1) ?: return null
        val routed = routedTo(line, stop.dock, Tracks.of(level).network, level, level.gameTime.toDouble()) ?: return whyNoneReaches(stop.dock, listOf(line), level)
        return sendTo(routed, stop.dock, level)
    }

    /**
     * [line] laid to go to [anchor] by the shortest way its car can ride from where it stands round every other car at rest;
     * where there is none, by the shortest way through them. Null where none reaches it.
     */
    private fun routedTo(line: RailLine, anchor: BlockPos, network: TrackNetwork, level: ServerLevel, time: Double): RailLine? =
        routedToNearest(line, network, level, time) { it == anchor }?.first

    /** [line] laid as [routedTo] lays it, to the nearest anchor that [isGoal]; with that anchor. */
    private fun routedToNearest(
        line: RailLine,
        network: TrackNetwork,
        level: ServerLevel,
        time: Double,
        avoiding: Set<SpanBetween> = emptySet(),
        mayGoThrough: Boolean = true,
        isGoal: (BlockPos) -> Boolean,
    ): Pair<RailLine, BlockPos>? {
        val here = line.car.distanceAt(line.track, time)
        val standing = all.filter { it.id != line.id && it.isAtRest(time) }.flatMap { standingBodyOf(it, network, level, time) }
        return LineRoutes.toNearest(line, network, bodyOf(line, level), here, standing, avoiding, mayGoThrough, isGoal)
    }

    /** The track the car on [line], at rest, stands on: kept while the line and the network are as they were. */
    private fun standingBodyOf(line: RailLine, network: TrackNetwork, level: ServerLevel, time: Double): List<BookedStretch> {
        val kept = standingBodies[line.id]?.takeIf { it.line === line && it.network === network }
        if (kept != null) return kept.stretches
        val stretches = linePlanOf(line, level, mayBeKept = true).bodyAt(time).stretches
        standingBodies[line.id] = StandingBody(line, network, stretches)
        return stretches
    }

    private class StandingBody(val line: RailLine, val network: TrackNetwork, val stretches: List<BookedStretch>)

    /**
     * Sends the car on [line], laid to go to [dock], there, to rest as [RestingPlaces] has it, where its way is clear or the
     * cars on it can wait at holding docks on their own ways to let it past; or else by another way round the cars whose ways
     * its own clashes with; or else, where [mayMakeWay], to wait at a holding dock nearer [dock]. Otherwise it waits where it
     * is, where [mayMakeWay] those at rest in its way first asked to make way.
     */
    private fun sendTo(line: RailLine, dock: BlockPos, level: ServerLevel, mayMakeWay: Boolean = true): Called {
        val time = level.gameTime.toDouble()
        if (!line.isAtRest(time)) return Called.BUSY
        val at = LineRoutes.boundAt(line, dock) ?: return Called.NO_CAR
        val stop = restingPlaceAt(line, at, level, isOnward = true)
        val isThereAlready = at.leg == line.onLeg && standsAsItStops(line, line.car.distanceAt(line.track, time), at, level)
        if (isThereAlready) return Called.THERE_ALREADY
        if (isHeld(line, level)) return Called.HELD
        val inTheWay = inTheWayOf(line.copy(bound = stop), level)
        val cleared = if (inTheWay.lines.isEmpty()) Clearance(inTheWay.going) else clearanceFor(line, dock, inTheWay, level, mayMakeWay)
        if (cleared == null) {
            if (mayMakeWay) askToMakeWay(inTheWay, level)
            waitToGo(line, Waiting(dock = dock))
            return Called.WAITING
        }
        if (!hasItsCushionsLoaded(line, level)) {
            waitToGo(line, Waiting(dock = dock))
            return Called.COMING
        }
        val departure = departing(cleared.going, level) ?: return Called.CANNOT_LEAVE
        val headed = headedFor(cleared.going, level, departure)
        if (!isUnderWay(headed, line)) return Called.BLOCKED
        setOff(departure, headed, level)
        holdTheOthers(cleared, level)
        return Called.COMING
    }

    /** The line whose car is on track that reaches [anchor], across spans and transfers, if any. */
    fun lineReaching(anchor: BlockPos, level: ServerLevel): RailLine? {
        val reached = Routes.reachedInOrder(Tracks.of(level).network, anchor).toSet()
        return all.firstOrNull { line -> line.route.any { it in reached } }
    }

    /** Where the car on [line] comes to rest at [stop], as [RestingPlaces.at] has it, arriving onward along the line where [isOnward]. */
    private fun restingPlaceAt(line: RailLine, stop: Bound, level: ServerLevel, isOnward: Boolean): Bound {
        val body = bodyOf(line, level)
        val leg = line.legs.getOrNull(stop.leg)
        val dock = leg?.takeIf { body.stopPlates.isNotEmpty() }?.route?.withIndex()
            ?.firstOrNull { (index, _) -> abs(leg.track.distanceToPoint(index) - stop.at) < AT_A_DOCK }?.value
        return RestingPlaces.at(line, body, stop, isOnward, level, dock?.let { PlatformPlates.of(level).at(it, level) }.orEmpty())
    }

    /** Whether the car on [line] stands [here] on the leg of [dock], which is at [dock], as it does coming there from one way or the other. */
    private fun standsAsItStops(line: RailLine, here: Double, dock: Bound, level: ServerLevel): Boolean =
        listOf(true, false).any { abs(restingPlaceAt(line, dock, level, isOnward = it).at - here) < AT_A_DOCK }

    /**
     * A car about to leave: [line] as it leaves, built of [body]; and, where it stood as blocks, what was found of it to take
     * up, which is out of its own way.
     */
    private class Departure(val line: RailLine, val body: CarBody, val found: CarsAsBlocks.Found?) {
        val onTrack: CarOnTrack
            get() = CarOnTrack(body, body.holdingFor(line.mounting) ?: Holding.of(line.mounting), line.leg.besideFacing, line.car.facesOnward)
    }

    /**
     * Whether the cushions of [line]'s car are loaded where it stands as blocks, so it does not leave without them: entities
     * are loaded a while after the chunk they are in, which is asked for here where nobody is near.
     */
    private fun hasItsCushionsLoaded(line: RailLine, level: ServerLevel): Boolean {
        val standing = StandingCars.of(level)[line.id] ?: return true
        val box = standing.squared.worldBoxOf(bodyOf(line, level).box.inflatedBy(1))
        val corners = ChunkPos.containing(BlockPos(box.minX(), 0, box.minZ())) to ChunkPos.containing(BlockPos(box.maxX(), 0, box.maxZ()))
        val notLoaded = ChunkPos.rangeClosed(corners.first, corners.second).toList().filterNot { level.areEntitiesLoaded(it.pack()) }
        notLoaded.forEach { level.chunkSource.addTicketWithRadius(TicketType.PORTAL, it, 0) }
        return notLoaded.isEmpty()
    }

    /** The car on [line] ready to leave, found again where it stands as blocks; null, and the players near told why, where it cannot be. */
    private fun departing(line: RailLine, level: ServerLevel): Departure? {
        val before = bodyOf(line, level)
        val standing = StandingCars.of(level)[line.id] ?: return Departure(line, before, null)
        val refusal = when (val finding = CarsAsBlocks.find(standing, before, level)) {
            is CarsAsBlocks.Refused -> finding
            is CarsAsBlocks.Found -> refusalOf(line, before, finding.body) ?: return shutOnLeaving(line, finding, level).let { Departure(line, it.body, it) }
        }
        if (refusal.reason == NO_BOGEY_LEFT) {
            tellNear(line, level, "no_longer_a_car")
            StandingCars.of(level).forget(line.id)
            remove(line.id)
            return null
        }
        tellNear(line, level, "cannot_leave.${refusal.reason}", *refusal.about)
        return null
    }

    /**
     * Why the car on [line], built of [before], may not leave built of [after]: wanting a bogey for the track it stands on, or
     * held somewhere else by that track, which would move it. Track further on it lacks a bogey for, it goes only as far as.
     */
    private fun refusalOf(line: RailLine, before: CarBody, after: CarBody): CarsAsBlocks.Refused? {
        if (after.holdingFor(line.mounting) == null) return CarsAsBlocks.Refused("no_bogey_for", gauge = line.mounting.gauge)
        fun heldAt(body: CarBody) = body.holdingFor(line.mounting)?.let { body.floorMiddle.subtract(it.floor) }
        val wasHeldAt = heldAt(before)
        val isHeldAt = heldAt(after)
        val hasMoved = wasHeldAt != null && isHeldAt != null && wasHeldAt.distanceToSqr(isHeldAt) > SAME_PLACE
        return if (hasMoved) CarsAsBlocks.Refused("bogeys_moved") else null
    }

    private fun tellNear(line: RailLine, level: ServerLevel, key: String, vararg about: Any) {
        val message = CallButtonBlock.message(key, *about)
        playersNear(line.poseAt(level.gameTime.toDouble()).placeFromFloor(), level).forEach { it.sendOverlayMessage(message) }
    }

    /** The players near enough to [place] to be told of what a car there does. */
    private fun playersNear(place: Vec3, level: ServerLevel): List<ServerPlayer> =
        level.players().filter { it.position().distanceToSqr(place) < TOLD_WITHIN * TOLD_WITHIN }

    /**
     * Sets [headed] off, built as [departure] found it: taken up out of the world first where it stood as blocks. Each
     * turntable on its way is left lying as the car leaves it, which it swings to meet the car and turns with it to reach.
     */
    private fun setOff(departure: Departure, leaving: RailLine, level: ServerLevel) {
        val headed = leaving.copy(departedFrom = dockItLeaves(departure.line, level) ?: leaving.departedFrom)
        planCosts.departures++
        turnDecksFor(headed, level)
        val found = departure.found
        if (found == null) {
            val toShut = doorsShutOnLeaving(departure.line, departure.body, level)
            if (toShut.isNotEmpty()) doorsDue[headed.id] = DoorsDue(toShut, opens = false, level.gameTime + DOORS_SHUT_AFTER)
            keep(headed.copy(waiting = null))
            return
        }
        val riders = CarsAsBlocks.takeUp(found, level)
        savedTogether.carChanged(found.blocks)
        StandingCars.of(level).forget(headed.id)
        keep(headed.copy(body = keptOnLeaving(headed, found, level), waiting = null))
        seatOnTheCar(headed.id, riders, level)
    }

    /**
     * Each moving car whose body would next tick take up track another's does, where they are clear now, halted where it
     * is: a fallback for whatever planning missed, with a knock heard and felt by those aboard. A car crossing a transfer
     * cannot halt, so only the other does.
     */
    private fun haltWhereCarsWouldTouch(level: ServerLevel) {
        val now = level.gameTime.toDouble()
        val moving = all.filter { !it.isAtRest(now) }
        if (moving.isEmpty()) return
        val began = System.nanoTime()
        val plans = all.associate { it.id to linePlanOf(it, level, mayBeKept = true) }
        val bodiesNow = plans.mapValues { (_, plan) -> plan.bodyAt(now) }
        val bodiesNext = plans.mapValues { (_, plan) -> plan.bodyAt(now + 1) }
        val touched = mutableSetOf<Int>()
        val knocked = mutableSetOf<Pair<Int, Int>>()
        val near = CarsNear(bodiesNext)
        for (line in moving) {
            for (otherId in near.of(line.id)) {
                val other = byId[otherId] ?: continue
                val pair = minOf(line.id, other.id) to maxOf(line.id, other.id)
                if (other.id == line.id || pair in knocked) continue
                val touchNext = bodiesNext.getValue(line.id).clashesWith(bodiesNext.getValue(other.id))
                val touchNow = bodiesNow.getValue(line.id).clashesWith(bodiesNow.getValue(other.id))
                if (!touchNext || touchNow) continue
                knocked += pair
                touched += line.id
                touched += other.id
                knock(line, other, level)
            }
        }
        planCosts.contactNanos += System.nanoTime() - began
        for (id in touched) {
            val line = byId[id] ?: continue
            if (line.crossing != null || line.isAtRest(now)) continue
            val here = line.car.distanceAt(line.track, now)
            brakeThoseBehind(brakedToCarryOn(line, line.car.stoppedShort(level.gameTime, line.track, line.pace, here), level), level)
        }
    }

    /** Which cars' bodies are on a span or at an anchor in common, the only ones that can touch. */
    private class CarsNear(private val bodies: Map<Int, Booking>) {
        private val onSpan = HashMap<SpanBetween, MutableList<Int>>()
        private val atAnchor = HashMap<BlockPos, MutableList<Int>>()

        init {
            for ((id, body) in bodies) {
                body.stretches.forEach { onSpan.getOrPut(it.span, ::ArrayList) += id }
                body.anchors.forEach { atAnchor.getOrPut(it, ::ArrayList) += id }
            }
        }

        fun of(id: Int): Set<Int> {
            val body = bodies[id] ?: return emptySet()
            val near = HashSet<Int>()
            body.stretches.forEach { onSpan[it.span]?.let(near::addAll) }
            body.anchors.forEach { atAnchor[it]?.let(near::addAll) }
            return near
        }
    }

    /** The knock of [line]'s car meeting [other]'s: heard where they meet, and felt by each rider aboard either as a jolt from the other. */
    private fun knock(line: RailLine, other: RailLine, level: ServerLevel) {
        val now = level.gameTime.toDouble()
        val here = line.poseAt(now).placeFromFloor()
        val there = other.poseAt(now).placeFromFloor()
        val between = here.add(there).scale(HALF)
        level.playSound(null, between.x, between.y, between.z, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, KNOCK_VOLUME, KNOCK_PITCH)
        fun jolt(riding: RailLine, from: Vec3) {
            val riders = bodies[riding.id]?.passengers?.filterIsInstance<ServerPlayer>().orEmpty()
            for (rider in riders) {
                val toward = from.subtract(rider.position())
                val yaw = Math.toDegrees(atan2(toward.z, toward.x)).toFloat() - rider.yRot
                rider.connection.send(ClientboundHurtAnimationPacket(rider.id, yaw))
            }
        }
        jolt(line, there)
        jolt(other, here)
    }

    /**
     * [line] braked to [stopped] for another car, kept, waiting to carry on to where it was going once its way is clear,
     * those near told so.
     */
    private fun brakedToCarryOn(line: RailLine, stopped: CarState, level: ServerLevel): RailLine {
        val goingTo = line.bound ?: line.car.journey?.let { Bound(line.onLeg, it.to) }
        val halted = line.copy(car = stopped, bound = null, waiting = goingTo?.let { Waiting(carryingOnTo = it) })
        keep(halted)
        return halted
    }

    /**
     * [line]'s car set off again on to [goingTo] on the legs it has, where its way is clear or the cars on it can wait at
     * holding docks on their own ways to let it past; where [mayMakeWay], those at rest in its way first asked to make way.
     * False where it can no longer go there.
     */
    private fun carriedOnTo(line: RailLine, goingTo: Bound, level: ServerLevel, mayMakeWay: Boolean = true): Boolean {
        val routed = line.copy(bound = goingTo)
        val inTheWay = inTheWayOf(routed, level)
        val yielding = if (inTheWay.lines.isEmpty()) emptyList() else clearedByYielding(inTheWay, level)
        if (yielding == null) {
            if (mayMakeWay) askToMakeWay(inTheWay, level)
            return true
        }
        if (!hasItsCushionsLoaded(line, level)) return true
        val departure = departing(routed, level) ?: return false
        val headed = headedFor(routed, level, departure)
        if (!isUnderWay(headed, line)) return false
        setOff(departure, headed, level)
        holdTheOthers(Clearance(routed, yielding), level)
        return true
    }

    /** [line]'s plan as it stands now. */
    private fun planOf(line: RailLine, level: ServerLevel): CarPlan = CarPlan(linePlanOf(line, level), level.gameTime.toDouble())

    /** How many cars are on their way, and how many wait to go. */
    fun movingAndWaiting(level: ServerLevel): Pair<Int, Int> {
        val now = level.gameTime.toDouble()
        return all.count { !it.isAtRest(now) } to all.count { it.waiting != null }
    }

    /** What holds of [line]'s plan, kept while the line is as it is kept and the network unchanged; a trial line's made afresh. */
    private fun linePlanOf(line: RailLine, level: ServerLevel, mayBeKept: Boolean = planCosts.isEfficient): LinePlan {
        val network = Tracks.of(level).network
        val known = linePlans[line.id]
        if (mayBeKept && known != null && known.line === line && known.network === network) {
            planCosts.plansKept++
            return known
        }
        planCosts.plansMade++
        val made = LinePlan(line, bodyOf(line, level), network, level.gameTime.toDouble(), planCosts)
        if (mayBeKept && byId[line.id] === line) linePlans[line.id] = made
        return made
    }

    /** A way wanted, [going], with its plan, and the other cars whose plans it clashes with. */
    private class InTheWay(val going: RailLine, val linePlan: LinePlan, val wanted: CarPlan, val lines: List<RailLine>)

    /** [routed]'s plan and every other car's it clashes with. */
    private fun inTheWayOf(routed: RailLine, level: ServerLevel): InTheWay {
        val began = System.nanoTime()
        val linePlan = linePlanOf(routed, level)
        val wanted = CarPlan(linePlan, level.gameTime.toDouble())
        val clashing = othersThatMayClash(routed.id, wanted, level).filter { other -> wanted.clashesWith(planOf(other, level)) }
        planCosts.checks++
        planCosts.checkNanos += System.nanoTime() - began
        return InTheWay(routed, linePlan, wanted, clashing)
    }

    /** A car on its way, [before], and the same car [after] it is made to wait at a holding dock on its way to let another past. */
    private class Yielding(val before: RailLine, val after: RailLine)

    /**
     * A way a car may set off on, [going], and the cars on theirs that must first wait at holding docks to let it past; and
     * where it goes only to wait, the dock it [waitsToGoTo] afterwards.
     */
    private class Clearance(val going: RailLine, val yielding: List<Yielding> = emptyList(), val waitsToGoTo: BlockPos? = null)

    /**
     * How [line]'s car, whose way to [dock] is booked by the cars [inTheWay], may still set off: as it is, the cars on its way
     * waiting at holding docks on their own; round them by another way; or, where [mayLookForAHoldingDock], to wait at a
     * holding dock nearer [dock]. Null where it cannot.
     */
    private fun clearanceFor(line: RailLine, dock: BlockPos, inTheWay: InTheWay, level: ServerLevel, mayLookForAHoldingDock: Boolean): Clearance? {
        clearedByYielding(inTheWay, level)?.let { return Clearance(inTheWay.going, it) }
        roundCarsBooked(line, dock, inTheWay, level)?.let { return Clearance(it) }
        val isTheDockTaken = dock in docksTaken(level, except = line.id)
        return if (mayLookForAHoldingDock && isTheDockTaken) toAHoldingDockNearer(line, dock, level) else null
    }

    /**
     * Each car [inTheWay] made to wait at a holding dock on its own way, so that the way wanted is clear; null where one is at
     * rest or has no holding dock it can stop at that clears it.
     */
    private fun clearedByYielding(inTheWay: InTheWay, level: ServerLevel): List<Yielding>? {
        val time = level.gameTime.toDouble()
        val network = Tracks.of(level).network
        if (network.holdingDocks.isEmpty() || inTheWay.lines.any { it.isAtRest(time) }) return null
        val going = rankOf(inTheWay.going, level)
        if (inTheWay.lines.any { !PriorityRule.stepsAsideFor(rankOf(it, level), going) }) return null
        val taken = holdingDocksTaken(level, except = inTheWay.going.id).toHashSet()
        holdingDockUnder(inTheWay.going, inTheWay.linePlan, level)?.let(taken::add)
        return inTheWay.lines.map { other ->
            val itsOwn = holdingDockUnder(other, linePlanOf(other, level), level)
            val yielded = yieldingTo(other, inTheWay.wanted, taken - setOfNotNull(itsOwn), level) ?: return null
            holdingDockUnder(yielded, linePlanOf(yielded, level), level)?.let(taken::add)
            Yielding(other, yielded)
        }
    }

    /**
     * [line]'s car, plainly on its way, made to come to rest at the furthest holding dock ahead on the leg it is on, not one
     * of [taken], that it can still stop at running as it was and that clears [wanted]; waiting there to carry on to where it
     * was going. Null where there is none.
     */
    private fun yieldingTo(line: RailLine, wanted: CarPlan, taken: Set<BlockPos>, level: ServerLevel): RailLine? {
        val now = level.gameTime.toDouble()
        val journey = line.car.journey ?: return null
        val isPlainlyOnItsWay = line.crossing == null && line.waiting == null && journey.brakingFrom == null && !line.isAtRest(now)
        if (!isPlainlyOnItsWay) return null
        val network = Tracks.of(level).network
        val goingTo = line.bound ?: Bound(line.onLeg, journey.to)
        val here = line.car.distanceAt(line.track, now)
        val speed = line.car.speedAt(line.track, now)
        fun isAhead(along: Double) = if (journey.isOnward) along > here && along < journey.to else along < here && along > journey.to
        val holdingDocksAhead = line.leg.route.withIndex()
            .filter { (_, anchor) -> network.isAHoldingDock(anchor) && anchor !in taken }
            .map { (index, _) -> line.track.distanceToPoint(index) }
            .filter(::isAhead)
            .sortedByDescending { abs(it - here) }
        for (along in holdingDocksAhead) {
            val stop = restingPlaceAt(line, Bound(line.onLeg, along), level, journey.isOnward)
            if (stop.leg != line.onLeg || !isAhead(stop.at)) continue
            val shortened = journey.copy(to = stop.at)
            val isWhereItWas = abs(shortened.distanceAt(line.track, now) - here) < SAME_RUN
            val isAsFastAsItWas = abs(shortened.speedAt(line.track, now) - speed) < SAME_RUN
            if (!isWhereItWas || !isAsFastAsItWas || shortened.isOverBy(line.track, now)) continue
            val yielded = line.copy(car = line.car.copy(journey = shortened), bound = null, waiting = Waiting(carryingOnTo = goingTo))
            if (!wanted.clashesWith(planOf(yielded, level))) return yielded
        }
        return null
    }

    /**
     * [line] laid to wait at the free holding dock nearest [dock] of those nearer it than the car is, where its way there is
     * clear, or clear once the cars on it wait at holding docks of their own; the nearest few tried.
     */
    private fun toAHoldingDockNearer(line: RailLine, dock: BlockPos, level: ServerLevel): Clearance? {
        val network = Tracks.of(level).network
        if (network.holdingDocks.isEmpty()) return null
        val time = level.gameTime.toDouble()
        val target = Vec3.atCenterOf(dock)
        fun distanceToTheDock(anchor: BlockPos) = Vec3.atCenterOf(anchor).distanceTo(target)
        val fromHere = line.poseAt(time).placeFromFloor().distanceTo(target)
        val taken = holdingDocksTaken(level, except = line.id)
        val nearer = network.holdingDocks
            .filter { it !in taken && distanceToTheDock(it) < fromHere - HOLDING_DOCK_NEARER_BY }
            .sortedBy(::distanceToTheDock)
            .take(HOLDING_DOCKS_TRIED)
        for (holdingDock in nearer) {
            val routed = routedTo(line, holdingDock, network, level, time) ?: continue
            val at = LineRoutes.boundAt(routed, holdingDock) ?: continue
            val inTheWay = inTheWayOf(routed.copy(bound = restingPlaceAt(routed, at, level, isOnward = true)), level)
            val yielding = if (inTheWay.lines.isEmpty()) emptyList() else clearedByYielding(inTheWay, level) ?: continue
            return Clearance(inTheWay.going, yielding, waitsToGoTo = dock)
        }
        return null
    }

    /**
     * After a car sets off as [cleared] says: each car yielding to it made to wait at its holding dock, those near told so and
     * the cars behind braked; and the car, where it goes only to wait, waiting to go on to its dock.
     */
    private fun holdTheOthers(cleared: Clearance, level: ServerLevel) {
        for (yielding in cleared.yielding) {
            if (byId[yielding.before.id] !== yielding.before) continue
            keep(yielding.after)
            planCosts.yields++
            brakeThoseBehind(yielding.after, level)
        }
        val dock = cleared.waitsToGoTo ?: return
        byId[cleared.going.id]?.let { keep(it.copy(waiting = Waiting(dock = dock))) }
        planCosts.tripsToWait++
    }

    /** The holding docks a car other than line [except]'s stands at or will come to rest at. */
    private fun holdingDocksTaken(level: ServerLevel, except: Int?): Set<BlockPos> {
        if (Tracks.of(level).network.holdingDocks.isEmpty()) return emptySet()
        return all.filter { it.id != except }.mapNotNullTo(HashSet()) { holdingDockUnder(it, linePlanOf(it, level), level) }
    }

    /** The holding dock [line]'s car, with plan [plan], stands at or will come to rest at, if any. */
    private fun holdingDockUnder(line: RailLine, plan: LinePlan, level: ServerLevel): BlockPos? {
        val resting = plan.restingPlace() ?: return null
        return dockUnder(line, resting.leg, resting.from, level, Tracks.of(level).network::isAHoldingDock)
    }

    /**
     * [line] laid to go to [dock] by a way along none of the track the moving cars [inTheWay] will take, bound to rest there,
     * where that way clashes with no one; null where there is none.
     */
    private fun roundCarsBooked(line: RailLine, dock: BlockPos, inTheWay: InTheWay, level: ServerLevel): RailLine? {
        val time = level.gameTime.toDouble()
        val booked = inTheWay.lines.filter { !it.isAtRest(time) }.flatMapTo(HashSet()) { planOf(it, level).keys().spans }
        if (booked.isEmpty() || !planCosts.mayRouteRoundBookings) return null
        val network = Tracks.of(level).network
        val (routed, _) = routedToNearest(line, network, level, time, avoiding = booked, mayGoThrough = false) { it == dock } ?: return null
        val at = LineRoutes.boundAt(routed, dock) ?: return null
        return routed.copy(bound = restingPlaceAt(routed, at, level, isOnward = true)).takeUnless { isBookedByAnother(it, level) }
    }

    /** The first car at rest that [inTheWay]'s way runs into and does not outrank it sent aside to make way for it, where one can be. */
    private fun askToMakeWay(inTheWay: InTheWay, level: ServerLevel) {
        val time = level.gameTime.toDouble()
        val going = rankOf(inTheWay.going, level)
        fun stepsAside(line: RailLine) = line.isAtRest(time) && PriorityRule.stepsAsideFor(rankOf(line, level), going)
        inTheWay.lines.filter(::stepsAside).firstOrNull { makeWay(it, inTheWay.wanted, level) }
    }

    /** Whether [routed]'s way clashes with another car's plan. */
    private fun isBookedByAnother(routed: RailLine, level: ServerLevel): Boolean {
        val began = System.nanoTime()
        val wanted = planOf(routed, level)
        val isBooked = othersThatMayClash(routed.id, wanted, level).any { other -> wanted.clashesWith(planOf(other, level)) }
        planCosts.checks++
        planCosts.checkNanos += System.nanoTime() - began
        return isBooked
    }

    /** The other lines whose plans could clash with [plan], line [id]'s: those sharing track with it, where plans are kept. */
    private fun othersThatMayClash(id: Int, plan: CarPlan, level: ServerLevel): List<RailLine> {
        if (!planCosts.isEfficient) return all.filter { it.id != id }
        planIndex.update(all, Tracks.of(level).network) { planOf(it, level).keys() }
        return planIndex.sharingWith(plan.keys()).filter { it != id }.mapNotNull(byId::get)
    }

    /**
     * Each car on its way that [changed], cut short, now stands in the way of, braked to a stop as soon as it can, and each
     * car that one then stands in the way of in turn.
     */
    private fun brakeThoseBehind(changed: RailLine, level: ServerLevel, braked: MutableSet<Int> = mutableSetOf(changed.id)) {
        val time = level.gameTime
        val changedPlan = planOf(changed, level)
        for (other in othersThatMayClash(changed.id, changedPlan, level)) {
            if (other.id in braked || other.isAtRest(time.toDouble())) continue
            if (!changedPlan.bodiesMeet(planOf(other, level))) continue
            val halted = brakedToCarryOn(other, other.car.stopped(time, other.track, other.pace) ?: other.car, level)
            braked += other.id
            brakeThoseBehind(halted, level, braked)
        }
    }

    /** [line]'s car waiting as [waiting] says, left as it is where it waits so already; true, as a send taken. */
    private fun waitToGo(line: RailLine, waiting: Waiting): Boolean {
        val isWaitingSoAlready = byId[line.id]?.waiting == waiting
        if (!isWaitingSoAlready) keep(line.copy(waiting = waiting))
        return true
    }

    /**
     * Each car waiting to go tried again, in the turn priority gives it, setting off where its way is clear; one with nowhere to
     * go now waits no more.
     */
    private fun tryTheWaiting(level: ServerLevel) {
        val time = level.gameTime.toDouble()
        val waiting = all.filter { it.waiting != null && it.isAtRest(time) }
        isTryingTheWaiting = true
        try {
            for (seen in inTurn(waiting, level)) {
                val line = byId[seen.id] ?: continue
                val isTimeToMakeWay = Math.floorMod(level.gameTime + line.id * WAITING_TRIED_EVERY, MAKE_WAY_TRIED_EVERY) < WAITING_TRIED_EVERY
                tryAgain(line, level, isTimeToMakeWay)
            }
        } finally {
            isTryingTheWaiting = false
        }
    }

    /** [line]'s car, where it still waits at rest, tried again, where [mayMakeWay] those at rest in its way asked to make way. */
    private fun tryAgain(line: RailLine, level: ServerLevel, mayMakeWay: Boolean) {
        val waiting = line.waiting ?: return
        if (!line.isAtRest(level.gameTime.toDouble())) return
        val dock = waiting.dock
        val goingTo = waiting.carryingOnTo
        val isTaken = when {
            goingTo != null -> carriedOnTo(line, goingTo, level, mayMakeWay)
            dock != null -> retriedTo(line, dock, level, mayMakeWay)
            else -> send(line.id, level, waiting.isBackwards)
        }
        if (!isTaken) byId[line.id]?.let { keep(settled(it.copy(waiting = null), level)) }
    }

    /**
     * Before the car on line [id] is sent, each car waiting that it gives way to tried again, in turn, so one that can take the
     * track now takes it first; one still held up elsewhere holds nothing.
     */
    private fun letTheHigherGoFirst(id: Int, level: ServerLevel) {
        if (isTryingTheWaiting) return
        val line = byId[id] ?: return
        val time = level.gameTime.toDouble()
        val sent = rankOf(line, level)
        fun isWaitingAhead(other: RailLine) = other.id != id && other.waiting != null && other.isAtRest(time) && PriorityRule.yieldsTo(sent, rankOf(other, level))
        val ahead = all.filter(::isWaitingAhead)
        if (ahead.isEmpty()) return
        isTryingTheWaiting = true
        try {
            for (seen in inTurn(ahead, level)) byId[seen.id]?.let { tryAgain(it, level, mayMakeWay = false) }
        } finally {
            isTryingTheWaiting = false
        }
    }

    /** [waiting] in the turn they take free track: by priority, and equals in the order they began to wait. */
    private fun inTurn(waiting: List<RailLine>, level: ServerLevel): List<RailLine> =
        PriorityRule.inTurn(waiting.sortedBy { waitedSince[it.id] ?: Long.MIN_VALUE }) { rankOf(it, level) }

    /** Whether a car carries anything living, and whether it carries a container holding items. */
    private data class Carried(val isOccupied: Boolean, val isLoaded: Boolean)

    /** [line]'s car as priority weighs it: its setting, and what it carries this tick. */
    fun rankOf(line: RailLine, level: ServerLevel): Ranked {
        if (carriedAt != level.gameTime) {
            carriedThisTick.clear()
            carriedAt = level.gameTime
        }
        val carried = carriedThisTick.getOrPut(line.id) {
            val body = bodyOf(line, level)
            Carried(whatCarsCarry.isOccupied(line, body, bodies[line.id], level), whatCarsCarry.isLoaded(line, body, level))
        }
        return Ranked(line.priority, carried.isOccupied, carried.isLoaded)
    }

    /**
     * [line]'s car at rest sent to the nearest free holding dock off [wanted]'s way, or else the nearest free dock, as long as
     * it carries no one, is not held and can set off there now; afterwards to carry on to the dock it was waiting to go to, if
     * any. False where it cannot.
     */
    private fun makeWay(line: RailLine, wanted: CarPlan, level: ServerLevel): Boolean {
        val isCarryingSomeone = bodies[line.id]?.passengers?.isNotEmpty() == true
        if (isCarryingSomeone || isHeld(line, level)) return false
        val network = Tracks.of(level).network
        val time = level.gameTime.toDouble()
        val carriesOnTo = line.waiting?.dock ?: line.waiting?.carryingOnTo?.let { dockUnder(line, it.leg, it.at, level, network::isADock) }
        val isLosingWhereItWasGoing = line.waiting?.carryingOnTo != null && carriesOnTo == null
        if (isLosingWhereItWasGoing) return false
        val taken = docksTaken(level, except = line.id)
        val standingAt = dockStoodAt(line, level)
        val wantedKeys = wanted.keys()
        fun isOffTheWay(dock: BlockPos): Boolean {
            val isHeldByIt = dock in wantedKeys.anchors
            val touchesItsWay = network.linksAt(dock).any { SpanBetween.of(it.from.anchor, it.to.anchor) in wantedKeys.spans }
            return !isHeldByIt && !touchesItsWay
        }
        val holdingDocksTaken = holdingDocksTaken(level, except = null)
        fun isAHoldingDockToGo(anchor: BlockPos) = network.isAHoldingDock(anchor) && anchor !in holdingDocksTaken && isOffTheWay(anchor)
        fun isAPlaceToGo(anchor: BlockPos) = network.isADock(anchor) && anchor !in taken && anchor != standingAt && isOffTheWay(anchor)
        val toAHoldingDock = if (network.holdingDocks.isEmpty()) null else routedToNearest(line, network, level, time, isGoal = ::isAHoldingDockToGo)
        val (routed, dock) = toAHoldingDock ?: routedToNearest(line, network, level, time, isGoal = ::isAPlaceToGo) ?: return false
        val at = LineRoutes.boundAt(routed, dock) ?: return false
        val bound = routed.copy(bound = restingPlaceAt(routed, at, level, isOnward = true))
        if (isBookedByAnother(bound, level) || !hasItsCushionsLoaded(line, level)) return false
        val departure = departing(bound, level) ?: return false
        val headed = headedFor(bound, level, departure)
        if (!isUnderWay(headed, line)) {
            cutShort.remove(line.id)
            return false
        }
        setOff(departure, headed, level)
        byId[line.id]?.let { moved -> keep(moved.copy(waiting = carriesOnTo?.let { Waiting(dock = it) })) }
        planCosts.waysMade++
        return true
    }

    /**
     * Why each car waiting for a dock waits, for `/locomotion stress why`: the rule it is first held to and by what kind of
     * car, counted; or that it can no longer be routed there.
     */
    fun whyWaiting(level: ServerLevel): Map<String, Int> {
        val time = level.gameTime.toDouble()
        val network = Tracks.of(level).network
        val reasons = mutableListOf<String>()
        for (line in all) {
            val dock = line.waiting?.dock ?: continue
            if (!line.isAtRest(time)) continue
            val routed = routedTo(line, dock, network, level, time)
            val at = routed?.let { LineRoutes.boundAt(it, dock) }
            if (routed == null || at == null) {
                reasons += "unroutable"
                continue
            }
            val wanted = planOf(routed.copy(bound = restingPlaceAt(routed, at, level, isOnward = true)), level)
            fun kindOf(other: RailLine) = when {
                !other.isAtRest(time) -> "moving"
                other.waiting != null -> "waiting"
                else -> "resting"
            }
            val held = all.asSequence().filter { it.id != line.id }.firstNotNullOfOrNull { other ->
                wanted.clashNamedWith(planOf(other, level))?.let { "$it by ${kindOf(other)}" }
            }
            reasons += held ?: "free now"
        }
        val strandedCount = all.count { it.isAtRest(time) && dockStoodAt(it, level) == null }
        return reasons.groupingBy { it }.eachCount() + ("at rest off a dock" to strandedCount)
    }

    /** [line]'s car sent again to [dock], where [mayMakeWay] those at rest in its way asked to make way; false where it can no longer go there. */
    private fun retriedTo(line: RailLine, dock: BlockPos, level: ServerLevel, mayMakeWay: Boolean): Boolean {
        val routed = routedTo(line, dock, Tracks.of(level).network, level, level.gameTime.toDouble()) ?: return false
        return when (sendTo(routed, dock, level, mayMakeWay)) {
            Called.COMING, Called.WAITING -> true
            else -> false
        }
    }

    /** Each turntable on [line]'s legs left lying the way its car last runs across its pivot. */
    private fun turnDecksFor(line: RailLine, level: ServerLevel) {
        val tracks = Tracks.of(level)
        val time = level.gameTime.toDouble()
        val plan = linePlanOf(line, level)
        val ahead = plan.turntablesAheadFrom(time)
        for (leg in plan.legsAheadFrom(time).map(line.legs::get)) {
            for ((index, anchor) in leg.route.withIndex()) {
                if (anchor !in ahead) continue
                tracks.turnDeck(anchor, TrackNetwork.nearestHeadingIndex(leg.track.towardAt(leg.track.distanceToPoint(index))))
            }
        }
    }

    /** [line]'s car as [found] taken up: the same body where it is unchanged, and its panels carrying what they did as blocks. */
    private fun keptOnLeaving(line: RailLine, found: CarsAsBlocks.Found, level: ServerLevel): LineBody {
        val before = line.body
        val isUnchanged = before != null && CarBodies.of(level)[before.id]?.isBuiltAs(found.body) == true
        val id = if (before != null && isUnchanged) before.id else CarBodies.of(level).add(found.body)
        val abilities = line.panelAbilities.withBody(found.body)
        val panels = found.body.panels.map { LinePanel(it.cell, (found.panels[it.cell] ?: line.panelAt(it.cell)).tidied(abilities)) }
        if (found.stillOpen.isNotEmpty()) doorsDue[line.id] = DoorsDue(found.stillOpen.keys, opens = false, level.gameTime + DOORS_SHUT_AFTER)
        return LineBody(
            id, found.body.holdings, panels, changed = found.stillOpen, opensDoorsAtDocks = before?.opensDoorsAtDocks ?: true,
            wasMadeOnAShaft = before?.wasMadeOnAShaft == true,
        )
    }

    /** Seats in line [id]'s car whoever sat on each of its cushions as it stood as blocks, each on that cushion. */
    private fun seatOnTheCar(id: Int, riders: Map<ServerPlayer, BodyCushion>, level: ServerLevel) {
        val car = bodies[id] ?: return
        val line = byId[id] ?: return
        val body = bodyOf(line, level)
        for ((rider, cushion) in riders) {
            val seat = body.seatOn(cushion) ?: continue
            seat(id, rider.uuid, seat)
            rider.startRiding(car, true, false)
        }
    }

    /**
     * Sets the car on [line] down as blocks where it has come to rest square to the world: at a dock, or anywhere on track
     * running along an axis, but for one only waiting to go on. One that cannot stand as blocks there, past the world's top or
     * bottom or over a rail support, stays a car, and at a dock opens its doors as it is.
     */
    private fun setDownWhereSquare(line: RailLine, pose: CarPose, level: ServerLevel) {
        val standingCars = StandingCars.of(level)
        val time = level.gameTime.toDouble()
        if (!line.isAtRest(time)) arrivedAtDocks -= line.id
        if (standingCars[line.id] != null || !line.isAtRest(time)) return
        val dock = dockStoodAt(line, level)
        val isToStay = line.waiting == null && RestingPlaces.isTrackSquareAt(line, line.car.distanceAt(line.track, time))
        if (dock == null && !isToStay) return
        val body = bodyOf(line, level)
        val squared = Squared.of(pose, body) ?: return
        val box = squared.worldBoxOf(body.box)
        if (!level.hasChunksAt(box.minX(), box.minZ(), box.maxX(), box.maxZ())) return
        val standsInTheWorld = box.minY() >= level.minY && box.maxY() <= level.maxY
        val mayStandAsBlocks = standsInTheWorld && !CarsAsBlocks.overlapsASupport(body, squared, level)
        if (mayStandAsBlocks) {
            val platform = dock?.let { SettableAnchorBlock.exitSideOf(level.getBlockState(it)) }
            standingCars.keep(CarsAsBlocks.setDown(line.id, body, squared, line::panelAt, platform, level))
            savedTogether.carChanged(body.blocks.keys.map(squared::worldOf))
            seenStanding += line.id
        }
        val hasJustDocked = dock != null && arrivedAtDocks.add(line.id)
        if (hasJustDocked) openDoorsSoon(line, dock, body, level)
    }

    /** Has the car on [line], just come to [dock], open the doors that dock opens in a moment, if it does. */
    private fun openDoorsSoon(line: RailLine, dock: BlockPos, body: CarBody, level: ServerLevel) {
        if (line.body?.opensDoorsAtDocks == false) return
        val opened = doorsOpenedAt(dock, body, level)
        if (opened.isNotEmpty()) doorsDue[line.id] = DoorsDue(opened, opens = true, level.gameTime + DOORS_OPEN_AFTER)
    }

    /** Opens the doors of each car that has stood at its dock a moment, and shuts those of each that has just left one. */
    private fun workTheDoorsDue(level: ServerLevel) {
        val due = doorsDue.filterValues { level.gameTime >= it.at }
        for ((id, doors) in due) {
            doorsDue.remove(id)
            val line = byId[id] ?: continue
            val isAtItsDock = id in arrivedAtDocks
            if (isAtItsDock == doors.opens) setDoors(line, doors.cells, doors.opens, level)
        }
    }

    /** The doors of [body] that [dock] opens: those on the sides of the car it says, as the car faces. */
    private fun doorsOpenedAt(dock: BlockPos, body: CarBody, level: ServerLevel): Set<BlockPos> {
        val sides = Tracks.of(level).network.stopAt(dock).doors
        return body.doors.filterValues { it in sides }.keys
    }

    /**
     * The doors of [body], the car on [line], that shut as it leaves its dock: every open door and gate, whoever opened it,
     * and the open trapdoors its dock opened. None where it stands at no dock.
     */
    private fun doorsShutOnLeaving(line: RailLine, body: CarBody, level: ServerLevel): Set<BlockPos> {
        val dock = dockItLeaves(line, level) ?: return emptySet()
        val openedByTheDock = if (line.body?.opensDoorsAtDocks == false) emptySet() else doorsOpenedAt(dock, body, level)
        return body.doors.keys.filterTo(mutableSetOf()) { cell ->
            val state = body.blocks.getValue(cell)
            CarDoors.isOpen(state) && (cell in openedByTheDock || CarDoors.isInADoorway(state))
        }
    }

    /** [found], the car on [line] leaving, with the doors it leaves open to be shut as it goes. */
    private fun shutOnLeaving(line: RailLine, found: CarsAsBlocks.Found, level: ServerLevel): CarsAsBlocks.Found {
        val body = found.body
        val toShut = doorsShutOnLeaving(line, body, level)
        if (toShut.isEmpty()) return found
        val shut = toShut.associateWith { CarDoors.turned(body.blocks.getValue(it), open = false) }
        val leaving = CarBody(body.blocks + shut, body.cushions, body.blockEntities)
        return CarsAsBlocks.Found(leaving, found.blocks, found.cushions, found.panels, stillOpen = toShut.associateWith(body.blocks::getValue))
    }

    /**
     * Opens every door on [sides] of line [id]'s car, or shuts them where all are open already: in the world where it stands
     * as blocks, and on board otherwise. False where it has no door there.
     */
    fun workDoors(id: Int, sides: Set<DoorSide>, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val body = bodyOf(line, level)
        val doors = body.doors.filterValues { it in sides }.keys
        if (doors.isEmpty()) return false
        val opens = doors.any { !CarDoors.isOpen(body.blocks.getValue(it)) }
        setDoors(line, doors, opens, level)
        return true
    }

    /** Opens or shuts the door in [cell] of line [id]'s car, as a hand on board does; false where there is no door there. */
    fun workDoorAt(id: Int, cell: BlockPos, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val body = bodyOf(line, level)
        if (cell !in body.doors) return false
        setDoors(line, CarDoors.wholeDoorAt(cell, body.blocks).toSet(), !CarDoors.isOpen(body.blocks.getValue(cell)), level)
        return true
    }

    private fun setDoors(line: RailLine, doors: Set<BlockPos>, open: Boolean, level: ServerLevel) {
        val standing = StandingCars.of(level)[line.id]
        if (standing != null) {
            for (cell in doors) CarDoors.setInTheWorld(level, standing.squared.worldOf(cell), open)
            return
        }
        val kept = line.body ?: return
        val body = bodyOf(line, level)
        val made = CarBodies.of(level)[kept.id] ?: return
        val turned = doors.associateWith { CarDoors.turned(body.blocks.getValue(it), open) }
        val changed = (kept.changed + turned).filter { (cell, state) -> made.blocks[cell] != state }
        keep(line.copy(body = kept.copy(changed = changed)))
        val first = doors.first()
        val at = line.poseAt(level.gameTime.toDouble()).placeFromFloor(body.fromFloor(first).add(HALF_A_BLOCK, HALF_A_BLOCK, HALF_A_BLOCK))
        CarDoors.heard(level, at, body.blocks.getValue(first), open)
    }

    /** Whether line [id]'s car opens its doors by itself at docks, turned the other way; false where it has no body. */
    fun toggleDoorsAtDocks(id: Int): Boolean {
        val line = byId[id] ?: return false
        val kept = line.body ?: return false
        keep(line.copy(body = kept.copy(opensDoorsAtDocks = !kept.opensDoorsAtDocks)))
        return true
    }

    /** The line whose car stands as blocks about [position], if one does. */
    fun lineStandingAround(position: BlockPos, level: ServerLevel): RailLine? = StandingCars.of(level).all.firstNotNullOfOrNull { standing ->
        val line = byId[standing.lineId] ?: return@firstNotNullOfOrNull null
        line.takeIf { standing.squared.worldBoxOf(bodyOf(it, level).box).isInside(position) }
    }

    /** Where the car on [line] stands as blocks, the cell of it [position] is; null where it does not stand so. */
    fun cellStoodAt(line: RailLine, position: BlockPos, level: ServerLevel): BlockPos? =
        StandingCars.of(level)[line.id]?.squared?.cellOf(position)

    /** [level], where [hidden] is empty: the world as a car taken up out of it will find it. */
    private class WithoutBlocks(private val level: BlockGetter, private val hidden: Set<BlockPos>) : BlockGetter {
        override fun getBlockEntity(position: BlockPos): BlockEntity? = if (position in hidden) null else level.getBlockEntity(position)
        override fun getBlockState(position: BlockPos): BlockState = if (position in hidden) Blocks.AIR.defaultBlockState() else level.getBlockState(position)
        override fun getFluidState(position: BlockPos): FluidState = if (position in hidden) Fluids.EMPTY.defaultFluidState() else level.getFluidState(position)
        override fun getHeight(): Int = level.height
        override fun getMinY(): Int = level.minY
    }

    private fun isUnderWay(headed: RailLine, before: RailLine): Boolean = headed.crossing != null || headed.car != before.car

    /**
     * [line] with its car set off toward where it is bound: on the leg it is bound for, the rest of the way, bound nowhere
     * after; short of it, to the end of the leg it is on, or across the transfer there where it has reached it. Bound nowhere
     * where it has no room to go on.
     */
    private fun headedFor(line: RailLine, level: ServerLevel, departure: Departure? = null): RailLine {
        val bound = line.bound ?: return line
        val time = level.gameTime
        if (bound.leg == line.onLeg) {
            val moved = asFarAsItHasRoom(line, line.car.calledTo(time, line.track, line.pace, bound.at, isSteady = line.mounting.isBeside, speedLimit = line.journeySpeedLimit), level, departure)
            return line.copy(car = moved ?: line.car, bound = null)
        }
        val isGoingOnward = bound.leg > line.onLeg
        val endOfLeg = if (isGoingOnward) line.track.length else 0.0
        val hasReachedTheEnd = abs(line.car.distanceAt(line.track, time.toDouble()) - endOfLeg) < AT_THE_END
        if (hasReachedTheEnd) return line.copy(crossing = Crossing(line.onLeg + if (isGoingOnward) 1 else -1, time))
        val moved = asFarAsItHasRoom(line, line.car.calledTo(time, line.track, line.pace, endOfLeg, isSteady = line.mounting.isBeside, speedLimit = line.journeySpeedLimit), level, departure)
            ?: return line.copy(bound = null)
        return line.copy(car = moved)
    }

    /**
     * [line] carried on along its way: across the far end of a transfer it has crossed, and on from where it has come to rest
     * toward where it is bound. Null where there is nothing to carry on with yet.
     */
    private fun carriedOn(line: RailLine, level: ServerLevel): RailLine? {
        val time = level.gameTime.toDouble()
        val crossing = line.crossing
        if (crossing != null) {
            val hasCrossed = time - crossing.departed >= line.ticksToCross(crossing, time)
            return if (hasCrossed) headedFor(line.arrivedAcross(crossing).copy(bound = line.bound), level) else null
        }
        val isWaitingToGoOn = line.bound != null && line.car.isAtRest(line.track, time)
        return if (isWaitingToGoOn) headedFor(line, level) else null
    }

    /** [moved], its journey ended where the car last has room, square to the world where it can be; null where it has none to set off into. */
    private fun asFarAsItHasRoom(line: RailLine, moved: CarState?, level: ServerLevel, departure: Departure? = null): CarState? {
        cutShort.remove(line.id)
        val journey = moved?.journey ?: return null
        val car = departure?.onTrack ?: onTrack(line, level)
        val world = departure?.found?.let { WithoutBlocks(level, it.blocks) } ?: level
        val lockAlong = withLockPlanned(line.copy(car = moved)).lockAlong
        val blocked = CarRoom.firstBlocked(line.track, car, world, journey.from, journey.to, level::isLoaded, lockAlong)
            ?: return moved
        val body = departure?.body ?: bodyOf(line, level)
        cutShort[line.id] = CutShort(whatCutItShort(body, blocked, world, level), dockBoundFor(line, level))
        val lastClear = blocked.lastClear ?: return null
        val stopAt = squareShortOf(line.copy(lockAlong = lockAlong), body, journey.from, lastClear, level) ?: lastClear
        if (abs(stopAt - journey.from) <= NOT_WORTH_SETTING_OFF) return null
        return moved.copy(journey = journey.copy(to = stopAt))
    }

    /** What a car built of [body] is told of where it is [blocked]: blocks of [world], or the end of it. */
    private fun whatCutItShort(body: CarBody, blocked: CarRoom.Blocked, world: BlockGetter, level: ServerLevel): String {
        val isObstructed = CarRoom.blocksInTheWay(body, blocked.pose, CarRoom.BlockProbe(world, level::isLoaded)).isNotEmpty()
        return if (isObstructed) "cut_short.block" else "cut_short.world_ends"
    }

    /**
     * Tells the players near the car on [line], where something has cut its journey short and it has come to rest there with
     * nothing left to wait for, what stopped it.
     */
    private fun tellWhereCutShort(line: RailLine, level: ServerLevel) {
        val cut = cutShort[line.id] ?: return
        val mayGoOn = line.bound != null || line.crossing != null || line.waiting != null
        if (mayGoOn || !line.isAtRest(level.gameTime.toDouble())) return
        cutShort.remove(line.id)
        val why = CallButtonBlock.message(cut.why)
        cut.dock?.let { cutShortOnTheWayTo[it] = ToldCutShort(why, level.gameTime) }
        playersNear(line.poseAt(level.gameTime.toDouble()).placeFromFloor(), level).forEach { it.sendOverlayMessage(why) }
    }

    /** Tells the players near [place] why a car on its way to [dock] was lately cut short, if one was. */
    fun tellWhyNotComing(dock: BlockPos, place: BlockPos, level: ServerLevel) {
        val told = cutShortOnTheWayTo[dock]?.takeIf { level.gameTime - it.at <= CUT_SHORT_KEPT_FOR } ?: return
        playersNear(Vec3.atCenterOf(place), level).forEach { it.sendOverlayMessage(told.why) }
    }

    /** The last place from [from] to [to] along its leg, no more than a block short of [to], where the car on [line], built of [body], stands square to the world. */
    private fun squareShortOf(line: RailLine, body: CarBody, from: Double, to: Double, level: ServerLevel): Double? {
        val between = (minOf(from, to) - SAME_RUN)..(maxOf(from, to) + SAME_PLACE)
        return RestingPlaces.squareNear(line, body, to, level).firstOrNull { it in between }
    }

    /** The dock the car on [line] stands at, at rest, if any and it is loaded: the first its body spans along the track. */
    fun dockStoodAt(line: RailLine, level: ServerLevel): BlockPos? {
        val time = level.gameTime.toDouble()
        if (!line.isAtRest(time)) return null
        fun isADock(at: BlockPos) = level.isLoaded(at) && SettableAnchorBlock.exitSideOf(level.getBlockState(at)) != null
        val here = line.car.distanceAt(line.track, time)
        return dockUnder(line, line.onLeg, here, level, ::isADock) ?: dockTurnedAt(line, here)?.takeIf(::isADock)
    }

    /** The dock the car on [line], about to leave, stands at: asked of its line as kept, since [line] is already bound for where it goes. */
    private fun dockItLeaves(line: RailLine, level: ServerLevel): BlockPos? = byId[line.id]?.let { dockStoodAt(it, level) }

    /** Whether the car on [line] stood at a dock as of the last tick, though the dock may be gone since. */
    private fun stoodAtADock(line: RailLine, level: ServerLevel): Boolean {
        val here = line.car.distanceAt(line.track, level.gameTime.toDouble())
        val dock = dockUnder(line, line.onLeg, here, level, docksStoodAt::contains) ?: dockTurnedAt(line, here)
        return dock in docksStoodAt
    }

    /** The dock the car on [line] turned round at, where it still stands [here] just where it turned, however its body now lies over it. */
    private fun dockTurnedAt(line: RailLine, here: Double): BlockPos? {
        val turned = line.turnedAtDock ?: return null
        val isWhereItTurned = turned.leg == line.onLeg && abs(turned.at - here) < STILL_WHERE_IT_TURNED
        return turned.dock.takeIf { isWhereItTurned }
    }

    /** Whether a car is coming to [dock], or waiting to, until it has come to rest there or can come no nearer. */
    fun isACarComingTo(dock: BlockPos, level: ServerLevel): Boolean =
        all.any { line -> line.waiting?.dock == dock || cutShort[line.id]?.dock == dock || dockBoundFor(line, level) == dock }

    /** The dock the car on [line] is on its way to, or will go on to once its way is clear, if any. */
    private fun dockBoundFor(line: RailLine, level: ServerLevel): BlockPos? {
        val goingTo = line.bound ?: line.waiting?.carryingOnTo
        if (goingTo != null) return dockUnder(line, goingTo.leg, goingTo.at, level, Tracks.of(level).network::isADock)
        return if (line.isAtRest(level.gameTime.toDouble())) null else dockComingToRestAt(line, level)
    }

    /** The dock the car on [line] will come to rest at where it is bound, if any: the first its body will span. */
    private fun dockComingToRestAt(line: RailLine, level: ServerLevel): BlockPos? {
        val resting = linePlanOf(line, level).restingPlace() ?: return null
        return dockUnder(line, resting.leg, resting.from, level, Tracks.of(level).network::isADock)
    }

    /** The first anchor that [isADock] says is one, of those under the car on [line] held at [at] on leg [legIndex]. */
    private fun dockUnder(line: RailLine, legIndex: Int, at: Double, level: ServerLevel, isADock: (BlockPos) -> Boolean): BlockPos? {
        val leg = line.legs.getOrNull(legIndex) ?: return null
        val ends = RestingPlaces.endsAlongTheTrack(line, bodyOf(line, level), legIndex, at)
        fun isUnderTheCar(index: Int): Boolean {
            val fromWhereItIsHeld = leg.track.distanceToPoint(index) - at
            return fromWhereItIsHeld in (ends.start - HALF_A_BLOCK)..(ends.endInclusive + HALF_A_BLOCK)
        }
        fun linesUpWithItsPlatform(index: Int, anchor: BlockPos): Boolean {
            val dockAt = leg.track.distanceToPoint(index)
            val isWithinReach = abs(dockAt - at) < (ends.endInclusive - ends.start) + BuildingSide.REACH
            return isWithinReach && isADock(anchor) && PlatformPlates.of(level).at(anchor, level).isNotEmpty() &&
                standsAsItStops(line, at, Bound(legIndex, dockAt), level)
        }
        if (bodyOf(line, level).stopPlates.isNotEmpty()) {
            leg.route.withIndex().firstOrNull { (index, anchor) -> linesUpWithItsPlatform(index, anchor) }?.let { return it.value }
        }
        return leg.route.withIndex().firstOrNull { (index, anchor) -> isUnderTheCar(index) && isADock(anchor) }?.value
    }

    /**
     * The car on line [id], at rest, sent off to a dock free for it, one no other car stands at or is bound for: from where it is
     * stuck, back to the dock its journey began at, or where that one is taken, the nearest; and from a dock, the nearest other.
     * It waits, as any car sent does, where its way is booked. What whoever asked is told of it, by key.
     */
    fun unstuck(id: Int, level: ServerLevel): String? {
        val line = byId[id] ?: return Called.NO_CAR.key
        if (!line.isAtRest(level.gameTime.toDouble())) return Called.BUSY.key
        val standsAt = dockStoodAt(line, level)
        val unwaited = line.copy(waiting = null)
        keep(unwaited)
        var refused: Called? = null
        for ((dock, routed) in docksFreeFor(unwaited, standsAt, level)) {
            val called = sendTo(routed, dock, level)
            when (called) {
                Called.WAITING -> return called.key
                Called.COMING -> return if (standsAt == null && dock == line.departedFrom) "car_going_back" else "car_going_to_the_nearest_dock"
                // Neither has to do with which dock it is, and why it cannot leave has been told already.
                Called.HELD, Called.CANNOT_LEAVE -> return called.key.takeIf { called == Called.HELD }.also { putBack(line) }
                else -> refused = refused ?: called
            }
        }
        putBack(line)
        return refused?.key ?: "car_nowhere_free"
    }

    /** [line] kept as it was before it was tried and not sent; not where it is no longer a line, its car found to be one no longer. */
    private fun putBack(line: RailLine) {
        if (line.id in byId) keep(line)
    }

    /**
     * The car on line [id] taken apart wherever it is and whatever it is doing: taken up out of the world where it stands as
     * blocks, as much of it as is still there, and each of its blocks dropped where it is as a careful hand would take it, silk
     * touch and shears both, and whatever its blocks held. Whoever is in it is left where they are.
     */
    fun deconstruct(id: Int, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val before = bodyOf(line, level)
        val standing = StandingCars.of(level)[id]
        val left = standing?.let { CarsAsBlocks.whatIsLeftOf(it, before, level) }
        left?.let { CarsAsBlocks.takeUp(it, level) }
        val takenApart = if (standing == null) before else left?.body
        takenApart?.let { CarsTakenApart.dropEverything(it, line.poseAt(level.gameTime.toDouble()).placeFromFloor(), level) }
        bodies.remove(id)?.discard()
        StandingCars.of(level).forget(id)
        return remove(id)
    }

    /** The docks a car other than line [except]'s stands at, waits to go to, or will come to rest at. */
    fun docksTaken(level: ServerLevel, except: Int? = null): Set<BlockPos> =
        all.filter { it.id != except }.flatMapTo(HashSet()) { other ->
            listOfNotNull(dockStoodAt(other, level), other.waiting?.dock, dockComingToRestAt(other, level))
        }

    /**
     * The docks free for the car on [line], each with the line routed there, nearest first: those it can reach that no other
     * car stands at or is bound for, nor it itself [standsAt]. Where it stands at none, the dock its journey began at is first.
     */
    private fun docksFreeFor(line: RailLine, standsAt: BlockPos?, level: ServerLevel): Sequence<Pair<BlockPos, RailLine>> {
        val network = Tracks.of(level).network
        val time = level.gameTime.toDouble()
        val taken = docksTaken(level, except = line.id)
        fun lengthOf(routed: RailLine) = routed.legs.sumOf { it.track.length }
        val departedFrom = line.departedFrom.takeIf { standsAt == null }
        val freeDocks = network.stops.keys.filter { it !in taken && it != standsAt }
        return sequence {
            if (departedFrom != null && departedFrom in freeDocks) routedTo(line, departedFrom, network, level, time)?.let { yield(departedFrom to it) }
            val nearestFirst = freeDocks.filter { it != departedFrom }
                .mapNotNull { dock -> routedTo(line, dock, network, level, time)?.let { dock to it } }
                .sortedBy { (_, routed) -> lengthOf(routed) }
            yieldAll(nearestFirst)
        }
    }

    /** Whether the car on [line] stands at a dock that redstone powers, which holds it there. */
    fun isHeld(line: RailLine, level: ServerLevel): Boolean = dockStoodAt(line, level)?.let(level::hasNeighborSignal) == true

    /** Whether a car stands at the dock at [dock]. */
    fun isStoodAt(dock: BlockPos): Boolean = dock in docksStoodAt

    /** Tells the comparators by each dock a car has come to or left. */
    private fun tellDocksStoodAt(level: ServerLevel) {
        val now = all.mapNotNullTo(mutableSetOf()) { dockStoodAt(it, level) }
        val changed = (now - docksStoodAt) + (docksStoodAt - now)
        docksStoodAt = now
        for (dock in changed) if (level.isLoaded(dock)) level.updateNeighbourForOutputSignal(dock, level.getBlockState(dock).block)
    }

    /**
     * Brakes the car on [line] short of a block come into its way, looking ahead as far as it takes to stop and a little
     * more; or halts it where that is too near. Null where its way ahead is clear, or it is not moving.
     */
    private fun stoppedShort(line: RailLine, level: ServerLevel): RailLine? {
        val time = level.gameTime
        if (line.crossing != null) return null
        val journey = line.car.journey ?: return null
        if (journey.isOverBy(line.track, time.toDouble())) return null
        val here = line.car.distanceAt(line.track, time.toDouble())
        val speed = line.car.speedAt(line.track, time.toDouble())
        val lookingAhead = speed * line.pace.stopTicks / 2 + LOOKED_PAST_STOPPING + speed * LOOKED_AHEAD_EVERY
        val onward = journey.isOnward
        fun isAhead(along: Double, of: Double) = if (onward) along > of else along < of
        val lookedTo = if (onward) minOf(here + lookingAhead, journey.to) else maxOf(here - lookingAhead, journey.to)
        val car = onTrack(line, level)
        val kept = clearAhead[line.id]?.takeIf { it.isFor(journey, line.track, car, line.lockAlong) }
        val stillClearTo = kept?.clearTo(level) ?: here
        val scanFrom = if (isAhead(stillClearTo, here)) stillClearTo else here
        if (!isAhead(lookedTo, scanFrom)) return null
        val probe = CarRoom.BlockProbe(level, level::isLoaded)
        val blocked = CarRoom.firstBlocked(line.track, car, level, scanFrom, lookedTo, level::isLoaded, line.lockAlong, probe)
        if (blocked != null || probe.metUnloaded) clearAhead.remove(line.id)
        if (blocked == null) {
            if (!probe.metUnloaded) clearAhead[line.id] = ClearAhead.of(journey, line.track, car, line.lockAlong, kept, here, scanFrom, lookedTo, probe, time)
            return null
        }
        val boundFor = cutShort[line.id]?.dock ?: dockBoundFor(line, level)
        cutShort[line.id] = CutShort(whatCutItShort(car.body, blocked, level, level), boundFor)
        val lastClear = blocked.lastClear ?: here
        val stopAt = squareShortOf(line, bodyOf(line, level), here, lastClear, level) ?: lastClear
        return line.copy(car = line.car.stoppedShort(time, line.track, line.pace, stopAt))
    }

    /** Turns the car on line [id] round where it stands, pivoting about its one bogey; false where it is busy or has more. */
    fun turnRound(id: Int, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        if (!line.isAtRest(level.gameTime.toDouble())) return false
        if (!bodyOf(line, level).isOnASingleBogey(line.mounting)) return false
        val departure = departing(line, level) ?: return false
        val turned = line.car.turnedRound(level.gameTime, line.track) ?: return false
        val here = line.car.distanceAt(line.track, level.gameTime.toDouble())
        val turnedAtDock = dockStoodAt(line, level)?.let { TurnedAtDock(it, line.onLeg, here) }
        setOff(departure, line.copy(car = turned, turnedAtDock = turnedAtDock, isTurnKnobTurned = !line.isTurnKnobTurned), level)
        return true
    }

    /** The world cells of every car standing as blocks, but line [except]'s: never part of a car made, nor scenery. */
    fun cellsStandingAsBlocks(level: ServerLevel, except: Int? = null): Set<BlockPos> =
        StandingCars.of(level).all.filter { it.lineId != except }.flatMapTo(HashSet()) { standing ->
            val line = byId[standing.lineId] ?: return@flatMapTo emptyList()
            bodyOf(line, level).blocks.keys.map(standing.squared::worldOf)
        }

    /**
     * The car on line [id] braked to a halt with its throttle at [notch], against the way it was going, to set off that way
     * once it stands: at once where it is halted already.
     */
    private fun brakeToSetOffTheOtherWay(id: Int, notch: Int, level: ServerLevel): Boolean {
        halt(id, level, isToStay = false)
        val braking = byId[id] ?: return false
        keep(braking.copy(throttle = notch))
        if (braking.isAtRest(level.gameTime.toDouble())) setOffAtTheThrottle(id, level)
        return true
    }

    /** The car on line [id], standing, sent the way its throttle points; its throttle back to stop where it cannot go. */
    private fun setOffAtTheThrottle(id: Int, level: ServerLevel) {
        val line = byId[id] ?: return
        if (send(id, level, isBackwards = line.throttle < 0)) return
        byId[id]?.let { keep(settled(it.copy(throttle = 0), level)) }
    }

    /** Whether [line]'s car last went against the way its throttle now points, which a throttle pulled through stop asks. */
    private fun wentAgainstItsThrottle(line: RailLine): Boolean {
        val journey = line.car.journey ?: return false
        val wentBackwards = journey.isOnward != line.car.facesOnward
        return line.throttle != 0 && (line.throttle < 0) != wentBackwards
    }

    /**
     * Sets [lever] on the car on line [id] moving toward [notch] from wherever it stands, the car taking each notch as the lever
     * reaches it. False where it is there already.
     */
    fun moveLever(id: Int, lever: Lever, notch: Int, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val time = level.gameTime
        val from = leverAt(line, lever, time.toDouble())
        val toward = lever.clamped(notch)
        val motion = LeverMotion(from, toward, time, movesTheCar = true).takeUnless { from == toward.toDouble() }
        val isHeadedThereAlready = motion == null && motionOf(line, lever) == null
        if (isHeadedThereAlready) return false
        keep(withMotion(line, lever, motion))
        return true
    }

    /** Moves [lever] on the car on line [id] a notch [by] on from the notch it is at or headed for; false where it can go no further. */
    fun stepLever(id: Int, lever: Lever, by: Int, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val motion = motionOf(line, lever)
        val from = if (motion?.movesTheCar == true) motion.toward else LeverMotion.nearestNotch(lever, leverAt(line, lever, level.gameTime.toDouble()))
        val toward = lever.clamped(from + by)
        return toward != from && moveLever(id, lever, toward, level)
    }

    /** Lets go of [lever] on the car on line [id], which settles into the notch nearest where it is. */
    fun letGoOfLever(id: Int, lever: Lever, level: ServerLevel) {
        val line = byId[id] ?: return
        if (motionOf(line, lever)?.movesTheCar != true) return
        moveLever(id, lever, LeverMotion.nearestNotch(lever, leverAt(line, lever, level.gameTime.toDouble())), level)
    }

    private fun leverAt(line: RailLine, lever: Lever, time: Double): Double = when (lever) {
        Lever.THROTTLE -> line.throttleLeverAt(time)
        Lever.STEERING -> line.steeringLeverAt(time)
    }

    private fun motionOf(line: RailLine, lever: Lever): LeverMotion? = when (lever) {
        Lever.THROTTLE -> line.throttleLever
        Lever.STEERING -> line.steeringLever
    }

    private fun notchOf(line: RailLine, lever: Lever): Int = when (lever) {
        Lever.THROTTLE -> line.throttle
        Lever.STEERING -> line.steering.ordinal
    }

    private fun withMotion(line: RailLine, lever: Lever, motion: LeverMotion?): RailLine = when (lever) {
        Lever.THROTTLE -> line.copy(throttleLever = motion)
        Lever.STEERING -> line.copy(steeringLever = motion)
    }

    /**
     * Each moving lever carried on to [level]'s tick: the car takes each notch a lever that moves it reaches, the click heard; a notch it is refused sends the lever back to the one it has; and a lever that has arrived stands.
     */
    private fun moveLevers(level: ServerLevel) {
        val time = level.gameTime.toDouble()
        for (line in all) {
            for (lever in Lever.entries) {
                val motion = motionOf(line, lever) ?: continue
                val reached = motion.notchReachedAt(lever, time)
                val current = byId[line.id] ?: continue
                val isANewNotch = motion.movesTheCar && reached != null && reached != notchOf(current, lever)
                if (isANewNotch && !takeNotch(line.id, lever, reached, level)) {
                    val taken = byId[line.id] ?: continue
                    val back = LeverMotion(motion.positionAt(lever, time), notchOf(taken, lever), level.gameTime, movesTheCar = false)
                    keep(withMotion(taken, lever, back))
                    continue
                }
                if (motion.isDoneAt(lever, time)) byId[line.id]?.let { keep(withMotion(it, lever, null)) }
            }
        }
    }

    /** The car on line [id] given [notch] of [lever], the click heard; false where it is refused, the riders told where it is held. */
    private fun takeNotch(id: Int, lever: Lever, notch: Int, level: ServerLevel): Boolean {
        val isTaken = when (lever) {
            Lever.THROTTLE -> setThrottle(id, notch, level)
            Lever.STEERING -> {
                steer(id, Steering.entries[notch])
                true
            }
        }
        val line = byId[id] ?: return isTaken
        val isRefusedForBeingHeld = !isTaken && isHeld(line, level)
        val riders = line.seated.mapNotNull { level.getPlayerByUUID(it) as? ServerPlayer }
        if (isRefusedForBeingHeld) riders.forEach { it.sendOverlayMessage(CallButtonBlock.message(HELD_KEY)) }
        val heardAt = bodies[id]?.blockPosition()
        if (isTaken && heardAt != null) level.playSound(null, heardAt, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, NOTCH_CLICK_VOLUME, NOTCH_CLICK_PITCH)
        return isTaken
    }

    /** Sets which way the car on line [id] takes at a switch when nothing routes it. */
    fun steer(id: Int, steering: Steering) {
        val line = byId[id] ?: return
        keep(line.copy(steering = steering))
    }

    /** Sets the most the car on line [id] may go on the journeys it sets off on, or none; false where there is no such line. */
    fun setSpeedLimit(id: Int, limit: SpeedLimit?): Boolean {
        val line = byId[id] ?: return false
        keep(line.copy(speedLimit = limit))
        return true
    }

    /**
     * Moves the throttle of the car on line [id] to [notch], forward above stop and backwards below it: from rest, it sets off
     * that way no faster than the notch allows; on its way, it eases to the notch's speed, where it has room to and no other
     * car would be met; at stop it brakes to a halt; and against the way it is going it brakes, then sets off the other way.
     * False where nothing changed.
     */
    fun setThrottle(id: Int, notch: Int, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val wanted = notch.coerceIn(-THROTTLE_NOTCHES, THROTTLE_NOTCHES)
        if (wanted == line.throttle) return false
        val time = level.gameTime
        if (line.isAtRest(time.toDouble())) {
            if (wanted == 0) {
                keep(line.copy(throttle = 0))
                return line.waiting == null || stop(id, level)
            }
            keep(line.copy(throttle = wanted))
            if (send(id, level, isBackwards = wanted < 0)) return true
            byId[id]?.let { keep(it.copy(throttle = 0)) }
            return false
        }
        val journey = line.car.journey
        val isGoingBackwards = journey != null && journey.isOnward != line.car.facesOnward
        val isAgainstItsWay = wanted != 0 && (wanted < 0) != isGoingBackwards
        if (wanted == 0) {
            keep(line.copy(throttle = 0))
            return stop(id, level)
        }
        if (isAgainstItsWay) return brakeToSetOffTheOtherWay(id, wanted, level)
        val renotched = line.copy(throttle = wanted)
        val carried = renotched.car.carriedOnAt(time, renotched.track, renotched.pace, renotched.journeySpeedLimit) ?: return false
        val changed = renotched.copy(car = carried)
        val isSlower = abs(wanted) < abs(line.throttle) || line.throttle == 0
        if (!isSlower) {
            if (meetsAnother(changed, level)) return false
        }
        keep(changed)
        if (isSlower) brakeThoseBehind(changed, level)
        return true
    }

    /** Sets what the car on line [id] gives way to, its number held within those a priority may have; false where there is no such line. */
    fun setPriority(id: Int, priority: Priority): Boolean {
        val line = byId[id] ?: return false
        keep(line.copy(priority = priority.copy(number = Priority.numberWithin(priority.number))))
        return true
    }

    /**
     * Sets how the orientation of the car on line [id] is set, where it is at rest: by the anchors it crosses, keeping
     * whatever lock it has until one changes it; locked, upright and facing as it does now where it was not locked already;
     * or unlocked. False where it is busy.
     */
    fun setOrientationMode(id: Int, mode: OrientationMode, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val time = level.gameTime.toDouble()
        if (!line.isAtRest(time)) return false
        val now = line.lockNow(time)
        val lock = when (mode) {
            OrientationMode.AUTO -> now
            OrientationMode.LOCKED -> now ?: Lock.upright(line.poseAt(time), line.car.facesOnward)
            OrientationMode.UNLOCKED -> null
        }
        keep(line.copy(orientationMode = mode, lockAlong = LockAlong(lock)))
        return true
    }

    /**
     * Holds the car on line [id] rigid to its rail, or lets it swing out on bends again; false where it is busy, or is not
     * held so that it could swing.
     */
    fun toggleHeldRigid(id: Int, level: ServerLevel): Boolean {
        val line = byId[id] ?: return false
        val couldSwing = line.panelAbilities.canSwing
        if (!couldSwing || !line.isAtRest(level.gameTime.toDouble())) return false
        keep(line.copy(isHeldRigid = !line.isHeldRigid))
        return true
    }

    /** Gives the car on line [id], at rest and just made in place of [before]'s, the settings [before] had, as far as it can have them. */
    fun takeOverSettings(id: Int, before: RailLine, level: ServerLevel) {
        change(id) { line ->
            line.copy(
                priority = before.priority,
                speedLimit = before.speedLimit,
                steering = before.steering,
                isHeldRigid = before.isHeldRigid && line.panelAbilities.canSwing,
            )
        }
        if (before.orientationMode != OrientationMode.AUTO) setOrientationMode(id, before.orientationMode, level)
        if (before.body?.opensDoorsAtDocks == false) toggleDoorsAtDocks(id)
    }

    fun setPace(id: Int, pace: Pace): Boolean = change(id) { it.copy(pace = pace) }

    /** Sets what the panel in [cell] of line [id]'s car carries, as far as the car lets it; false where it has no panel there. */
    fun setPanel(id: Int, cell: BlockPos, panel: PanelLayout): Boolean {
        val line = byId[id] ?: return false
        val body = line.body ?: return false
        if (body.panels.none { it.cell == cell }) return false
        val level = levelServed ?: return false
        val panels = body.panels.map { if (it.cell == cell) LinePanel(cell, panel.tidied(abilitiesOf(line, level))) else it }
        keep(line.copy(body = body.copy(panels = panels)))
        return true
    }

    /** Notes that [rider] sits in seat [seat] of line [id]'s car. */
    fun seat(id: Int, rider: UUID, seat: Int): Boolean = change(id) { line ->
        line.copy(takenSeats = line.takenSeats.filter { it.rider != rider && it.seat != seat } + TakenSeat(rider, seat))
    }

    private fun change(id: Int, changed: (RailLine) -> RailLine): Boolean {
        val line = byId[id] ?: return false
        keep(changed(line))
        return true
    }

    private fun keep(line: RailLine) {
        byId[line.id] = withLockPlanned(withLeversFollowing(line))
        if (line.waiting == null) waitedSince.remove(line.id) else waitedSince.computeIfAbsent(line.id) { nextToWait++ }
        changed()
    }

    /**
     * [line] with each lever that its setting moved under, by anything but the lever itself, easing from where it stood to the
     * setting's notch.
     */
    private fun withLeversFollowing(line: RailLine): RailLine {
        val before = byId[line.id] ?: return line
        val time = levelServed?.gameTime ?: return line
        return Lever.entries.fold(line) { following, lever ->
            val motion = motionOf(following, lever)
            val notch = notchOf(following, lever)
            val isMovedUnder = notch != notchOf(before, lever) && motion == motionOf(before, lever) && motion?.movesTheCar != true
            if (!isMovedUnder) return@fold following
            val from = leverAt(before, lever, time.toDouble())
            val easing = LeverMotion(from, notch, time, movesTheCar = false).takeUnless { from == notch.toDouble() }
            withMotion(following, lever, easing)
        }
    }

    /**
     * [line] with its lock along the way it now goes worked out, where it is not already. It sets off with the lock it was
     * given where it has yet to be worked out, and otherwise with the lock its car has now, as it last stood or went.
     */
    private fun withLockPlanned(line: RailLine): RailLine {
        val isPlanned = line.lockAlong.plannedFor == OrientationBoundaries.plannedFor(line)
        val level = levelServed
        if (isPlanned || level == null) return line
        val isFreshlyGiven = line.lockAlong.plannedFor == null
        val before = byId[line.id] ?: line
        val time = level.gameTime.toDouble()
        val base = if (isFreshlyGiven) line.lockAlong.base else before.lockNow(time)?.carriedOnto(before.car, line.car, time)
        return OrientationBoundaries.planned(line, base, Tracks.of(level).network)
    }

    /**
     * These lines are [level]'s. After a crash its game time may be behind what it was as they were saved, and what is under
     * way in them is moved back with it.
     */
    private fun serve(level: ServerLevel) {
        val isJustOpened = levelServed == null
        levelServed = level
        val wentBackBy = savedAt?.minus(level.gameTime) ?: return
        if (!isJustOpened || wentBackBy <= 0) return
        byId.replaceAll { _, line -> line.begunSooner(wentBackBy) }
        changed()
    }

    private fun changed() {
        revision++
        setDirty()
    }

    /** Works out the lock along the way of every line kept before its level was known, or read from a save without one. */
    private fun planLocksNotYetPlanned() {
        for (line in all) {
            val planned = withLockPlanned(line)
            if (planned !== line) {
                byId[line.id] = planned
                changed()
            }
        }
    }

    /** Moves each car's body to where its line says it is, standing one wherever that has just been loaded. */
    fun tick(level: ServerLevel) {
        val began = System.nanoTime()
        stressTraffic?.tick(this, level)
        tickLines(level)
        planCosts.tookATick(System.nanoTime() - began)
    }

    private fun tickLines(level: ServerLevel) {
        Tracks.of(level).renewOldStops(level)
        planLocksNotYetPlanned()
        if (revision != bodiesKeptAt) {
            keepBodies(level)
            bodiesKeptAt = revision
        }
        bodies.values.removeIf { it.isRemoved }
        if (level.gameTime % WAITING_TRIED_EVERY == 0L) {
            linePlans.keys.retainAll(byId.keys)
            clearAhead.keys.retainAll(byId.keys)
            cutShort.keys.retainAll(byId.keys)
            cutShortOnTheWayTo.values.removeIf { level.gameTime - it.at > CUT_SHORT_KEPT_FOR }
            standingBodies.keys.retainAll(byId.keys)
            tryTheWaiting(level)
        }
        forgetCarsWithNoBogeyLeft(level)
        workTheDoorsDue(level)
        moveLevers(level)
        val isTimeToLookAhead = level.gameTime % LOOKED_AHEAD_EVERY == 0L
        for (seen in all) {
            val carried = carriedOn(seen, level)
            if (carried != null) keep(carried)
            val hasEndedItsWay = carried != null && carried.bound == null && carried.crossing == null && seen.bound != null
            if (carried != null && hasEndedItsWay) brakeThoseBehind(carried, level)
            val stopped = if (isTimeToLookAhead) stoppedShort(carried ?: seen, level) else null
            if (stopped != null) {
                keep(stopped)
                brakeThoseBehind(stopped, level)
            }
            val moved = stopped ?: carried ?: seen
            val hasEndedItsJourney = moved.throttle != 0 && moved.waiting == null && moved.isAtRest(level.gameTime.toDouble())
            if (hasEndedItsJourney && wentAgainstItsThrottle(moved)) setOffAtTheThrottle(moved.id, level)
            if (hasEndedItsJourney && !wentAgainstItsThrottle(moved)) keep(moved.copy(throttle = 0))
            val line = byId[moved.id] ?: moved
            val pose = line.poseAt(level.gameTime.toDouble())
            val body = bodies[line.id] ?: standBody(line, pose, level)
            if (body != null) moveBody(body, pose, level)
            noteSeated(line, bodies[line.id], pose, level)
            setDownWhereSquare(line, pose, level)
            tellWhereCutShort(line, level)
        }
        haltWhereCarsWouldTouch(level)
        bodies.filterKeys { it !in byId }.values.forEach(RailCar::discard)
        StandingCars.of(level).all.filter { it.lineId !in byId }.forEach { StandingCars.of(level).forget(it.lineId) }
        tellDocksStoodAt(level)
        savedTogether.tick(level)
        StandingRiders.of(level).tick(this, level)
    }

    /**
     * Each car standing as blocks whose every bogey has been broken: no car any more, its blocks left as they are and its line
     * gone. One with no block there at all, and none seen since the level opened, was lost to a crash, and is let go of here to
     * be set down again from its body.
     */
    private fun forgetCarsWithNoBogeyLeft(level: ServerLevel) {
        val standingCars = StandingCars.of(level)
        for (standing in standingCars.all.toList()) {
            val line = byId[standing.lineId] ?: continue
            val body = bodyOf(line, level)
            val isLoaded = body.bogeys.keys.all { level.isLoaded(standing.squared.worldOf(it)) }
            if (!isLoaded) continue
            if (standing.squared.isStandingIn(level, body)) {
                seenStanding += line.id
                continue
            }
            val isStillLoading = body.blocks.keys.any { !level.isLoaded(standing.squared.worldOf(it)) }
            if (line.id !in seenStanding && isStillLoading) continue
            if (line.id !in seenStanding && isWhollyGone(standing, body, level)) {
                Constants.LOG.warn("The car on line {} was not where it was saved standing, at {}, and is set down there again", line.id, standing.squared.origin.toShortString())
                standingCars.forget(line.id)
                continue
            }
            val finding = CarsAsBlocks.find(standing, body, level)
            val hasNoBogeyLeft = finding is CarsAsBlocks.Refused && finding.reason == NO_BOGEY_LEFT
            if (!hasNoBogeyLeft) continue
            tellNear(line, level, "no_longer_a_car")
            standingCars.forget(line.id)
            remove(line.id)
        }
    }

    /** Whether none of [body]'s blocks is where [standing] has it. */
    private fun isWhollyGone(standing: StandingCar, body: CarBody, level: ServerLevel): Boolean =
        body.blocks.all { (cell, state) -> CarriedBlocks.stateAt(level, standing.squared.worldOf(cell)).block != state.block }

    /** The car of the line numbered [line], where it stands in the world. */
    fun carOn(line: Int): RailCar? = bodies[line]?.takeUnless { it.isRemoved }

    private fun standBody(line: RailLine, pose: CarPose, level: ServerLevel): RailCar? {
        if (!isLoadedAt(pose, level)) return null
        val body = LocomotionContent.RAIL_CAR.create(level, EntitySpawnReason.LOAD) ?: return null
        body.lineId = line.id
        body.hang(pose)
        if (!level.addFreshEntity(body)) return null
        bodies[line.id] = body
        return body
    }

    /** A car with a player in it goes on over ground still being loaded; an empty one leaves its body behind. */
    private fun moveBody(body: RailCar, pose: CarPose, level: ServerLevel) {
        val carriesAPlayer = body.passengers.any { it is ServerPlayer }
        if (!carriesAPlayer && !isLoadedAt(pose, level)) {
            bodies.remove(body.lineId)
            body.discard()
            return
        }
        body.hang(pose)
        body.passengers.forEach(body::positionRider)
    }

    private fun isLoadedAt(pose: CarPose, level: ServerLevel) = level.isPositionEntityTicking(BlockPos.containing(pose.heldAt))

    /**
     * Remembers who sits in [line]'s car. Whoever logs out of it still does, and is seated again where it has got to by
     * the time they are back.
     */
    private fun noteSeated(line: RailLine, body: RailCar?, pose: CarPose, level: ServerLevel) {
        val riding = body?.passengers.orEmpty().filterIsInstance<ServerPlayer>().map { it.uuid }
        val stillSeated = line.seated.filter { it !in riding && isStillSeated(it, line, body, pose, level) }
        away.removeAll(riding.toSet())
        away.addAll(stillSeated)
        val seated = riding + stillSeated
        if (seated == line.seated) return
        val takenSeats = line.takenSeats.filter { it.rider in seated }
        if (takenSeats == line.takenSeats) {
            byId[line.id] = line.copy(seated = seated)
            setDirty()
        } else {
            keep(line.copy(seated = seated, takenSeats = takenSeats))
        }
    }

    /** Whether [seated], who is not riding, has only logged out, or is back and not yet in [body], the car on [line]. */
    private fun isStillSeated(seated: UUID, line: RailLine, body: RailCar?, pose: CarPose, level: ServerLevel): Boolean {
        val player = level.server.playerList.getPlayer(seated) ?: return true
        val hasGotOut = seated !in away || player.level() !== level || !player.isAlive
        if (hasGotOut) return false
        if (body != null) return !player.startRiding(body, true, false)
        val seatAt = line.seatOf(seated)?.let { bodyOf(line, level).seats.getOrNull(it) } ?: bodyOf(line, level).seats.firstOrNull()
        val seat = pose.placeFromFloor(seatAt?.at ?: Vec3.ZERO)
        player.teleportTo(seat.x, seat.y, seat.z)
        player.resetFallDistance()
        return true
    }

    companion object {
        /** How near a dock a car at rest must stand to be at it, in blocks: half a block over, and a little more. */
        private const val AT_A_DOCK = 0.75

        /** How far past either end of a span a car still stands on it, in blocks. */
        private const val UNDER_IT_WITHIN = 0.01

        /** How near the end of a leg a car must stand to cross the transfer there, in blocks. */
        private const val AT_THE_END = 0.5

        private const val HALF_A_BLOCK = 0.5

        /** Why a car with no bogey left cannot leave: it is no longer a car. */
        private const val NO_BOGEY_LEFT = "no_bogey"

        /** How far beyond a stop a car must be to count as past it, so one sent from a stop leaves for the next. */
        private const val PAST_A_STOP = 0.5

        /** A run shorter than this, in blocks, is not begun. */
        private const val NOT_WORTH_SETTING_OFF = 0.25

        /** How often a moving car looks ahead for a block in its way, in ticks, and how far past its stopping it looks, in blocks. */
        private const val LOOKED_AHEAD_EVERY = 2L

        /** What a rider is told of a car held at its dock. */
        const val HELD_KEY = "car_held"

        /** What is told of a car with too many bogeys for a bend, by key. */
        private const val CANNOT_BEND_KEY = "cannot_bend"
        private const val NOTCH_CLICK_VOLUME = 0.3f
        private const val NOTCH_CLICK_PITCH = 0.9f

        /** How often a car waiting has those at rest in its way asked to make way, in ticks: a whole number of retries. */
        private const val MAKE_WAY_TRIED_EVERY = 20L

        /** How far nearer its dock a holding dock must be for a car to go there to wait, in blocks. */
        private const val HOLDING_DOCK_NEARER_BY = 8.0

        /** How many holding docks nearer its dock a car tries to reach, nearest first. */
        private const val HOLDING_DOCKS_TRIED = 4

        /** The longest a car takes to brake to a place it stands square, as a multiple of its pace's stop. */
        private const val LONGEST_STOP = 2.0

        /** How near a car made to stop sooner must be to where and how fast it was, for it not to jump. */
        private const val SAME_RUN = 0.01

        /** How loud and how low the knock of two cars meeting is. */
        private const val KNOCK_VOLUME = 0.6f
        private const val KNOCK_PITCH = 0.6f
        private const val HALF = 0.5

        /** How long a car stands at its dock before its doors open, in ticks: past when clients draw its blocks and not its body. */
        private const val DOORS_OPEN_AFTER = 6L

        /** How long after leaving a car's doors shut, in ticks. */
        private const val DOORS_SHUT_AFTER = 2L

        /** How often a car waiting for its way to clear looks again, in ticks. */
        private const val WAITING_TRIED_EVERY = 20L
        private const val LOOKED_PAST_STOPPING = 2.0

        /** How near a car that cannot leave a player must be to be told why, in blocks. */
        private const val TOLD_WITHIN = 24.0

        /** How long what stopped a car on its way to a dock is kept for the buttons that called it, in ticks. */
        private const val CUT_SHORT_KEPT_FOR = 40L

        /** How near where it turned round at a dock a car must still stand to be standing at that dock, in blocks. */
        private const val STILL_WHERE_IT_TURNED = 1.0e-3

        private const val SAME_PLACE = 1.0e-4

        private val CODEC: Codec<RailLines> = RecordCodecBuilder.create { instance ->
            instance.group(
                RailLine.CODEC.listOf().fieldOf("lines").forGetter(RailLines::all),
                Codec.LONG.optionalFieldOf("saved_at").forGetter { Optional.ofNullable(it.levelServed?.gameTime) },
            ).apply(instance) { lines, savedAt -> RailLines(lines.filter { it.legs.isNotEmpty() }, savedAt.orElse(null)) }
        }

        private val TYPE: SavedDataType<RailLines> =
            SavedDataType(Locomotion.id("lines"), { RailLines(emptyList()) }, CODEC, DataFixTypes.LEVEL)

        /** The lines of [level], which they keep, to work out locks against its track. */
        fun of(level: ServerLevel): RailLines = level.dataStorage.computeIfAbsent(TYPE).also { it.serve(level) }
    }
}
