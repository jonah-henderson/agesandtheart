package co.voik.agesandtheart.locomotion.track

import com.mojang.serialization.Codec
import java.util.PriorityQueue
import kotlin.math.abs
import net.minecraft.core.BlockPos
import net.minecraft.util.StringRepresentable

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

/**
 * Where a car sets off from along the track: going into anchor [entered]'s anchor through its side, [distance] from it, on
 * track at [gauge], from [behind], the anchor it leaves behind on the span it stands on.
 */
data class Setting(val behind: BlockPos, val entered: End, val gauge: Gauge, val distance: Double)

/**
 * Ways through the track for a car, which goes on out of an anchor only by the side across from the one it came in by, at a
 * switch along any of the spans there, and across a transfer at the end of its track onto any it can ride. Each way is runs
 * of anchors, every run joined to the next by a transfer.
 */
object Routes {
    /** How far along a way leaving a switch is looked to see which way it bends. */
    private const val LOOKED_ALONG = 2.0

    private data class Step(val entered: End, val gauge: Gauge, val isAcrossATransfer: Boolean)

    /**
     * The shortest way from any of [settings] to an anchor that [isGoal], on track at gauges [canRide] allows; null where none
     * reaches one.
     */
    fun shortest(network: TrackNetwork, settings: List<Setting>, canRide: (Gauge) -> Boolean, isGoal: (BlockPos) -> Boolean): List<Chain>? {
        val costs = HashMap<Step, Double>()
        val cameFrom = HashMap<Step, Step>()
        val startedFrom = HashMap<Step, Setting>()
        val waiting = PriorityQueue<Pair<Step, Double>>(compareBy { it.second })
        for (setting in settings.filter { canRide(it.gauge) }) {
            val first = Step(setting.entered, setting.gauge, isAcrossATransfer = false)
            val cost = setting.distance
            if (cost < (costs[first] ?: Double.MAX_VALUE)) {
                costs[first] = cost
                startedFrom[first] = setting
                waiting += first to cost
            }
        }
        while (waiting.isNotEmpty()) {
            val (step, cost) = waiting.poll()
            if (cost > (costs[step] ?: Double.MAX_VALUE)) continue
            if (isGoal(step.entered.anchor)) return runsOf(step, cameFrom, startedFrom)
            for ((next, length) in stepsOn(network, step, canRide)) {
                val reached = cost + length
                if (reached >= (costs[next] ?: Double.MAX_VALUE)) continue
                costs[next] = reached
                cameFrom[next] = step
                waiting += next to reached
            }
        }
        return null
    }

    /**
     * The way a car goes from [setting] with nowhere to go: on through each switch the way [steering] says, across transfers
     * onto track at gauges [canRide] allows, until it reaches an anchor that [isStop], or the end of its track.
     */
    fun onward(network: TrackNetwork, setting: Setting, steering: Steering, canRide: (Gauge) -> Boolean, isStop: (BlockPos) -> Boolean): List<Chain> {
        val first = Step(setting.entered, setting.gauge, isAcrossATransfer = false)
        val cameFrom = HashMap<Step, Step>()
        val visited = mutableSetOf(first.entered)
        var step = first
        while (!isStop(step.entered.anchor)) {
            val ways = stepsOn(network, step, canRide)
            val next = steered(network, step, ways.map { it.first }, steering)?.takeIf { it.entered !in visited } ?: break
            cameFrom[next] = step
            visited += next.entered
            step = next
        }
        return runsOf(step, cameFrom, mapOf(first to setting))
    }

