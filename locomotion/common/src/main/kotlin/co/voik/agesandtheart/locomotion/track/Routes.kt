package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import java.util.PriorityQueue
import kotlin.math.abs
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.StringRepresentable
import net.minecraft.world.phys.Vec3

/** Which way a car takes at a switch when nothing routes it: left, straight on, or right, as it travels. */
enum class Steering(private val key: String) : StringRepresentable {
    LEFT("left"),
    STRAIGHT("straight"),
    RIGHT("right"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<Steering> = StringRepresentable.fromEnum { Steering.entries.toTypedArray() }
    }
}

/** How a car is held on track: by its bogeys mounted as [mounting], facing as [besideFacing] says where they hold it beside it. */
data class Held(val mounting: Mounting, val besideFacing: Direction? = null)

/**
 * That a car turns at a transfer, pivoting on a single bogey on the leg before it where [isOnTheLegBefore] and otherwise on
 * the leg after: to face the other way along the track beyond, where [facesTheOtherWay].
 */
data class TurnAcross(val facesTheOtherWay: Boolean, val isOnTheLegBefore: Boolean) {
    companion object {
        val CODEC: Codec<TurnAcross> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.BOOL.fieldOf("faces_the_other_way").forGetter(TurnAcross::facesTheOtherWay),
                Codec.BOOL.fieldOf("on_the_leg_before").forGetter(TurnAcross::isOnTheLegBefore),
            ).apply(instance, ::TurnAcross)
        }
    }
}

/** How a car is held beyond a transfer, having made [turn] as it crossed, if any. */
data class HeldBeyond(val held: Held, val turn: TurnAcross? = null)

/** What a route asks of the car it is for. */
interface RouteRider {
    /**
     * How the car held as it is across a transfer is held beyond it, or null where it has no bogeys to be: from [from], which
     * ends at the transfer, held as [held] and facing the way it goes where [facesTheWayItGoes], onto [reached], which begins
     * there, at [gauge].
     */
    fun heldAcross(from: Track, held: Held, facesTheWayItGoes: Boolean, reached: Track, gauge: Gauge): HeldBeyond?

    /** Whether the car held as [held], held where a deck's pivot is, fits on a turntable's deck reaching [reach] each way. */
    fun fitsOnADeck(held: Held, reach: Double): Boolean

    /** Whether the car held as [held] can go round bends. */
    fun takesBends(held: Held): Boolean = true
}

/**
 * Where a car sets off from along the track: going into [entered]'s anchor through its side, [distance] from it, held as
 * [held] and facing the way it goes where [facesTheWayItGoes], from [behind], the anchor it leaves behind on the span it
 * stands on.
 */
data class Setting(val behind: BlockPos, val entered: End, val held: Held, val facesTheWayItGoes: Boolean, val distance: Double)

/** A run of anchors along a way, joined by spans, and how the car is held along it, having made [turn] crossing onto it, if any. */
data class RouteRun(val chain: Chain, val held: Held, val turn: TurnAcross? = null)

/**
 * Ways through the track for a car, which goes on out of an anchor only by the side across from the one it came in by, at a
 * switch along any of the spans there, and across a transfer at the end of its track where its bogeys can hold it beyond.
 * At a turntable it leaves by any spoke where it fits on the deck, and otherwise only straight on. Track that bends is closed to
 * a car that takes no bends. Each way is runs of
 * anchors, every run joined to the next by a transfer or a turn on a turntable.
 */
object Routes {
    /** How far along a way leaving a switch is looked to see which way it bends. */
    private const val LOOKED_ALONG = 2.0

    /** How near a way off a turntable is to straight on from the way in, as the cosine of the angle between them. */
    private const val STRAIGHT_ON = 0.99

    private val UPWARD = Vec3(0.0, 1.0, 0.0)

    private data class Step(
        val from: BlockPos,
        val entered: End,
        val held: Held,
        val facesTheWayItGoes: Boolean,
        val isAcrossATransfer: Boolean,
        val turnsOnATurntable: Boolean = false,
        val turn: TurnAcross? = null,
    )

    private fun firstStepOf(setting: Setting) = Step(setting.behind, setting.entered, setting.held, setting.facesTheWayItGoes, isAcrossATransfer = false)

    /**
     * The shortest way from any of [settings] to an anchor that [isGoal], as [rider] can go along spans [isPassable] allows;
     * null where none reaches one.
     */
    fun shortest(
        network: TrackNetwork,
        settings: List<Setting>,
        rider: RouteRider,
        isPassable: (Link) -> Boolean = { true },
        isGoal: (BlockPos) -> Boolean,
    ): List<RouteRun>? {
        var reachedGoal: Step? = null
        val cameFrom = search(network, settings, rider, isPassable) { step ->
            val isReached = isGoal(step.entered.anchor)
            if (isReached) reachedGoal = step
            isReached
        }
        return reachedGoal?.let { runsOf(stepsTo(it, cameFrom)) }
    }

