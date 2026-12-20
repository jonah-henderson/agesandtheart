package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Journey
import kotlin.math.abs
import kotlin.math.ceil

/** Where a car is held on a line: [at] blocks along leg [leg], and [stopsBy], where it would come to rest braking now. */
data class HeldPlace(val leg: Int, val at: Double, val stopsBy: Double = at)

/**
 * Where a car will be, worked out as the line carries it on: along each leg to its end, across to the next, and on to
 * where it is bound, each stage begun on the tick after the last one ends, as the line ticks. Blocks come into its way are
 * not foreseen, so a car can stop short of its forecast, never pass it.
 */
class LineForecast private constructor(private val stages: List<Stage>) {
    /** Where the car is held at [time]: one place, or two while it crosses from one leg to the next. */
    fun placesAt(time: Double): List<HeldPlace> {
        val stage = stages.firstOrNull { time < it.until } ?: stages.lastOrNull() ?: return emptyList()
        val during = stage.line
        val at = minOf(time, stage.until)
        val here = during.car.distanceAt(during.track, at)
        val crossing = during.crossing
        if (crossing != null) return listOf(HeldPlace(during.onLeg, here), HeldPlace(crossing.toLeg, during.arrivedAcross(crossing).car.standingAt))
        val journey = during.car.journey ?: return listOf(HeldPlace(during.onLeg, here))
        val stoppingIn = during.car.speedAt(during.track, at) * during.pace.stopTicks / 2
        val stopsBy = if (journey.isOnward) minOf(here + stoppingIn, journey.to) else maxOf(here - stoppingIn, journey.to)
        return listOf(HeldPlace(during.onLeg, here, stopsBy))
    }

    /** When the car comes to rest where it is bound. */
    val restsAt: Double get() = stages.lastOrNull()?.until ?: Double.NEGATIVE_INFINITY

    /** A stage of a car's way, from [from] until [until]: [line] as it stands through it, along its leg or crossing from it. */
    private class Stage(val line: RailLine, val from: Double, val until: Double)

    companion object {
    private const val AT_THE_END = 1.0e-3

    /** The most stages a forecast goes through, against a line that would never come to rest. */
    private const val MOST_STAGES = 256

    /** [line]'s car forecast from [now]. */
    fun of(line: RailLine, now: Double): LineForecast = LineForecast(if (line.legs.isEmpty()) emptyList() else stagesOf(line, now))

    /** Each stage of [line]'s way from [now], the last ending where it comes to rest. */
    private fun stagesOf(line: RailLine, now: Double): List<Stage> {
        val stages = mutableListOf<Stage>()
        var during = line
        var from = now
        while (stages.size < MOST_STAGES) {
            val crossing = during.crossing
            val endsAt = when {
                crossing != null -> crossing.departed + during.ticksToCross(crossing, from)
                else -> maxOf(during.car.journey?.endsAt(during.track) ?: from, from)
            }
            val until = ceil(endsAt)
            stages += Stage(during, from, until)
            val next = if (crossing != null) {
                during.arrivedAcross(crossing).copy(bound = during.bound)
            } else {
                val arrived = during.car.distanceAt(during.track, until)
                during.copy(car = CarState(facesOnward = during.car.facesOnward, standingAt = arrived))
            }
            val headed = headedOn(next, until)
            if (headed.bound == null && headed.crossing == null && headed.car.journey == null) break
            during = headed
            from = until
        }
        return stages
    }

    /** [line], standing, set off at [time] toward where it is bound as the line would set it off: across, or along its leg. */
    private fun headedOn(line: RailLine, time: Double): RailLine {
        val bound = line.bound ?: return line
        val here = line.car.distanceAt(line.track, time)
        val departed = time.toLong()
        val isSteady = line.mounting.isBeside
        if (bound.leg == line.onLeg) {
            return line.copy(car = line.car.copy(journey = Journey(here, bound.at, departed, line.pace, isSteady = isSteady)), bound = null)
        }
        val isGoingOnward = bound.leg > line.onLeg
        val endOfLeg = if (isGoingOnward) line.track.length else 0.0
        if (abs(here - endOfLeg) < AT_THE_END) return line.copy(crossing = Crossing(line.onLeg + if (isGoingOnward) 1 else -1, departed))
        return line.copy(car = line.car.copy(journey = Journey(here, endOfLeg, departed, line.pace, isSteady = isSteady)))
    }
}
}
