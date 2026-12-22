package co.voik.agesandtheart.locomotion.ride

import kotlin.math.floor
import kotlin.math.sqrt

/** How steeply the way climbs at each distance along a run, as rise per block travelled: negative where it falls. */
fun interface Climb {
    fun at(distance: Double): Double

    companion object {
        val LEVEL = Climb { 0.0 }
    }
}

/** How far a car has gone at each moment since it set off on a stretch, and how fast, until it stops after [ticks]. */
interface Motion {
    val ticks: Double

    fun distanceAt(tick: Double): Double

    fun speedAt(tick: Double): Double
}

/**
 * A car already moving at [speed] brought to rest in exactly [length] blocks: the brakes come on gently and the car eases to a
 * stop, as smoothly as the distance allows. Gravity is not felt, the brakes being so much the stronger.
 */
class Braking(val length: Double, val speed: Double) : Motion {
    override val ticks: Double = if (speed > 0) 2 * length / speed else 0.0

    override fun distanceAt(tick: Double): Double {
        if (tick <= 0) return 0.0
        if (tick >= ticks) return length
        val share = tick / ticks
        return speed * ticks * (share - share * share * share + share * share * share * share / 2)
    }

    override fun speedAt(tick: Double): Double = if (tick <= 0 || tick >= ticks) 0.0 else speed * (1 - eased(tick / ticks))
}

/**
 * How far along a run of [length] blocks at [pace] a car is at each moment, and how fast, never faster than [speedLimit] blocks
 * a tick where there is one.
 *
 * On the level it keeps to the pace's [Schedule]. On a slope gravity speeds the schedule up or holds it back, and the
 * motor wins it back as the pace says, so a car runs faster downhill and slower uphill and still stops exactly at the end.
 * Coming up to the stop it eases back onto the schedule, and the stop keeps the schedule's own time, the brakes being so much
 * stronger than gravity, so the end of a long fall is braked no harder than the end of a level run.
 * The whole run is worked out at once, the same on every side, from nothing but the pace and the way.
 */
class Run(val length: Double, pace: Pace, climb: Climb = Climb.LEVEL, speedLimit: Double? = null, startingSpeed: Double? = null) : Motion {
    private val schedule = Schedule(length, pace, speedLimit, startingSpeed)

    /** At each step of time, how far through the schedule the car is, and how fast it is going through it. */
    private val throughSchedule: DoubleArray
    private val scheduleRates: DoubleArray

    /** How long the run takes. */
    override val ticks: Double

    init {
        val through = mutableListOf(0.0)
        val rates = mutableListOf(1.0)
        val feelsGravity = pace.regainsSpeedIn > 0
        var aheadOfSchedule = 0.0
        while (through.size < 2 || through.last() < schedule.ticks) {
            if (feelsGravity) {
                val pulled = -GRAVITY / pace.topSpeed * climb.at(schedule.distanceAt(through.last()))
                val regained = -aheadOfSchedule / pace.regainsSpeedIn
                aheadOfSchedule += (pulled + regained) * STEP
            }
            // The rate is reached at the end of the step, so the limit is held where the step ends.
            val fastestRate = fastestRateAt(through.last() + rates.last() * STEP, speedLimit)
            val rate = (1 + aheadOfSchedule * offScheduleKept(through.last(), pace)).coerceIn(SLOWEST_RATE, fastestRate)
            through += through.last() + (rates.last() + rate) / 2 * STEP
            rates += rate
        }
        throughSchedule = through.toDoubleArray()
        scheduleRates = rates.toDoubleArray()
        ticks = (throughSchedule.size - 2) * STEP + timeIntoStepAt(throughSchedule.size - 2, schedule.ticks)
    }

    override fun distanceAt(tick: Double): Double = when {
        tick <= 0 -> 0.0
        tick >= ticks -> length
        else -> schedule.distanceAt(scheduleAt(tick))
    }

