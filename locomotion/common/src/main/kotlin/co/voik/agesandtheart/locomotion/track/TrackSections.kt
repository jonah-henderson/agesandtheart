package co.voik.agesandtheart.locomotion.track

import net.minecraft.core.BlockPos

/** The span between two anchors, whichever way it is run: [first] the lesser of them as block positions order. */
data class SpanBetween(val first: BlockPos, val second: BlockPos) {
    companion object {
        fun of(one: BlockPos, other: BlockPos): SpanBetween = if (one <= other) SpanBetween(one, other) else SpanBetween(other, one)
    }
}

/**
 * A stretch of track between places a car may wait without blocking another: junctions, docks, turntables and the ends of
 * track. Its anchors run in order from the lesser of its ends, so each span in it is run along it or against it.
 */
class TrackSection(val anchors: List<BlockPos>, private val isARing: Boolean) {
    /** What names it: its first span. */
    val key: SpanBetween = SpanBetween.of(anchors[0], anchors[1])

    private val indexOf: Map<BlockPos, Int> = anchors.withIndex().associate { (index, anchor) -> anchor to index }

    /** Whether running from [from] to [to], the ends of one of its spans, is running along it. */
    fun runsAlong(from: BlockPos, to: BlockPos): Boolean {
        val fromIndex = indexOf[from] ?: return true
        val toIndex = indexOf[to] ?: return true
        val isTheRingClosing = isARing && fromIndex == anchors.lastIndex && toIndex == 0
        return toIndex == fromIndex + 1 || isTheRingClosing
    }
}

/** The sections of [network]'s track, found span by span as they are asked for. */
class TrackSections(private val network: TrackNetwork) {
    private val known = HashMap<SpanBetween, TrackSection?>()

    /** The section the span between [one] and [other] lies in, or null where they hold no span together. */
    fun of(one: BlockPos, other: BlockPos): TrackSection? = known.getOrPut(SpanBetween.of(one, other)) { found(one, other) }

    private fun found(one: BlockPos, other: BlockPos): TrackSection? {
        val link = network.linksAt(one).firstOrNull { it.endAcrossFrom(one).anchor == other } ?: return null
        val atOne = if (link.from.anchor == one) link.from else link.to
        val atOther = link.endAcrossFrom(one)
        val visited = mutableSetOf(one, other)
        val behind = walkedOutFrom(atOne, visited)
        val isARing = behind.lastOrNull() == other
        val ahead = if (isARing) emptyList() else walkedOutFrom(atOther, visited)
        val anchors = behind.filterNot { it == other }.reversed() + one + other + ahead
        return if (isARing) TrackSection(ringFromItsLeast(anchors), isARing = true) else TrackSection(fromItsLesserEnd(anchors), isARing = false)
    }

    /**
     * The anchors reached going on from [arrived], the end a span came in by, until a place to wait; ending at [visited]'s
     * other end where the track comes back round in a ring.
     */
    private fun walkedOutFrom(arrived: End, visited: MutableSet<BlockPos>): List<BlockPos> {
        val reached = mutableListOf<BlockPos>()
        var at = arrived
        while (!isAPlaceToWait(at)) {
            val onward = network.linksAt(End(at.anchor, at.side.opposite)).single()
            val next = onward.endAcrossFrom(at.anchor)
            if (next.anchor in visited) {
                reached += next.anchor
                break
            }
            visited += next.anchor
            reached += next.anchor
            at = next
        }
        return reached
    }

    /** Whether a car arriving by [arrived] is at a place it may wait: a junction, a dock, a holding dock, a turntable or the end of the track. */
    private fun isAPlaceToWait(arrived: End): Boolean {
        val anchor = arrived.anchor
        val isAJunction = network.linksAt(arrived).size > 1
        val hasNoSingleWayOn = network.linksAt(End(anchor, arrived.side.opposite)).size != 1
        return isAJunction || hasNoSingleWayOn || network.isADock(anchor) || network.isAHoldingDock(anchor) || network.isATurntable(anchor)
    }

    private fun fromItsLesserEnd(anchors: List<BlockPos>): List<BlockPos> = if (anchors.first() <= anchors.last()) anchors else anchors.reversed()

    /** A ring's anchors begun at its least, and run toward the lesser of that one's neighbours. */
    private fun ringFromItsLeast(anchors: List<BlockPos>): List<BlockPos> {
        val least = anchors.indices.minBy { anchors[it] }
        val rotated = anchors.drop(least) + anchors.take(least)
        return if (rotated[1] <= rotated.last()) rotated else listOf(rotated[0]) + rotated.drop(1).reversed()
    }
}
