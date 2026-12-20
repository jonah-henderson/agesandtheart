package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.SpanBetween
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A stretch of [span] a car holds, from [from] to [to] blocks along it from its first anchor. */
data class BookedStretch(val span: SpanBetween, val from: Double, val to: Double) {
    fun overlaps(other: BookedStretch): Boolean = span == other.span && from < other.to && other.from < to
}

/**
 * The track a car holds: stretches of spans, and the anchors it holds whole, a junction its body is near, where cars on
 * different spans could meet, and a turntable it is anywhere on, whose whole deck turns.
 */
data class Booking(val stretches: List<BookedStretch>, val anchors: Set<BlockPos>) {
    fun clashesWith(other: Booking): Boolean {
        val sharesAnAnchor = anchors.any { it in other.anchors }
        return sharesAnAnchor || stretches.any { mine -> other.stretches.any(mine::overlaps) }
    }

    companion object {
        val NONE = Booking(emptyList(), emptySet())
    }
}

/**
 * The track a car takes up: the whole of its way from where it is, the body at any place it is forecast to be, and the
 * sections and turntables ahead of it. [CarPlan] puts them together to say whether two cars may both go.
 */
object TrackBookings {
    /** How far either side of its body a car keeps clear, in blocks. */
    private const val CLEARANCE = 0.5

    /** The track the car on [line], built of [body], books at [time] in [network]: where it is, and the whole of its way on. */
    fun of(line: RailLine, body: CarBody, network: TrackNetwork, time: Double): Booking {
        if (line.legs.isEmpty()) return Booking.NONE
        val stretches = mutableListOf<BookedStretch>()
        val anchors = mutableSetOf<BlockPos>()
        for (held in heldAlongEachLeg(line, time)) {
            val reach = reachOf(line, body, held.leg)
            booked(line.legs[held.leg], (held.along.start - reach)..(held.along.endInclusive + reach), reach, network, stretches, anchors)
        }
        return Booking(stretches, anchors)
    }

    /** The track the body of [line]'s car takes up held at [places], as far as where it would stop braking there. */
    fun bodyAt(line: RailLine, body: CarBody, network: TrackNetwork, places: List<HeldPlace>): Booking {
        val stretches = mutableListOf<BookedStretch>()
        val anchors = mutableSetOf<BlockPos>()
        for (place in places) {
            val leg = line.legs.getOrNull(place.leg) ?: continue
            val reach = reachOf(line, body, place.leg)
            val along = (min(place.at, place.stopsBy) - reach)..(max(place.at, place.stopsBy) + reach)
            booked(leg, along, reach, network, stretches, anchors)
        }
        return Booking(stretches, anchors)
    }

    /** Each turntable the car on [line] will run onto or off from [time] on its way, whose deck it turns as it sets off. */
    fun turntablesAhead(line: RailLine, network: TrackNetwork, time: Double): Set<BlockPos> {
        val ahead = mutableSetOf<BlockPos>()
        for (held in heldAlongEachLeg(line, time)) {
            if (held.isOnward == null) continue
            val leg = line.legs[held.leg]
            for ((index, anchor) in leg.route.withIndex()) {
                val isOnTheWay = leg.track.distanceToPoint(index) in held.along
                if (isOnTheWay && network.isATurntable(anchor)) ahead += anchor
            }
        }
        return ahead
    }

    /** The legs the car on [line] will run on from [time], by index: none for a car going nowhere. */
    fun legsAhead(line: RailLine, time: Double): List<Int> = heldAlongEachLeg(line, time).filter { it.isOnward != null }.map { it.leg }

    /**
     * Each section the car on [line] will run through from [time] on its way, named by [TrackSection.key], and whether it
     * runs along it; both, where it runs it each way. None for a car going nowhere.
     */
    fun sectionsAhead(line: RailLine, network: TrackNetwork, time: Double): Map<SpanBetween, Set<Boolean>> {
        val ahead = HashMap<SpanBetween, MutableSet<Boolean>>()
        for (held in heldAlongEachLeg(line, time)) {
            val isOnward = held.isOnward ?: continue
            val leg = line.legs[held.leg]
            for (index in 0..<leg.route.lastIndex) {
                val starts = leg.track.distanceToPoint(index)
                val ends = leg.track.distanceToPoint(index + 1)
                if (max(held.along.start, starts) >= min(held.along.endInclusive, ends)) continue
                val (from, to) = if (isOnward) leg.route[index] to leg.route[index + 1] else leg.route[index + 1] to leg.route[index]
                val section = network.sections.of(from, to) ?: continue
                ahead.getOrPut(section.key, ::HashSet) += section.runsAlong(from, to)
            }
        }
        return ahead
    }

    /** Where along leg [leg] a car is held while it books it, and which way it goes there: onward, back, or null standing. */
    private data class HeldAlong(val leg: Int, val along: ClosedFloatingPointRange<Double>, val isOnward: Boolean?)