    /**
     * Ways from [settings], as [rider] can go, that between them take every span it can ride by every way onto it: each to the
     * end of its track, or to the first anchor past where it joins one of the others.
     */
    fun everyWay(network: TrackNetwork, settings: List<Setting>, rider: RouteRider): List<List<RouteRun>> {
        val cameFrom = search(network, settings, rider) { false }
        val steppedOnFrom = cameFrom.values.filterNotNull().toSet()
        val toEnds = cameFrom.keys.filter { it !in steppedOnFrom }.map { stepsTo(it, cameFrom) }
        val toJoins = cameFrom.keys.flatMap { step ->
            val joined = stepsOn(network, step, rider).map { it.first }.filter { cameFrom[it] != step }
            joined.map { stepsTo(step, cameFrom) + it }
        }
        return (toEnds + toJoins).map(::runsOf)
    }

    private fun stepsTo(last: Step, cameFrom: Map<Step, Step?>): List<Step> = generateSequence(last) { cameFrom[it] }.toList().reversed()

    /** Every anchor some way from [settings] reaches, as [rider] can go. */
    fun reachable(network: TrackNetwork, settings: List<Setting>, rider: RouteRider): Set<BlockPos> {
        val reached = settings.map { it.behind }.toMutableSet()
        search(network, settings, rider) { step ->
            reached += step.entered.anchor
            false
        }
        return reached
    }

    /**
     * The steps of the shortest ways out from [settings], each found in turn until [isDone] says so, every one mapped to the
     * step before it.
     */
    private fun search(
        network: TrackNetwork,
        settings: List<Setting>,
        rider: RouteRider,
        isPassable: (Link) -> Boolean = { true },
        isDone: (Step) -> Boolean,
    ): Map<Step, Step?> {
        val costs = HashMap<Step, Double>()
        val cameFrom = HashMap<Step, Step?>()
        val waiting = PriorityQueue<Pair<Step, Double>>(compareBy { it.second })
        for (setting in settings.filter { maySetOff(network, it, rider) }) {
            val first = firstStepOf(setting)
            if (setting.distance >= (costs[first] ?: Double.MAX_VALUE)) continue
            costs[first] = setting.distance
            cameFrom[first] = null
            waiting += first to setting.distance
        }
        while (waiting.isNotEmpty()) {
            val (step, cost) = waiting.poll()
            if (cost > (costs[step] ?: Double.MAX_VALUE)) continue
            if (isDone(step)) break
            for ((next, length) in stepsOn(network, step, rider, isPassable)) {
                val reached = cost + length
                if (reached >= (costs[next] ?: Double.MAX_VALUE)) continue
                costs[next] = reached
                cameFrom[next] = step
                waiting += next to reached
            }
        }
        return cameFrom
    }

    /**
     * The way a car goes from [setting] with nowhere to go: on through each switch the way [steering] says, across transfers
     * as [rider] can go, until it reaches an anchor that [isStop], or the end of its track. None where it stands on a one-way
     * span facing against its way, or before a bend it cannot take.
     */
    fun onward(network: TrackNetwork, setting: Setting, steering: Steering, rider: RouteRider, isStop: (BlockPos) -> Boolean): List<RouteRun> {
        if (!maySetOff(network, setting, rider)) return emptyList()
        val first = firstStepOf(setting)
        val cameFrom = HashMap<Step, Step?>()
        cameFrom[first] = null
        val visited = mutableSetOf(first.entered)
        var step = first
        while (!isStop(step.entered.anchor)) {
            val ways = stepsOn(network, step, rider)
            val next = steered(network, step, ways.map { it.first }, steering)?.takeIf { it.entered !in visited } ?: break
            cameFrom[next] = step
            visited += next.entered
            step = next
        }
        return runsOf(stepsTo(step, cameFrom))
    }

    /** Whether the span [setting] is on runs the way it heads, or either way, and has no bend left on it that [rider] cannot take. */
    private fun maySetOff(network: TrackNetwork, setting: Setting, rider: RouteRider): Boolean {
        val span = network.linksAt(setting.entered.anchor).firstOrNull { it.touches(setting.behind) } ?: return true
        if (!network.mayRunAlong(span, from = setting.behind)) return false
        if (rider.takesBends(setting.held)) return true
        val track = network.spanTrackOf(span)
        val entersAt = if (span.from.anchor == setting.entered.anchor) 0.0 else track.length
        val standsAt = abs(entersAt - setting.distance)
        return !track.bendsBetween(standsAt, entersAt)
    }

