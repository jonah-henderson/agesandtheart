package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.SpanBetween
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import kotlin.math.abs
import kotlin.math.ceil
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
}

/** Where along [leg]'s track each of its anchors is, the span each pair of them makes, and which are held whole. */
private class LegAnchors(leg: Leg, network: TrackNetwork) {
    private val route = leg.route
    private val distances = DoubleArray(route.size) { leg.track.distanceToPoint(it) }
    private val spans = route.zipWithNext { one, other -> SpanBetween.of(one, other) }
    private val isHeldWhole = BooleanArray(route.size) { isAJunction(route[it], network) || network.isATurntable(route[it]) }
    private val isATurntable = BooleanArray(route.size) { network.isATurntable(route[it]) }

    /**
     * [along] booked span by span into [stretches]; with each anchor held whole within [reach] of it into [anchors], and
     * where [takesWholeDecks], each turntable at either end of a span it touches.
     */
    fun book(
        along: ClosedFloatingPointRange<Double>,
        reach: Double,
        stretches: MutableList<BookedStretch>,
        anchors: MutableSet<BlockPos>,
        takesWholeDecks: Boolean = true,
    ) {
        if (route.isEmpty()) return
        var index = firstAtOrPast(along.start - reach)
        while (index < route.size && distances[index] <= along.endInclusive + reach) {
            if (isHeldWhole[index]) anchors += route[index]
            index++
        }
        val firstSpan = max(0, firstAtOrPast(along.start) - 1)
        for (spanIndex in firstSpan..<spans.size) {
            val starts = distances[spanIndex]
            val ends = distances[spanIndex + 1]
            if (starts >= along.endInclusive) break
            val from = max(along.start, starts)
            val to = min(along.endInclusive, ends)
            if (from >= to) continue
            val span = spans[spanIndex]
            val length = ends - starts
            val isRunFromItsFirst = span.first == route[spanIndex]
            stretches += if (isRunFromItsFirst) {
                BookedStretch(span, from - starts, to - starts)
            } else {
                BookedStretch(span, length - (to - starts), length - (from - starts))
            }
            if (takesWholeDecks && isATurntable[spanIndex]) anchors += route[spanIndex]
            if (takesWholeDecks && isATurntable[spanIndex + 1]) anchors += route[spanIndex + 1]
        }
    }

    /** Each anchor within [along] that is a turntable's pivot. */
    fun turntablesWithin(along: ClosedFloatingPointRange<Double>): List<BlockPos> =
        route.indices.filter { isATurntable[it] && distances[it] in along }.map(route::get)

    /** The spans [along] runs through, each as its two anchors in the order [isOnward] runs them. */
    fun spansWithin(along: ClosedFloatingPointRange<Double>, isOnward: Boolean): List<Pair<BlockPos, BlockPos>> {
        fun isWithin(spanIndex: Int) = max(along.start, distances[spanIndex]) < min(along.endInclusive, distances[spanIndex + 1])
        return spans.indices.filter(::isWithin).map { if (isOnward) route[it] to route[it + 1] else route[it + 1] to route[it] }
    }

    /** The first anchor at [distance] along or past it. */
    private fun firstAtOrPast(distance: Double): Int {
        var low = 0
        var high = distances.size
        while (low < high) {
            val middle = (low + high) / 2
            if (distances[middle] < distance) low = middle + 1 else high = middle
        }
        return low
    }

    private companion object {
        /** Whether [anchor] is a junction: one of its sides holding more than one span. */
        fun isAJunction(anchor: BlockPos, network: TrackNetwork): Boolean =
            Side.entries.any { side -> network.linksAt(End(anchor, side)).size > 1 }
    }
}

/** Where along leg [leg] a car is held while it books it, and which way it goes there: onward, back, or null standing. */
private data class HeldAlong(val leg: Int, val along: ClosedFloatingPointRange<Double>, val isOnward: Boolean?)

/**
 * What holds of [line]'s car while neither it nor [network] changes: its forecast from [madeAt], where its legs' anchors
 * are, and the track its body sweeps over each window of time it is asked about, kept as it is found.
 */