    /**
     * Where along each leg the car is held while it books it: where it is now on the leg it is on, and on to where it is
     * bound, across each leg it will cross and as far as it stops on the last.
     */
    private fun heldAlongEachLeg(line: RailLine, time: Double): List<HeldAlong> {
        val here = line.car.distanceAt(line.track, time)
        val bound = line.bound
        val crossing = line.crossing
        val goesTo = when {
            crossing != null -> here
            bound != null && bound.leg != line.onLeg -> if (bound.leg > line.onLeg) line.track.length else 0.0
            bound != null -> bound.at
            else -> line.car.journey?.to ?: here
        }
        val goesOnHere = when {
            goesTo > here -> true
            goesTo < here -> false
            else -> null
        }
        val held = mutableListOf(HeldAlong(line.onLeg, min(here, goesTo)..max(here, goesTo), goesOnHere))
        val lastLeg = bound?.leg ?: crossing?.toLeg ?: return held
        if (lastLeg == line.onLeg) return held
        val isOnward = lastLeg > line.onLeg
        val legsCrossed = if (isOnward) (line.onLeg + 1)..lastLeg else (line.onLeg - 1) downTo lastLeg
        for (legIndex in legsCrossed) {
            val length = line.legs[legIndex].track.length
            val entry = if (isOnward) 0.0 else length
            val exit = when {
                legIndex != lastLeg -> if (isOnward) length else 0.0
                bound != null -> bound.at
                else -> entry
            }
            held += HeldAlong(legIndex, min(entry, exit)..max(entry, exit), isOnward)
        }
        return held
    }

    /** How far the car's body reaches along the track either way from where it is held on leg [legIndex], clearance included. */
    private fun reachOf(line: RailLine, body: CarBody, legIndex: Int): Double {
        val ends = body.endsAhead(line.holdingFor(line.legs[legIndex].mounting))
        return max(abs(ends.start), abs(ends.endInclusive)) + CLEARANCE
    }

    /** [along], a stretch of [leg]'s track, booked span by span; with each junction within [reach] of it and each turntable it touches. */
    private fun booked(
        leg: Leg,
        along: ClosedFloatingPointRange<Double>,
        reach: Double,
        network: TrackNetwork,
        stretches: MutableList<BookedStretch>,
        anchors: MutableSet<BlockPos>,
    ) {
        val route = leg.route
        for (index in route.indices) {
            val anchorAt = leg.track.distanceToPoint(index)
            val isNear = anchorAt >= along.start - reach && anchorAt <= along.endInclusive + reach
            val anchor = route[index]
            if (isNear && (isAJunction(anchor, network) || network.isATurntable(anchor))) anchors += anchor
        }
        for (index in 0..<route.lastIndex) {
            val starts = leg.track.distanceToPoint(index)
            val ends = leg.track.distanceToPoint(index + 1)
            val from = max(along.start, starts)
            val to = min(along.endInclusive, ends)
            if (from >= to) continue
            val one = route[index]
            val other = route[index + 1]
            val span = SpanBetween.of(one, other)
            val length = ends - starts
            val isRunFromItsFirst = span.first == one
            stretches += if (isRunFromItsFirst) {
                BookedStretch(span, from - starts, to - starts)
            } else {
                BookedStretch(span, length - (to - starts), length - (from - starts))
            }
            if (network.isATurntable(one)) anchors += one
            if (network.isATurntable(other)) anchors += other
        }
    }

    /** Whether [anchor] is a junction: one of its sides holding more than one span. */
    private fun isAJunction(anchor: BlockPos, network: TrackNetwork): Boolean =
        Side.entries.any { side -> network.linksAt(End(anchor, side)).size > 1 }
}

/**
 * What the car on [line], built of [body], means to do from [now]: where it will be, the sections it will run and which
 * way, and the turntables it will turn. Two plans clash where the cars would meet, run a section against each other, or
 * one would turn a deck the other is on or will run onto.
 */
class CarPlan(private val line: RailLine, private val body: CarBody, private val network: TrackNetwork, private val now: Double) {
    private val forecast = LineForecast.of(line, now)
    private val wholeWay by lazy { TrackBookings.of(line, body, network, now) }
    private val sectionsAhead by lazy { TrackBookings.sectionsAhead(line, network, now) }
    private val turntablesAhead by lazy { TrackBookings.turntablesAhead(line, network, now) }
    private val bodyNow by lazy { bodyAt(now) }

    fun clashesWith(other: CarPlan): Boolean = runsAgainst(other) || turnsADeckUnder(other) || other.turnsADeckUnder(this) || bodiesMeet(other)

    /** Whether the two cars' bodies, with the room each needs to stop, would ever take up the same track. */
    fun bodiesMeet(other: CarPlan): Boolean {
        if (!wholeWay.clashesWith(other.wholeWay)) return false
        val lastTick = minOf(maxOf(forecast.restsAt, other.forecast.restsAt), now + MOST_TICKS_LOOKED)
        var time = now
        while (time <= lastTick) {
            if (bodyAt(time).clashesWith(other.bodyAt(time))) return true
            time += 1.0
        }
        return bodyAt(lastTick + 1).clashesWith(other.bodyAt(lastTick + 1))
    }

    private fun bodyAt(time: Double): Booking = TrackBookings.bodyAt(line, body, network, forecast.placesAt(time))

    private fun runsAgainst(other: CarPlan): Boolean = sectionsAhead.any { (section, ways) ->
        val theirs = other.sectionsAhead[section] ?: return@any false
        ways.any { isAlong -> (!isAlong) in theirs }
    }

    private fun turnsADeckUnder(other: CarPlan): Boolean =
        turntablesAhead.any { it in other.turntablesAhead || it in other.bodyNow.anchors }

    private companion object {
        /** The furthest ahead two plans are compared, in ticks. */
        const val MOST_TICKS_LOOKED = 12_000.0
    }
}
