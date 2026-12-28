package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import java.util.Optional
import kotlin.math.abs

/**
 * A car's run from [from] to [to], distances along its track, that set off at [departed], a level's game time. How it runs
 * follows from these and the track's climbs and falls between them, unless it [isSteady], as a lift is, and gravity is not
 * felt; or where it set off already moving at [brakingFrom], it is braking to a stop at [to]. One begun on the way carries
 * on from the journey [before] it, which says where the car was until then.
 */
data class Journey(
    val from: Double,
    val to: Double,
    val departed: Long,
    val pace: Pace,
    val brakingFrom: Double? = null,
    val isSteady: Boolean = false,
    val speedLimit: Double? = null,
    val startingSpeed: Double? = null,
    val before: Journey? = null,
) {

    /** The run as last worked out, and the track it was worked out on. */
    private var measured: Pair<Track, Motion>? = null

    private fun runOn(track: Track): Motion {
        measured?.let { (measuredOn, run) -> if (measuredOn === track) return run }
        val length = abs(to - from)
        val run = if (brakingFrom != null) Braking(length, brakingFrom) else Run(length, pace, if (isSteady) Climb.LEVEL else climbOn(track), speedLimit, startingSpeed)
        return run.also { measured = track to it }
    }

    /** How the way climbs on [track], in the direction it is travelled. */
    private fun climbOn(track: Track): Climb =
        if (isOnward) Climb { gone -> track.towardAt(from + gone).y } else Climb { gone -> -track.towardAt(from - gone).y }

    val isOnward: Boolean get() = to >= from

    fun distanceAt(track: Track, time: Double): Double {
        if (before != null && time < departed) return before.distanceAt(track, time)
        val gone = runOn(track).distanceAt(time - departed)
        return if (isOnward) from + gone else from - gone
    }

    fun speedAt(track: Track, time: Double): Double {
        if (before != null && time < departed) return before.speedAt(track, time)
        return runOn(track).speedAt(time - departed)
    }

    /** It as the journey before one begun at [time]: with what came before it only as far back as is still felt then. */
    fun rememberedAt(time: Long): Journey {
        val hasOutlastedTheOneBefore = time - departed >= REMEMBERED_FOR
        return copy(before = if (hasOutlastedTheOneBefore) null else before?.rememberedAt(time))
    }

    /** It and all before it begun [ticks] sooner. */
    fun begunSooner(ticks: Long): Journey = copy(departed = departed - ticks, before = before?.begunSooner(ticks))

    fun isOverBy(track: Track, time: Double): Boolean = time - departed >= runOn(track).ticks

    /** When it is over, a level's game time. */
    fun endsAt(track: Track): Double = departed + runOn(track).ticks

    companion object {
        /** How long after a change of journey the one before it is kept, in ticks: at least as long as a swinging car feels a bend. */
        const val REMEMBERED_FOR = 60

        val CODEC: Codec<Journey> = Codec.recursive("Journey") { journeyCodec -> RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.DOUBLE.fieldOf("from").forGetter(Journey::from),
                Codec.DOUBLE.fieldOf("to").forGetter(Journey::to),
                Codec.LONG.fieldOf("departed").forGetter(Journey::departed),
                Pace.CODEC.fieldOf("pace").forGetter(Journey::pace),
                Codec.DOUBLE.optionalFieldOf("braking_from").forGetter { Optional.ofNullable(it.brakingFrom) },
                Codec.BOOL.optionalFieldOf("steady", false).forGetter(Journey::isSteady),
                Codec.DOUBLE.optionalFieldOf("speed_limit").forGetter { Optional.ofNullable(it.speedLimit) },
                Codec.DOUBLE.optionalFieldOf("starting_speed").forGetter { Optional.ofNullable(it.startingSpeed) },
                journeyCodec.optionalFieldOf("before").forGetter { Optional.ofNullable(it.before) },
            ).apply(instance) { from, to, departed, pace, brakingFrom, isSteady, speedLimit, startingSpeed, before ->
                Journey(
                    from, to, departed, pace, brakingFrom.orElse(null), isSteady, speedLimit.orElse(null), startingSpeed.orElse(null), before.orElse(null),
                )
            }
        } }
    }
}

/**
 * What a car on a track is doing: the last [journey] it was sent on, if any, or else standing [standingAt] along the track;
 * and which way it faces, onward along the track where [facesOnward], having last begun turning round at [turnedAt]. Where
 * it is at any moment follows from this and its track alone.
 */