class LinePlan(val line: RailLine, private val body: CarBody, val network: TrackNetwork, madeAt: Double, val costs: PlanCosts) {
    private val forecast = LineForecast.of(line, madeAt)
    private val legAnchors = arrayOfNulls<LegAnchors>(line.legs.size)
    private val reaches = DoubleArray(line.legs.size) { reachOn(it) }
    private val swept = HashMap<Long, Booking>()

    val restsAt: Double get() = forecast.restsAt

    /** Where the car will come to rest where it is bound. */
    fun restingPlace(): HeldRange? = forecast.heldOver(restsAt, restsAt, withStoppingRoom = false).lastOrNull()

    /**
     * The track the car's body sweeps over from tick [start] for [ticks] ticks, with the room it needs to stop; from [now]
     * where the window began before it, which is not kept, as it changes with [now].
     */
    fun sweptOver(start: Long, ticks: Int, now: Double): Booking {
        val end = (start + ticks).toDouble()
        val isKept = start >= now && costs.isEfficient
        if (!isKept) {
            costs.windowsSwept++
            return booked(forecast.heldOver(maxOf(start.toDouble(), now), maxOf(end, now)))
        }
        if (swept.size > MOST_WINDOWS_KEPT) swept.keys.removeIf { key -> startOf(key) + ticksOf(key) < now }
        val key = keyOf(start, ticks)
        swept[key]?.let {
            costs.windowsKept++
            return it
        }
        costs.windowsSwept++
        return booked(forecast.heldOver(start.toDouble(), end)).also { swept[key] = it }
    }

    /** The track the car's body itself takes up at [time], from its back cell to its front, with nothing kept clear. */
    fun bodyAt(time: Double): Booking {
        val stretches = mutableListOf<BookedStretch>()
        val anchors = mutableSetOf<BlockPos>()
        for (place in forecast.heldOver(time, time, withStoppingRoom = false)) {
            if (place.leg !in line.legs.indices) continue
            val ends = RestingPlaces.endsAlongTheTrack(line, body, place.leg, place.from)
            val along = (place.from + ends.start)..(place.from + ends.endInclusive)
            anchorsOf(place.leg).book(along, 0.0, stretches, anchors, takesWholeDecks = false)
        }
        return Booking(stretches, anchors)
    }

    /** The whole of the car's way from [time]: where it is, and on to where it is bound. */
    fun wholeWayFrom(time: Double): Booking =
        booked(heldAlongEachLeg(time).map { held -> HeldRange(held.leg, held.along.start, held.along.endInclusive) })

    /** Each section the car will run through from [time], named by its key, and whether it runs along it; both, where it runs it each way. */
    fun sectionsAheadFrom(time: Double): Map<SpanBetween, Set<Boolean>> {
        val ahead = HashMap<SpanBetween, MutableSet<Boolean>>()
        for (held in heldAlongEachLeg(time)) {
            val isOnward = held.isOnward ?: continue
            for ((from, to) in anchorsOf(held.leg).spansWithin(held.along, isOnward)) {
                val section = network.sections.of(from, to) ?: continue
                ahead.getOrPut(section.key, ::HashSet) += section.runsAlong(from, to)
            }
        }
        return ahead
    }

    /** Each turntable the car will run onto or off from [time], whose deck it turns as it sets off. */
    fun turntablesAheadFrom(time: Double): Set<BlockPos> =
        heldAlongEachLeg(time).filter { it.isOnward != null }.flatMapTo(mutableSetOf()) { anchorsOf(it.leg).turntablesWithin(it.along) }

    /** The legs the car will run on from [time], by index: none for a car going nowhere. */
    fun legsAheadFrom(time: Double): List<Int> = heldAlongEachLeg(time).filter { it.isOnward != null }.map { it.leg }

    private fun booked(held: List<HeldRange>): Booking {
        val stretches = mutableListOf<BookedStretch>()
        val anchors = mutableSetOf<BlockPos>()
        for (range in held) {
            if (range.leg !in line.legs.indices) continue
            val reach = reaches[range.leg]
            anchorsOf(range.leg).book((range.from - reach)..(range.to + reach), reach, stretches, anchors)
        }
        return Booking(stretches, anchors)
    }

    private fun anchorsOf(legIndex: Int): LegAnchors =
        legAnchors[legIndex] ?: LegAnchors(line.legs[legIndex], network).also { legAnchors[legIndex] = it }

