package co.voik.agesandtheart.locomotion

/**
 * What planning cars' ways has cost in a level since it was last reset: the lines' ticks, the checks before a car sets off
 * and the plans compared in them, the windows swept and kept, and the contact pass. [isEfficient] off compares plans tick
 * by tick and keeps neither plans nor windows, for measuring what keeping them saves.
 */
class PlanCosts {
    var isEfficient = true
    var mayRouteRoundBookings = true
    var ticks = 0L
    var tickNanos = 0L
    var longestTickNanos = 0L
    var checks = 0L
    var checkNanos = 0L
    var comparisons = 0L
    var windowsSwept = 0L
    var windowsKept = 0L
    var plansMade = 0L
    var plansKept = 0L
    var contactNanos = 0L
    var departures = 0L
    var yields = 0L
    var tripsToWait = 0L
    var waysMade = 0L

    fun reset() {
        ticks = 0
        tickNanos = 0
        longestTickNanos = 0
        checks = 0
        checkNanos = 0
        comparisons = 0
        windowsSwept = 0
        windowsKept = 0
        plansMade = 0
        plansKept = 0
        contactNanos = 0
        departures = 0
        yields = 0
        tripsToWait = 0
        waysMade = 0
    }

    fun tookATick(nanos: Long) {
        ticks++
        tickNanos += nanos
        longestTickNanos = maxOf(longestTickNanos, nanos)
    }
}
