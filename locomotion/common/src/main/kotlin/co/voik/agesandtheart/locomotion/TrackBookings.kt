package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The span between two anchors, whichever way it is run: [first] the lesser of them as block positions order. */
data class SpanBetween(val first: BlockPos, val second: BlockPos) {
    companion object {
        fun of(one: BlockPos, other: BlockPos): SpanBetween = if (one <= other) SpanBetween(one, other) else SpanBetween(other, one)
    }
}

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
 * What track each car books: where it stands, and while it goes somewhere, the whole of its way there, held as it goes and
 * given back as its body leaves it. A car may set off only where nothing it would book is booked by another.
 */
object TrackBookings {
    /** How far either side of its body a car keeps clear, in blocks. */
    private const val CLEARANCE = 0.5

    /** The track the car on [line], built of [body], books at [time] in [network]. */
    fun of(line: RailLine, body: CarBody, network: TrackNetwork, time: Double): Booking {
        if (line.legs.isEmpty()) return Booking.NONE
        val stretches = mutableListOf<BookedStretch>()
        val anchors = mutableSetOf<BlockPos>()
        for ((legIndex, along) in heldAlongEachLeg(line, time)) {
            val reach = reachOf(line, body, legIndex)
            booked(line.legs[legIndex], (along.start - reach)..(along.endInclusive + reach), reach, network, stretches, anchors)
        }
        return Booking(stretches, anchors)
    }

    /**
     * Where along each leg the car is held while it books it: where it is now on the leg it is on, and on to where it is
     * bound, across each leg it will cross and as far as it stops on the last.
     */
    private fun heldAlongEachLeg(line: RailLine, time: Double): List<Pair<Int, ClosedFloatingPointRange<Double>>> {
        val here = line.car.distanceAt(line.track, time)
        val bound = line.bound
        val crossing = line.crossing
        val goesTo = when {
            crossing != null -> here
            bound != null && bound.leg != line.onLeg -> if (bound.leg > line.onLeg) line.track.length else 0.0
            bound != null -> bound.at
            else -> line.car.journey?.to ?: here
        }
        val held = mutableListOf(line.onLeg to min(here, goesTo)..max(here, goesTo))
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
            held += legIndex to min(entry, exit)..max(entry, exit)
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