    /** How far the car's body reaches along the track either way from where it is held on leg [legIndex], clearance included. */
    private fun reachOn(legIndex: Int): Double {
        val ends = body.endsAhead(line.holdingFor(line.legs[legIndex].mounting))
        return max(abs(ends.start), abs(ends.endInclusive)) + CLEARANCE
    }

    /**
     * Where along each leg the car is held while it books it: where it is at [time] on the leg it is on, and on to where it
     * is bound, across each leg it will cross and as far as it stops on the last.
     */
    private fun heldAlongEachLeg(time: Double): List<HeldAlong> {
        if (line.legs.isEmpty()) return emptyList()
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

    private companion object {
        /** How far either side of its body a car keeps clear, in blocks. */
        const val CLEARANCE = 0.5

        /** How many swept windows a plan keeps before letting go of those already past. */
        const val MOST_WINDOWS_KEPT = 4096

        /** A window's start tick and length packed into one key, the length in its lowest bits. */
        const val LENGTH_BITS = 16

        fun keyOf(start: Long, ticks: Int): Long = (start shl LENGTH_BITS) or ticks.toLong()

        fun startOf(key: Long): Long = key shr LENGTH_BITS

        fun ticksOf(key: Long): Long = key and ((1L shl LENGTH_BITS) - 1)
    }
}

/**
 * What [plan]'s car means to do as it stands at [now]: where it will be, the sections it will run and which way, and the
 * turntables it will turn. Two plans clash where the cars would meet, run a section against each other, or one would turn
 * a deck the other is on or will run onto.
 */
/**
 * The track a plan could clash on: the spans its whole way runs along, the anchors it holds whole or turns a deck at, and the
 * sections it runs through, by key.
 */
data class PlanKeys(val spans: Set<SpanBetween>, val anchors: Set<BlockPos>, val sections: Set<SpanBetween>)

/**
 * Each line's plan keys, as of when the line or the network last changed, and which lines hold each key: the only ones a plan sharing no
 * key with can be passed over.
 */
class PlanIndex {
    private class Entry(val line: RailLine, val keys: PlanKeys)

    private var network: TrackNetwork? = null

    private val entries = HashMap<Int, Entry>()
    private val bySpan = HashMap<SpanBetween, MutableSet<Int>>()
    private val byAnchor = HashMap<BlockPos, MutableSet<Int>>()
    private val bySection = HashMap<SpanBetween, MutableSet<Int>>()

    /** Brings every entry up to [lines] as they stand on [network], working out the keys of those changed by [keysOf]. */
    fun update(lines: Collection<RailLine>, network: TrackNetwork, keysOf: (RailLine) -> PlanKeys) {
        if (network !== this.network) {
            entries.keys.toList().forEach(::forget)
            this.network = network
        }
        val ids = lines.mapTo(HashSet()) { it.id }
        entries.keys.filter { it !in ids }.forEach(::forget)
        for (line in lines) {
            if (entries[line.id]?.line === line) continue
            forget(line.id)
            val keys = keysOf(line)
            entries[line.id] = Entry(line, keys)
            keys.spans.forEach { bySpan.getOrPut(it, ::HashSet) += line.id }
            keys.anchors.forEach { byAnchor.getOrPut(it, ::HashSet) += line.id }
            keys.sections.forEach { bySection.getOrPut(it, ::HashSet) += line.id }
        }
    }

    /** The lines sharing a key with [keys]. */
    fun sharingWith(keys: PlanKeys): Set<Int> {
        val found = HashSet<Int>()
        keys.spans.forEach { bySpan[it]?.let(found::addAll) }
        keys.anchors.forEach { byAnchor[it]?.let(found::addAll) }
        keys.sections.forEach { bySection[it]?.let(found::addAll) }
        return found
    }

