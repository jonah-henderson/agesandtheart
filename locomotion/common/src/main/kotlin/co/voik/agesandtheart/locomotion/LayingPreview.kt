package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarOnTrack
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.SpanFault
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.WideEdges
import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter

/**
 * A span laying would shape: its track as it would be, what is wrong with riding it, and where the car already on the line
 * would first not fit, which is shown but does not stop it being laid.
 */
class ShapedSpan(val link: Link, val track: Track, val faults: Set<SpanFault>, val blockedAt: CarPose?, val blockedCar: CarOnTrack?) {
    val isWrong: Boolean get() = faults.isNotEmpty() || blockedAt != null
}

/**
 * What laying a span from [from] to [to] would do: the [network] it would leave, why it would be refused if it would, and
 * every span it would lay or reshape. Laid further than one span reaches, it is several, through the anchors [inBetween];
 * and a straight course is several more. Either is through all the anchors [alsoPlaced] on the way, and may be refused as a
 * whole for [courseProblem]. Wide track moves the anchors at its ends onto a block's edge, turned as
 * [edgeTurns] says. [isToNew] where the anchor at [to] is placed by laying it. Rail supports are left out of its [network].
 */
class LayingPreview(
    val from: BlockPos,
    val to: BlockPos,
    val network: TrackNetwork,
    val refusal: LinkRefusal?,
    val spans: List<ShapedSpan>,
    val alsoPlaced: List<BlockPos> = emptyList(),
    val courseProblem: String? = null,
    val edgeTurns: Map<BlockPos, AnchorTurn> = emptyMap(),
    val inBetween: List<LongLaying.InBetween> = emptyList(),
    val isToNew: Boolean = false,
) {
    /** How many spans it lays, each a track item. */
    val spansLaid: Int get() = alsoPlaced.size + 1

    /** Why it cannot be laid, as a message's key; null where it can. */
    val problem: String? get() = courseProblem ?: refusal?.key ?: spans.firstNotNullOfOrNull { it.faults.firstOrNull()?.key }

    companion object {
        /**
         * Laying from [from] to [to] with rails at [gauge] on [network], in [level]: to an anchor already there, or where none
         * is yet, to one placed and turned as [newAnchorTurn] says. A car's room is looked for where [car] says how one
         * rides this track, there being one on it already; otherwise there is no car yet to know the room of. The span leaves
         * [from] as [leaving] says. The aims of [lettingGoOf] are left to their neighbours rather than held as laid. Wide
         * track goes on the edge of the blocks to [side] of the span, where neither end says which. Where it [squaresEnds], both
         * ends of the span are squared to the world as it would leave them, unless one is a turntable's pivot, wide track keeping
         * the offset that sets it on its edge. Further than one span reaches, it is laid in several as [LongLaying] splits it.
         * [isToNew] is given where the anchor at [to] has just been placed for this.
         */
        fun of(
            network: TrackNetwork,
            from: BlockPos,
            to: BlockPos,
            gauge: Gauge,
            newAnchorTurn: AnchorTurn,
            level: BlockGetter,
            car: CarOnTrack?,
            leaving: Leaving,
            lettingGoOf: Set<BlockPos> = emptySet(),
            side: Int = 1,
            squaresEnds: Boolean = false,
            isToNew: Boolean = to !in network.anchors,
        ): LayingPreview {
            val track = network.withoutSupports()
            if (LongLaying.isWithinASpan(from, to)) {
                return ofOneSpan(track, from, to, gauge, newAnchorTurn, level, car, leaving, lettingGoOf, side, squaresEnds, isToNew = isToNew)
            }
            val whole = ofOneSpan(track, from, to, gauge, newAnchorTurn, level, null, leaving, lettingGoOf, side, squaresEnds, Double.POSITIVE_INFINITY, isToNew = isToNew)
            return if (whole.refusal != null) whole else LongLaying.split(whole, track, gauge, level, car, leaving, lettingGoOf)
        }

        /** As [of], in one span no longer than [longest], wide track put on an edge only where it [alignsEdges]. */
        fun ofOneSpan(
            network: TrackNetwork,
            from: BlockPos,
            to: BlockPos,
            gauge: Gauge,
            newAnchorTurn: AnchorTurn,
            level: BlockGetter,
            car: CarOnTrack?,
            leaving: Leaving,
            lettingGoOf: Set<BlockPos> = emptySet(),
            side: Int = 1,
            squaresEnds: Boolean = false,
            longest: Double = TrackNetwork.MAX_SPAN,
            alignsEdges: Boolean = true,
            isToNew: Boolean = to !in network.anchors,
        ): LayingPreview {
            if (from == to) return LayingPreview(from, to, network, LinkRefusal.SAME_ANCHOR, emptyList())
            val isNewAnchor = to !in network.anchors
            val placed = if (isNewAnchor) network.withAnchor(to).withTurn(to, newAnchorTurn) else network
            val before = if (gauge.runsAlongAnEdge && alignsEdges) WideEdges.aligned(placed, from, to, side) else placed
            val edgeTurns = listOf(from, to).filter { before.turnOf(it) != placed.turnOf(it) }.associateWith(before::turnOf)
            val refusal = (before.linked(from, to, gauge, longest, leaving = leaving, lettingGoOf = lettingGoOf, isToNew = isToNew) as? TrackNetwork.Result.Refused)?.why
            val (linked, laid) = before.withLink(from, to, gauge, leaving = leaving, lettingGoOf = lettingGoOf, isToNew = isToNew)
            val squaredTurns = if (squaresEnds && refusal == null) {
                fun squared(anchor: BlockPos): AnchorTurn {
                    val turn = linked.turnOf(anchor)
                    val square = turn.squaredToTheWorld(linked.aimOf(anchor))
                    return if (gauge.runsAlongAnEdge) square.copy(east = turn.east, up = turn.up, south = turn.south) else square
                }
                listOf(from, to).filterNot(linked::isATurntable).associateWith(::squared)
            } else {
                emptyMap()
            }
            val after = squaredTurns.entries.fold(linked) { network, (anchor, turn) -> network.withTurn(anchor, turn) }
            fun isReshaped(link: Link): Boolean = link == laid || before.pointsOf(link) != after.pointsOf(link)
            val spans = after.links
                .filter { it.touches(from) || it.touches(to) }
                .filter(::isReshaped)
                .map { link ->
                    val track = after.spanTrackOf(link)
                    val blocked = car?.takeIf { it.holding.mounting.gauge == link.gauge }?.let { CarRoom.firstBlocked(track, it, level) }
                    ShapedSpan(link, track, SpanFault.of(track), blocked?.pose, car?.takeIf { blocked != null })
                }
            return LayingPreview(from, to, after, refusal, spans, edgeTurns = edgeTurns + squaredTurns, isToNew = isToNew)
        }
    }
}