    /** The fastest a slope may make a car keep to its schedule [through] it, so that it goes no faster than [speedLimit]. */
    private fun fastestRateAt(through: Double, speedLimit: Double?): Double {
        if (speedLimit == null) return FASTEST_RATE
        val scheduled = schedule.speedAt(through)
        if (scheduled <= 0) return FASTEST_RATE
        return (speedLimit / scheduled).coerceIn(1.0, FASTEST_RATE)
    }

    /** How much of its lead or lag on the schedule a car [through] it keeps: all of it, easing to none by the stop. */
    private fun offScheduleKept(through: Double, pace: Pace): Double {
        val easingFrom = schedule.stopBeginsAt - pace.stopTicks
        return 1 - eased((through - easingFrom) / pace.stopTicks)
    }

    override fun speedAt(tick: Double): Double = when {
        tick < 0 || tick >= ticks -> 0.0
        else -> schedule.speedAt(scheduleAt(tick)) * rateAt(tick)
    }

    /** How far through the schedule it is at [tick]: its rate changes evenly over each step. */
    private fun scheduleAt(tick: Double): Double {
        val step = stepAt(tick)
        val into = tick - step * STEP
        val rate = scheduleRates[step]
        val rateChange = (scheduleRates[step + 1] - rate) / STEP
        return throughSchedule[step] + rate * into + rateChange * into * into / 2
    }

    private fun rateAt(tick: Double): Double {
        val step = stepAt(tick)
        val share = (tick - step * STEP) / STEP
        return scheduleRates[step] + (scheduleRates[step + 1] - scheduleRates[step]) * share
    }

    private fun stepAt(tick: Double): Int = floor(tick / STEP).toInt().coerceIn(0, throughSchedule.size - 2)

    /** How far into [step] it reaches [through] in the schedule. */
    private fun timeIntoStepAt(step: Int, through: Double): Double {
        val rate = scheduleRates[step]
        val halfRateChange = (scheduleRates[step + 1] - rate) / STEP / 2
        val left = through - throughSchedule[step]
        if (halfRateChange == 0.0) return left / rate
        return (-rate + sqrt(rate * rate + 4 * halfRateChange * left)) / (2 * halfRateChange)
    }

    companion object {
        /** Whether a car already going [startingSpeed] has room in [length] blocks to carry on at [pace] and stop at the end. */
        fun hasRoomToCarryOn(length: Double, pace: Pace, startingSpeed: Double): Boolean = Schedule.hasRoomFor(length, pace, startingSpeed)

        /** The pull of gravity, in blocks a tick a tick: Earth's. */
        const val GRAVITY = 0.0245

        /** How finely a run is worked out, in ticks. */
        private const val STEP = 0.25

        /** The slowest and fastest a slope can make a car keep to its schedule. */
        private const val SLOWEST_RATE = 0.3
        private const val FASTEST_RATE = 3.0
    }
}

/**
 * A run of [length] blocks at [pace] on the level, its top speed no more than [speedLimit] where there is one, every change of
 * speed eased at both ends so nothing starts or stops with a jolt, as far as the pace's suddenness lets it: a sudden one
 * changes at a steady rate, begun and ended at once. A run too short for the whole pace reaches as much of it as it can. One
 * begun already going [startingSpeed] eases from it to its top speed, faster or slower, rather than setting off.
 */
private class Schedule(val length: Double, pace: Pace, speedLimit: Double?, startingSpeed: Double? = null) {

    /**
     * A stretch of the run over which speed goes from [from] to [to], eased at both ends, or as [suddenness] says at a steady
     * rate instead; covering as much ground either way.
     */
    private class Stretch(val ticks: Double, val from: Double, val to: Double, val suddenness: Double) {
        val distance = ticks * (from + to) / 2

        fun speedAt(tick: Double): Double {
            val share = (tick / ticks).coerceIn(0.0, 1.0)
            val changed = eased(share) * (1 - suddenness) + share * suddenness
            return from + (to - from) * changed
        }

