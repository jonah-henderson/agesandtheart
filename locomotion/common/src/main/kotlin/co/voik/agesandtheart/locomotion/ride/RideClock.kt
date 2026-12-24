package co.voik.agesandtheart.locomotion.ride

import kotlin.math.abs

/**
 * The time a client draws rides by. The server corrects a client's game time about once a second, a tick or more at a
 * jump; this runs on evenly and closes on the corrected time little by little, so a car never lurches for it.
 */
class RideClock {
    var time: Double = 0.0
        private set

    /** What [time] was a tick ago. */
    var before: Double = 0.0
        private set

    /** How many times it has ticked. */
    var ticks: Long = 0L
        private set

    private var isSet = false

    /** The time [partialTicks] of the way from [before] to [time]. */
    fun timeAt(partialTicks: Float): Double = before + (time - before) * partialTicks

    /** A client tick on, the level's game time now [gameTime]. */
    fun tick(gameTime: Long) {
        ticks++
        before = time
        val behindBy = gameTime - (time + 1)
        if (!isSet || abs(behindBy) > TOO_FAR_OUT) {
            time = gameTime.toDouble()
            before = time
            isSet = true
            return
        }
        time += 1 + (behindBy * CLOSES_BY).coerceIn(-HURRIES_AT_MOST, HURRIES_AT_MOST)
    }

    companion object {
        /** How much of what it is out by is made up each tick, and the most it runs fast or slow meanwhile. */
        private const val CLOSES_BY = 0.02
        private const val HURRIES_AT_MOST = 0.5

        /** Farther out than this, in ticks, it is set straight at once: a level just joined, or a server that stopped. */
        const val TOO_FAR_OUT = 40.0
    }
}