    /** Whether [rider] held as [held] can take [link] for its bends. */
    fun takesTheBendsOf(link: Link, network: TrackNetwork, held: Held, rider: RouteRider): Boolean =
        rider.takesBends(held) || !network.spanTrackOf(link).bends

    /** The steps a car can take on from [step], each with how long it is: never along a one-way span against its way. */
    private fun stepsOn(network: TrackNetwork, step: Step, rider: RouteRider, isPassable: (Link) -> Boolean = { true }): List<Pair<Step, Double>> {
        val here = step.entered.anchor
        if (network.isATurntable(here)) return stepsAcrossATurntable(network, step, rider, isPassable)
        val gauge = step.held.mounting.gauge
        val leaving = End(here, step.entered.side.opposite)
        val laid = network.linksAt(leaving).filter { it.gauge == gauge }
        fun mayTake(link: Link) = isPassable(link) && network.mayRunAlong(link, from = here) && takesTheBendsOf(link, network, step.held, rider)
        if (laid.isNotEmpty() && laid.none(::mayTake)) return emptyList()
        val spans = laid.filter(::mayTake).map { link ->
            step.copy(from = here, entered = link.endAcrossFrom(here), isAcrossATransfer = false, turnsOnATurntable = false, turn = null) to network.lengthOf(link)
        }
        if (spans.isNotEmpty()) return spans
        val transfer = network.transfers.firstOrNull { it.from == leaving || it.to == leaving } ?: return emptyList()
        val arriving = if (transfer.from == leaving) transfer.to else transfer.from
        val onward = network.linksAt(End(arriving.anchor, arriving.side.opposite)).firstOrNull() ?: return emptyList()
        val cameAlong = network.linksAt(here).firstOrNull { it.touches(step.from) && it.gauge == gauge } ?: return emptyList()
        val from = network.trackOf(Chain(listOf(cameAlong.endAcrossFrom(here).anchor, here), gauge))
        val reached = network.trackOf(Chain(listOf(arriving.anchor, onward.endAcrossFrom(arriving.anchor).anchor), onward.gauge))
        val beyond = rider.heldAcross(from, step.held, step.facesTheWayItGoes, reached, onward.gauge) ?: return emptyList()
        if (!takesTheBendsOf(onward, network, beyond.held, rider)) return emptyList()
        val across = network.pointOf(here).distanceTo(network.pointOf(arriving.anchor))
        val facesTheWayItGoes = step.facesTheWayItGoes != (beyond.turn?.facesTheOtherWay == true)
        return listOf(Step(here, arriving, beyond.held, facesTheWayItGoes, isAcrossATransfer = true, turn = beyond.turn) to across)
    }

    /** The steps on from [step] at the turntable it entered: straight on, or by any other spoke where the car fits on the deck. */
    private fun stepsAcrossATurntable(network: TrackNetwork, step: Step, rider: RouteRider, isPassable: (Link) -> Boolean): List<Pair<Step, Double>> {
        val pivot = step.entered.anchor
        val turntable = network.turntableAt(pivot) ?: return emptyList()
        val gauge = step.held.mounting.gauge
        val cameAlong = network.linksAt(pivot).firstOrNull { it.touches(step.from) && it.gauge == gauge } ?: return emptyList()
        val cameIn = network.outwardOf(cameAlong, pivot)
        val turns = turntable.carries(step.held.mounting.hold) && rider.fitsOnADeck(step.held, turntable.reach)
        fun mayTake(link: Link) = link != cameAlong && link.gauge == gauge && isPassable(link) && network.mayRunAlong(link, from = pivot) && takesTheBendsOf(link, network, step.held, rider)
        return network.linksAt(pivot).filter(::mayTake).mapNotNull { link ->
            val isStraightOn = network.outwardOf(link, pivot).dot(cameIn) < -STRAIGHT_ON
            if (!isStraightOn && !turns) return@mapNotNull null
            val next = step.copy(from = pivot, entered = link.endAcrossFrom(pivot), isAcrossATransfer = false, turnsOnATurntable = !isStraightOn, turn = null)
            next to network.lengthOf(link)
        }
    }