        /** [speedAt] summed from the stretch's beginning. */
        fun distanceAt(tick: Double): Double {
            val share = tick / ticks
            val easedSum = share * share * share * (1 - share / 2)
            val steadySum = share * share / 2
            return ticks * (from * share + (to - from) * (easedSum * (1 - suddenness) + steadySum * suddenness))
        }
    }

    private val stretches: List<Stretch> = run {
        val top = minOf(greatestSpeedWithin(length, pace, startingSpeed), speedLimit ?: Double.MAX_VALUE)
        val changes = changesAt(top, pace, startingSpeed)
        val heldFor = (length - changes.sumOf { it.distance }) / top
        val stop = changes.last()
        changes.dropLast(1) + Stretch(heldFor.coerceAtLeast(0.0), top, top, pace.suddenness) + stop
    }.filter { it.ticks > 0 }

    val ticks: Double = stretches.sumOf { it.ticks }

    /** When in the schedule its stop begins. */
    val stopBeginsAt: Double = ticks - stretches.last().ticks

    fun distanceAt(tick: Double): Double {
        if (tick <= 0) return 0.0
        var (left, gone) = tick to 0.0
        for (stretch in stretches) {
            if (left < stretch.ticks) return gone + stretch.distanceAt(left)
            left -= stretch.ticks
            gone += stretch.distance
        }
        return length
    }

    fun speedAt(tick: Double): Double {
        if (tick < 0) return 0.0
        var left = tick
        for (stretch in stretches) {
            if (left < stretch.ticks) return stretch.speedAt(left)
            left -= stretch.ticks
        }
        return 0.0
    }

    companion object {
        private const val HALVINGS = 40

        /** The least time a car already moving takes to change its speed, so a small change is eased too. */
        private const val SHORTEST_CHANGE = 5.0

        fun hasRoomFor(length: Double, pace: Pace, startingSpeed: Double): Boolean =
            changesAt(0.0, pace, startingSpeed).sumOf { it.distance } <= length

        /**
         * Every change of speed in a run at [pace] that goes no faster than [top], the stop last: from rest, setting off,
         * creeping and pulling up to it; or, already going [startingSpeed], easing to it in as long as the pace takes to
         * pull through as much speed.
         */
        private fun changesAt(top: Double, pace: Pace, startingSpeed: Double? = null): List<Stretch> {
            if (startingSpeed != null && startingSpeed > 0) {
                val pullsBy = (pace.topSpeed - pace.creepSpeed).coerceAtLeast(1.0e-6)
                val changeTicks = (pace.pullTicks * kotlin.math.abs(top - startingSpeed) / pullsBy).coerceAtLeast(SHORTEST_CHANGE)
                return listOf(Stretch(changeTicks, startingSpeed, top, pace.suddenness), Stretch(pace.stopTicks, top, 0.0, pace.suddenness))
            }
            val creep = minOf(pace.creepSpeed, top)
            return listOf(
                Stretch(pace.setOffTicks, 0.0, creep, pace.suddenness),
                Stretch(pace.creepTicks, creep, creep, pace.suddenness),
                Stretch(pace.pullTicks, creep, top, pace.suddenness),
                Stretch(pace.stopTicks, top, 0.0, pace.suddenness),
            )
        }

        private fun greatestSpeedWithin(length: Double, pace: Pace, startingSpeed: Double?): Double {
            fun isReachedWithin(top: Double) = changesAt(top, pace, startingSpeed).sumOf { it.distance } <= length
            if (isReachedWithin(pace.topSpeed)) return pace.topSpeed
            var (slow, fast) = 0.0 to pace.topSpeed
            repeat(HALVINGS) {
                val middle = (slow + fast) / 2
                if (isReachedWithin(middle)) slow = middle else fast = middle
            }
            return slow
        }
    }
}

/** From 0 to 1 as [share] does, slow at either end. */
fun eased(share: Double): Double = share.coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }
