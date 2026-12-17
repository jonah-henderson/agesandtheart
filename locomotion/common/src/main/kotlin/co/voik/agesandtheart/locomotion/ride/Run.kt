package co.voik.agesandtheart.locomotion.ride

/**
 * How far along a run of [length] blocks at [pace] a car is at each moment, and how fast, with every change of speed eased
 * at both ends so nothing starts or stops with a jolt. A run too short for the whole pace reaches as much of it as it can.
 */
class Run(val length: Double, pace: Pace) {

    /** A stretch of the run over which speed goes from [from] to [to]. */
    private class Stretch(val ticks: Double, val from: Double, val to: Double) {
        val distance = ticks * (from + to) / 2

        fun speedAt(tick: Double): Double = eased(tick / ticks).let { from + (to - from) * it }

        /** [speedAt] summed from the stretch's beginning. */
        fun distanceAt(tick: Double): Double {
            val share = tick / ticks
            return ticks * (from * share + (to - from) * share * share * share * (1 - share / 2))
        }
    }

    private val stretches: List<Stretch> = run {
        val top = greatestSpeedWithin(length, pace)
        val changes = changesAt(top, pace)
        val heldFor = (length - changes.sumOf { it.distance }) / top
        val stop = changes.last()
        changes.dropLast(1) + Stretch(heldFor.coerceAtLeast(0.0), top, top) + stop
    }.filter { it.ticks > 0 }

    /** How long the run takes. */
    val ticks: Double = stretches.sumOf { it.ticks }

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
        if (tick <= 0) return 0.0
        var left = tick
        for (stretch in stretches) {
            if (left < stretch.ticks) return stretch.speedAt(left)
            left -= stretch.ticks
        }
        return 0.0
    }

    private companion object {
        const val HALVINGS = 40

        /** Every change of speed in a run at [pace] that goes no faster than [top], the stop last. */
        fun changesAt(top: Double, pace: Pace): List<Stretch> {
            val creep = minOf(pace.creepSpeed, top)
            return listOf(
                Stretch(pace.setOffTicks, 0.0, creep),
                Stretch(pace.creepTicks, creep, creep),
                Stretch(pace.pullTicks, creep, top),
                Stretch(pace.stopTicks, top, 0.0),
            )
        }

        fun greatestSpeedWithin(length: Double, pace: Pace): Double {
            fun isReachedWithin(top: Double) = changesAt(top, pace).sumOf { it.distance } <= length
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