    private fun forget(id: Int) {
        val keys = entries.remove(id)?.keys ?: return
        fun <K> MutableMap<K, MutableSet<Int>>.drop(key: K) {
            val holding = get(key) ?: return
            holding -= id
            if (holding.isEmpty()) remove(key)
        }
        keys.spans.forEach(bySpan::drop)
        keys.anchors.forEach(byAnchor::drop)
        keys.sections.forEach(bySection::drop)
    }
}

class CarPlan(private val plan: LinePlan, private val now: Double) {
    private val wholeWay by lazy { plan.wholeWayFrom(now) }
    private val sectionsAhead by lazy { plan.sectionsAheadFrom(now) }
    private val turntablesAhead by lazy { plan.turntablesAheadFrom(now) }
    private val bodyNow by lazy { plan.sweptOver(ceil(now).toLong(), 0, now) }

    fun clashesWith(other: CarPlan): Boolean = runsAgainst(other) || turnsADeckUnder(other) || other.turnsADeckUnder(this) || bodiesMeet(other)

    /** Which rule [clashesWith] would hold the two to, for `/locomotion stress why`; null where they do not clash. */
    fun clashNamedWith(other: CarPlan): String? = when {
        runsAgainst(other) -> "runs_against"
        turnsADeckUnder(other) || other.turnsADeckUnder(this) -> "turns_a_deck"
        bodiesMeet(other) -> "bodies_meet"
        else -> null
    }

    /**
     * What it could clash with another on, as of now: two plans clash only where they share one. A plan's keys later on the
     * same line are among these, as its way only shortens.
     */
    fun keys(): PlanKeys = PlanKeys(
        spans = wholeWay.stretches.mapTo(HashSet()) { it.span },
        anchors = wholeWay.anchors + turntablesAhead + bodyNow.anchors,
        sections = sectionsAhead.keys,
    )

    /**
     * Whether the two cars' bodies, with the room each needs to stop, would ever take up the same track: compared over
     * long windows of what each sweeps, and only where two sweeps meet, over halves of the window, down to a tick. Windows
     * lie on whole multiples of their length, so the windows of a plan kept from one check are met again in the next.
     */
    fun bodiesMeet(other: CarPlan): Boolean {
        plan.costs.comparisons++
        if (!wholeWay.clashesWith(other.wholeWay)) return false
        if (!plan.costs.isEfficient) return meetTickByTick(other)
        val first = Math.floorDiv(ceil(now).toLong(), LONGEST_WINDOW.toLong()) * LONGEST_WINDOW
        val last = ceil(minOf(maxOf(plan.restsAt, other.plan.restsAt), now + MOST_TICKS_LOOKED)).toLong()
        var start = first
        while (start <= last) {
            if (meetWithin(other, start, LONGEST_WINDOW)) return true
            start += LONGEST_WINDOW
        }
        return false
    }

    /** [bodiesMeet] asked of each tick in turn, as it was before windows: what [PlanCosts.isEfficient] off measures. */
    private fun meetTickByTick(other: CarPlan): Boolean {
        val last = ceil(minOf(maxOf(plan.restsAt, other.plan.restsAt), now + MOST_TICKS_LOOKED)).toLong()
        for (tick in ceil(now).toLong()..last) {
            if (plan.sweptOver(tick, 0, now).clashesWith(other.plan.sweptOver(tick, 0, now))) return true
        }
        return false
    }

    private fun meetWithin(other: CarPlan, start: Long, ticks: Int): Boolean {
        if (start + ticks < now) return false
        val doSweepsMeet = plan.sweptOver(start, ticks, now).clashesWith(other.plan.sweptOver(start, ticks, now))
        if (!doSweepsMeet || ticks == 1) return doSweepsMeet
        val half = ticks / 2
        return meetWithin(other, start, half) || meetWithin(other, start + half, half)
    }

    private fun runsAgainst(other: CarPlan): Boolean = sectionsAhead.any { (section, ways) ->
        val theirs = other.sectionsAhead[section] ?: return@any false
        ways.any { isAlong -> (!isAlong) in theirs }
    }

    private fun turnsADeckUnder(other: CarPlan): Boolean =
        turntablesAhead.any { it in other.turntablesAhead || it in other.bodyNow.anchors }

    private companion object {
        /** The furthest ahead two plans are compared, in ticks. */
        const val MOST_TICKS_LOOKED = 12_000.0

        /** The longest window two plans' sweeps are compared over, in ticks: a power of two, so halving it reaches one. */
        const val LONGEST_WINDOW = 64
    }
}
