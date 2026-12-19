package co.voik.agesandtheart.locomotion.track

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin

/** Why a span of track cannot be ridden. */
enum class SpanFault(val key: String) {
    /** A bend tighter than a car held at front and back can take. */
    TOO_TIGHT("too_tight"),

    /** A slope steeper than a car is held to. */
    TOO_STEEP("too_steep"),
    ;

    companion object {
        /** The tightest bend, as the radius of the circle it follows, in blocks. */
        const val TIGHTEST_RADIUS = 4.0

        /** The steepest slope, in degrees from level. */
        const val STEEPEST_DEGREES = 50.0

        private const val SAMPLE_LENGTH = 0.5
        private val STEEPEST_RISE = sin(Math.toRadians(STEEPEST_DEGREES))

        /** What is wrong with riding [track], looked at every half block. */
        fun of(track: Track): Set<SpanFault> {
            val samples = ceil(track.length / SAMPLE_LENGTH).toInt().coerceAtLeast(1)
            val step = track.length / samples
            val towards = (0..samples).map { track.towardAt(it * step) }
            val isTooSteep = towards.any { abs(it.y) > STEEPEST_RISE }
            val sharpestBend = towards.zipWithNext { here, next -> next.subtract(here).length() / step }.maxOrNull() ?: 0.0
            val isTooTight = sharpestBend > 1 / TIGHTEST_RADIUS
            return buildSet {
                if (isTooTight) add(TOO_TIGHT)
                if (isTooSteep) add(TOO_STEEP)
            }
        }
    }
}
