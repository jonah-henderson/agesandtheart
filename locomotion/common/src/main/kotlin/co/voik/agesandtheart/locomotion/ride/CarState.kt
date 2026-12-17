package co.voik.agesandtheart.locomotion.ride

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import java.util.Optional
import kotlin.math.abs

/** A car's run from [from] to [to], distances along its track, that set off at [departed], a level's game time. */
data class Journey(val from: Double, val to: Double, val departed: Long, val pace: Pace) {
    private val run: Run by lazy { Run(abs(to - from), pace) }

    fun distanceAt(time: Double): Double {
        val gone = run.distanceAt(time - departed)
        return if (to >= from) from + gone else from - gone
    }

    fun speedAt(time: Double): Double = run.speedAt(time - departed)

    fun isOverBy(time: Double): Boolean = time - departed >= run.ticks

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
 * What a car on a track is doing: the last [journey] it was sent on, if any, or else standing at the track's beginning; and
 * which way it faces, onward along the track where [facesOnward], having last begun turning round at [turnedAt]. Where it is
 * at any moment follows from this alone.
 */
data class CarState(val journey: Journey? = null, val facesOnward: Boolean = true, val turnedAt: Long? = null) {

    fun distanceAt(time: Double): Double = journey?.distanceAt(time) ?: 0.0

    fun speedAt(time: Double): Double = journey?.speedAt(time) ?: 0.0

    /** How far it is turned round from facing onward, as a share of half a turn. */
    fun turnedRoundAt(time: Double): Double {
        val turned = turnedAt?.let { eased((time - it) / TURN_TICKS) } ?: 1.0
        return if (facesOnward) 1 - turned else turned
    }

    fun isAtRest(time: Double): Boolean {
        val hasArrived = journey == null || journey.isOverBy(time)
        val hasTurned = turnedAt == null || time - turnedAt >= TURN_TICKS
        return hasArrived && hasTurned
    }

    /** Sent the way it faces along a track [length] long, or null where it is busy or at the end it faces. */
    fun sent(time: Long, length: Double, pace: Pace): CarState? {
        val from = distanceAt(time.toDouble())
        val to = if (facesOnward) length else 0.0
        val isThereAlready = abs(to - from) < NEAR_ENOUGH
        if (!isAtRest(time.toDouble()) || isThereAlready) return null
        return copy(journey = Journey(from, to, time, pace))
    }

    /** Turning right round where it stands, or null where it is busy. */
    fun turnedRound(time: Long): CarState? =
        if (isAtRest(time.toDouble())) copy(facesOnward = !facesOnward, turnedAt = time) else null

    companion object {
        /** How long a car takes to turn right round. */
        const val TURN_TICKS = 50.0
        private const val NEAR_ENOUGH = 0.01

        val CODEC: Codec<CarState> = RecordCodecBuilder.create { instance ->
            instance.group(
                Journey.CODEC.optionalFieldOf("journey").forGetter { Optional.ofNullable(it.journey) },
                Codec.BOOL.fieldOf("faces_onward").forGetter(CarState::facesOnward),
                Codec.LONG.optionalFieldOf("turned_at").forGetter { Optional.ofNullable(it.turnedAt) },
            ).apply(instance) { journey, facesOnward, turnedAt -> CarState(journey.orElse(null), facesOnward, turnedAt.orElse(null)) }
        }
    }
}