data class CarState(
    val journey: Journey? = null,
    val facesOnward: Boolean = true,
    val turnedAt: Long? = null,
    val standingAt: Double = 0.0,
) {

    fun distanceAt(track: Track, time: Double): Double = journey?.distanceAt(track, time) ?: standingAt

    fun speedAt(track: Track, time: Double): Double = journey?.speedAt(track, time) ?: 0.0

    /** How far it is turned round from facing onward, as a share of half a turn. */
    fun turnedRoundAt(time: Double): Double {
        val turned = turningDoneAt(time)
        return if (facesOnward) 1 - turned else turned
    }

    /** How much of its last turn round it has made at [time], from nothing to all of it; all where it has not turned. */
    fun turningDoneAt(time: Double): Double = turnedAt?.let { eased((time - it) / TURN_TICKS) } ?: 1.0

    fun isAtRest(track: Track, time: Double): Boolean {
        val hasArrived = journey == null || journey.isOverBy(track, time)
        val hasTurned = turnedAt == null || time - turnedAt >= TURN_TICKS
        return hasArrived && hasTurned
    }

    /** Sent the way it faces along [track], no faster than [speedLimit] blocks a tick, or null where it is busy or at the end it faces. */
    fun sent(time: Long, track: Track, pace: Pace, speedLimit: Double? = null): CarState? {
        val from = distanceAt(track, time.toDouble())
        val to = if (facesOnward) track.length else 0.0
        val isThereAlready = abs(to - from) < NEAR_ENOUGH
        if (!isAtRest(track, time.toDouble()) || isThereAlready) return null
        return copy(journey = Journey(from, to, time, pace, speedLimit = speedLimit))
    }

    /**
     * Carrying on to where it is going from where it is at [time], easing from its speed then to no faster than [speedLimit]
     * blocks a tick; null where it is not on its way, is braking, or has too little room left to change its speed and stop.
     */
    fun carriedOnAt(time: Long, track: Track, pace: Pace, speedLimit: Double?): CarState? {
        val journey = journey ?: return null
        val isOnItsWay = journey.brakingFrom == null && !journey.isOverBy(track, time.toDouble())
        if (!isOnItsWay) return null
        val here = distanceAt(track, time.toDouble())
        val speed = speedAt(track, time.toDouble())
        if (!Run.hasRoomToCarryOn(abs(journey.to - here), pace, speed)) return null
        val carryingOn = Journey(
            here, journey.to, time, pace,
            isSteady = journey.isSteady, speedLimit = speedLimit, startingSpeed = speed, before = journey.rememberedAt(time),
        )
        return copy(journey = carryingOn)
    }

    /** Braking to a halt from where it is at [time], as sharply as [pace] stops; null where it is not moving. */
    fun stopped(time: Long, track: Track, pace: Pace): CarState? =
        stoppingPlace(time, track, pace)?.let { stoppedShort(time, track, pace, it) }

    /** Where it would come to rest braking from where it is at [time], as sharply as [pace] stops; null where it is not moving. */
    fun stoppingPlace(time: Long, track: Track, pace: Pace): Double? {
        val journey = journey ?: return null
        if (journey.isOverBy(track, time.toDouble())) return null
        val here = distanceAt(track, time.toDouble())
        val stoppingIn = speedAt(track, time.toDouble()) * pace.stopTicks / 2
        return if (journey.isOnward) minOf(here + stoppingIn, journey.to) else maxOf(here - stoppingIn, journey.to)
    }

    /** Easing from rest at [time] to [to], a block or so away along [track], at a crawl. */
    fun settlingTo(time: Long, track: Track, pace: Pace, to: Double): CarState =
        copy(journey = Journey(distanceAt(track, time.toDouble()), to, time, pace, brakingFrom = SETTLING_SPEED))

    /**
     * Sent to [to] along [track] whichever way it faces, steadily where [isSteady] and no faster than [speedLimit] blocks a
     * tick, or null where it is busy or there already.
     */
    fun calledTo(time: Long, track: Track, pace: Pace, to: Double, isSteady: Boolean = false, speedLimit: Double? = null): CarState? {
        val from = distanceAt(track, time.toDouble())
        val isThereAlready = abs(to - from) < NEAR_ENOUGH
        if (!isAtRest(track, time.toDouble()) || isThereAlready) return null
        return copy(journey = Journey(from, to, time, pace, isSteady = isSteady, speedLimit = speedLimit))
    }

    /** Braking from where it is at [time] to a stop at [stopAt], or halted there at once where that is too near to brake for. */
    fun stoppedShort(time: Long, track: Track, pace: Pace, stopAt: Double): CarState {
        val here = distanceAt(track, time.toDouble())
        val speed = speedAt(track, time.toDouble())
        val isTooNearToBrake = abs(stopAt - here) < NEAR_ENOUGH || speed <= 0
        if (isTooNearToBrake) return copy(journey = null, standingAt = here)
        return copy(journey = Journey(here, stopAt, time, pace, brakingFrom = speed, before = journey?.rememberedAt(time)))
    }

    /** Turning right round where it stands, or null where it is busy. */
    fun turnedRound(time: Long, track: Track): CarState? =
        if (isAtRest(track, time.toDouble())) copy(facesOnward = !facesOnward, turnedAt = time) else null

    companion object {
        /** How long a car takes to turn right round. */
        const val TURN_TICKS = 50.0

        /** How fast a car begins to settle, in blocks a tick. */
        private const val SETTLING_SPEED = 0.05
        private const val NEAR_ENOUGH = 0.01

        val CODEC: Codec<CarState> = RecordCodecBuilder.create { instance ->
            instance.group(
                Journey.CODEC.optionalFieldOf("journey").forGetter { Optional.ofNullable(it.journey) },
                Codec.BOOL.fieldOf("faces_onward").forGetter(CarState::facesOnward),
                Codec.LONG.optionalFieldOf("turned_at").forGetter { Optional.ofNullable(it.turnedAt) },
                Codec.DOUBLE.optionalFieldOf("standing_at", 0.0).forGetter(CarState::standingAt),
            ).apply(instance) { journey, facesOnward, turnedAt, standingAt ->
                CarState(journey.orElse(null), facesOnward, turnedAt.orElse(null), standingAt)
            }
        }
    }
}
