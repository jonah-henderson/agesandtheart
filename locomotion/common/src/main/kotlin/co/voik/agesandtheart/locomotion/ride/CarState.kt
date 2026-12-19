package co.voik.agesandtheart.locomotion.ride

import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import java.util.Optional
import kotlin.math.abs

/**
 * A car's run from [from] to [to], distances along its track, that set off at [departed], a level's game time. How it runs
 * follows from these and the track's climbs and falls between them.
 */
data class Journey(val from: Double, val to: Double, val departed: Long, val pace: Pace) {

    /** The run as last worked out, and the track it was worked out on. */
    private var measured: Pair<Track, Run>? = null

    private fun runOn(track: Track): Run {
        measured?.let { (measuredOn, run) -> if (measuredOn === track) return run }
        return Run(abs(to - from), pace, climbOn(track)).also { measured = track to it }
    }

    /** How the way climbs on [track], in the direction it is travelled. */
    private fun climbOn(track: Track): Climb =
        if (isOnward) Climb { gone -> track.towardAt(from + gone).y } else Climb { gone -> -track.towardAt(from - gone).y }

    private val isOnward: Boolean get() = to >= from

    fun distanceAt(track: Track, time: Double): Double {
        val gone = runOn(track).distanceAt(time - departed)
        return if (isOnward) from + gone else from - gone
    }

    fun speedAt(track: Track, time: Double): Double = runOn(track).speedAt(time - departed)

    fun isOverBy(track: Track, time: Double): Boolean = time - departed >= runOn(track).ticks

    companion object {
        val CODEC: Codec<Journey> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.DOUBLE.fieldOf("from").forGetter(Journey::from),
                Codec.DOUBLE.fieldOf("to").forGetter(Journey::to),
                Codec.LONG.fieldOf("departed").forGetter(Journey::departed),
                Pace.CODEC.fieldOf("pace").forGetter(Journey::pace),
            ).apply(instance, ::Journey)
        }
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
        val turned = turnedAt?.let { eased((time - it) / TURN_TICKS) } ?: 1.0
        return if (facesOnward) 1 - turned else turned
    }

    fun isAtRest(track: Track, time: Double): Boolean {
        val hasArrived = journey == null || journey.isOverBy(track, time)
        val hasTurned = turnedAt == null || time - turnedAt >= TURN_TICKS
        return hasArrived && hasTurned
    }

    /** Sent the way it faces along [track], or null where it is busy or at the end it faces. */
    fun sent(time: Long, track: Track, pace: Pace): CarState? {
        val from = distanceAt(track, time.toDouble())
        val to = if (facesOnward) track.length else 0.0
        val isThereAlready = abs(to - from) < NEAR_ENOUGH
        if (!isAtRest(track, time.toDouble()) || isThereAlready) return null
        return copy(journey = Journey(from, to, time, pace))
    }

    /** Turning right round where it stands, or null where it is busy. */
    fun turnedRound(time: Long, track: Track): CarState? =
        if (isAtRest(track, time.toDouble())) copy(facesOnward = !facesOnward, turnedAt = time) else null

    companion object {
        /** How long a car takes to turn right round. */
        const val TURN_TICKS = 50.0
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