    /**
     * Of [ways] on from [step], the one [steering] takes: the furthest left or right as the car travels, or the straightest. At
     * a switch that is how each way bends; at a turntable, how far round from straight on each heads.
     */
    private fun steered(network: TrackNetwork, step: Step, ways: List<Step>, steering: Steering): Step? {
        if (ways.size <= 1) return ways.firstOrNull()
        val from = step.entered.anchor
        val cameAlong = network.linksAt(from).firstOrNull { it.touches(step.from) }
        val straightOn = cameAlong?.takeIf { network.isATurntable(from) }?.let { network.outwardOf(it, from).reverse() }
        fun bendOf(way: Step): Double {
            if (straightOn != null) {
                val heading = network.headingFromTurntable(from, way.entered.anchor)
                val right = straightOn.cross(UPWARD)
                return Math.atan2(heading.dot(right), heading.dot(straightOn))
            }
            val track = network.trackOf(Chain(listOf(from, way.entered.anchor), way.held.mounting.gauge))
            val ahead = track.pointAt(minOf(track.length, LOOKED_ALONG)).subtract(track.pointAt(0.0))
            return ahead.dot(track.rightAt(0.0))
        }
        return when (steering) {
            Steering.LEFT -> ways.minBy(::bendOf)
            Steering.RIGHT -> ways.maxBy(::bendOf)
            Steering.STRAIGHT -> ways.minBy { abs(bendOf(it)) }
        }
    }

    /** The way [steps] go, as runs of anchors split at its transfers and its turns on turntables, begun from the anchor it set off past. */
    private fun runsOf(steps: List<Step>): List<RouteRun> {
        val runs = mutableListOf<RouteRun>()
        var anchors = mutableListOf(steps.first().from)
        var held = steps.first().held
        var turn: TurnAcross? = null
        for (step in steps) {
            if (step.isAcrossATransfer) {
                runs += RouteRun(Chain(anchors, held.mounting.gauge), held, turn)
                anchors = mutableListOf()
                held = step.held
                turn = step.turn
            }
            if (step.turnsOnATurntable) {
                runs += RouteRun(Chain(anchors, held.mounting.gauge), held, turn)
                anchors = mutableListOf(step.from)
                turn = null
            }
            anchors += step.entered.anchor
        }
        runs += RouteRun(Chain(anchors, held.mounting.gauge), held, turn)
        return runs
    }

    /**
     * [run] carried on past its last anchor, straight through the side across from the one it came in by, as far as the track
     * runs with no switch or turntable, along spans [mayTake] allows: room for a car that comes to rest at that anchor to stand beyond it.
     */
    fun carriedOnPastItsEnd(network: TrackNetwork, run: Chain, mayTake: (Link) -> Boolean): Chain {
        val anchors = run.anchors.toMutableList()
        while (true) {
            val last = anchors.last()
            if (network.isATurntable(last)) break
            val before = anchors.getOrNull(anchors.lastIndex - 1) ?: break
            val cameIn = network.linksAt(last).firstOrNull { it.touches(before) && it.gauge == run.gauge }?.endAt(last) ?: break
            val goingOn = network.linksAt(End(last, cameIn.side.opposite)).filter { it.gauge == run.gauge }
            val next = goingOn.singleOrNull()?.takeIf(mayTake)?.endAcrossFrom(last)?.anchor ?: break
            if (next in anchors) break
            anchors += next
        }
        return run.copy(anchors = anchors)
    }

    /**
     * The anchors reached from [from] along spans and across transfers, in a lasting order: from
     * the lowest end of that track, depth first, so that an unbranched line is in order from that end to the other.
     */
    fun reachedInOrder(network: TrackNetwork, from: BlockPos): List<BlockPos> {
        fun neighboursOf(anchor: BlockPos): List<BlockPos> {
            val alongSpans = network.linksAt(anchor).map { it.endAcrossFrom(anchor).anchor }
            val acrossTransfers = network.transfers.filter { it.touches(anchor) }.map { it.anchorAcrossFrom(anchor) }
            return (alongSpans + acrossTransfers).distinct()
        }
        val reached = mutableSetOf(from)
        val waiting = ArrayDeque(listOf(from))
        while (waiting.isNotEmpty()) neighboursOf(waiting.removeFirst()).filter(reached::add).forEach(waiting::addLast)
        val ends = reached.filter { neighboursOf(it).size <= 1 }.ifEmpty { reached.toList() }
        val root = ends.minWith(compareBy<BlockPos>({ it.y }, { it.x }, { it.z }))
        val lowestFirst = compareBy<BlockPos>({ it.y }, { it.x }, { it.z })
        val ordered = mutableListOf<BlockPos>()
        val seen = mutableSetOf<BlockPos>()
        val toVisit = ArrayDeque(listOf(root))
        while (toVisit.isNotEmpty()) {
            val anchor = toVisit.removeLast()
            if (!seen.add(anchor)) continue
            ordered += anchor
            neighboursOf(anchor).filter { it !in seen }.sortedWith(lowestFirst.reversed()).forEach(toVisit::addLast)
        }
        return ordered
    }
}