    /** The steps a car can take on from [step], each with how long it is. */
    private fun stepsOn(network: TrackNetwork, step: Step, canRide: (Gauge) -> Boolean): List<Pair<Step, Double>> {
        val leaving = End(step.entered.anchor, step.entered.side.opposite)
        val spans = network.linksAt(leaving).filter { it.gauge == step.gauge }.map { link ->
            Step(link.endAcrossFrom(leaving.anchor), link.gauge, isAcrossATransfer = false) to Track(network.pointsOf(link)).length
        }
        if (spans.isNotEmpty()) return spans
        val transfer = network.transfers.firstOrNull { it.from == leaving || it.to == leaving } ?: return emptyList()
        val arriving = if (transfer.from == leaving) transfer.to else transfer.from
        val gauge = network.linksAt(End(arriving.anchor, arriving.side.opposite)).firstOrNull()?.gauge ?: return emptyList()
        if (!canRide(gauge)) return emptyList()
        val across = network.pointOf(leaving.anchor).distanceTo(network.pointOf(arriving.anchor))
        return listOf(Step(arriving, gauge, isAcrossATransfer = true) to across)
    }

    /** Of [ways] on from [step], the one [steering] takes: the furthest left or right as the car travels, or the straightest. */
    private fun steered(network: TrackNetwork, step: Step, ways: List<Step>, steering: Steering): Step? {
        if (ways.size <= 1) return ways.firstOrNull()
        val from = step.entered.anchor
        fun bendOf(way: Step): Double {
            val track = network.trackOf(Chain(listOf(from, way.entered.anchor), way.gauge))
            val ahead = track.pointAt(minOf(track.length, LOOKED_ALONG)).subtract(track.pointAt(0.0))
            return ahead.dot(track.rightAt(0.0))
        }
        return when (steering) {
            Steering.LEFT -> ways.minBy(::bendOf)
            Steering.RIGHT -> ways.maxBy(::bendOf)
            Steering.STRAIGHT -> ways.minBy { abs(bendOf(it)) }
        }
    }

    /** The way that ends at [last], as runs of anchors split at its transfers, begun from the anchor it set off past. */
    private fun runsOf(last: Step, cameFrom: Map<Step, Step>, startedFrom: Map<Step, Setting>): List<Chain> {
        val steps = generateSequence(last) { cameFrom[it] }.toList().reversed()
        val setting = startedFrom[steps.first()]
        val runs = mutableListOf<Chain>()
        var anchors = listOfNotNull(setting?.behind).toMutableList()
        var gauge = steps.first().gauge
        for (step in steps) {
            if (step.isAcrossATransfer) {
                runs += Chain(anchors, gauge)
                anchors = mutableListOf()
                gauge = step.gauge
            }
            anchors += step.entered.anchor
        }
        runs += Chain(anchors, gauge)
        return runs
    }

    /**
     * [run] carried on past its last anchor, straight through the side across from the one it came in by, as far as the track
     * runs with no switch: room for a car that comes to rest at that anchor to stand beyond it.
     */
    fun carriedOnPastItsEnd(network: TrackNetwork, run: Chain): Chain {
        val anchors = run.anchors.toMutableList()
        while (true) {
            val last = anchors.last()
            val before = anchors.getOrNull(anchors.lastIndex - 1) ?: break
            val cameIn = network.linksAt(last).firstOrNull { it.touches(before) && it.gauge == run.gauge }?.endAt(last) ?: break
            val goingOn = network.linksAt(End(last, cameIn.side.opposite)).filter { it.gauge == run.gauge }
            val next = goingOn.singleOrNull()?.endAcrossFrom(last)?.anchor ?: break
            if (next in anchors) break
            anchors += next
        }
        return run.copy(anchors = anchors)
    }

    /**
     * The anchors reached from [from] along spans and across transfers, at gauges [canRide] allows, in a lasting order: from
     * the lowest end of that track, depth first, so that an unbranched line is in order from that end to the other.
     */
    fun reachedInOrder(network: TrackNetwork, from: BlockPos, canRide: (Gauge) -> Boolean): List<BlockPos> {
        fun neighboursOf(anchor: BlockPos): List<BlockPos> {
            val alongSpans = network.linksAt(anchor).filter { canRide(it.gauge) }.map { it.endAcrossFrom(anchor).anchor }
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
