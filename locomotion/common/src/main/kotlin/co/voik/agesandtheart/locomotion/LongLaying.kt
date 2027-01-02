package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarOnTrack
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

/**
 * Laying further than one span reaches: the curve one span would take, laid as several about as long as each other, through
 * new anchors that hold their track on that curve, along it and leaning with it.
 */
object LongLaying {
    /** A new anchor on the way, how it is turned, and the way the curve runs there, which it holds. */
    data class InBetween(val at: BlockPos, val turn: AnchorTurn, val aim: Vec3)

    /** How far along the curve an anchor may move from its even share, in sixteenths, for its track to pass nearer its middle. */
    private const val MOVES_ALONG = 16
    private const val SIXTEENTHS = 16.0

    /** How finely two places are told apart by how far the curve passes from an anchor's middle there, to a block. */
    private const val TOLD_APART = 64

    /** How many more spans than the fewest that could reach are tried. */
    private const val MOST_EXTRA_SPANS = 3

    fun isWithinASpan(from: BlockPos, to: BlockPos): Boolean = from.distSqr(to) <= TrackNetwork.MAX_SPAN * TrackNetwork.MAX_SPAN

    /**
     * [whole], a preview of one span on [network] whatever its length, laid in as many as it takes; or [whole] itself, not to
     * be laid, where an anchor on the way cannot be placed.
     */
    fun split(
        whole: LayingPreview,
        network: TrackNetwork,
        gauge: Gauge,
        level: BlockGetter,
        car: CarOnTrack?,
        leaving: Leaving,
        lettingGoOf: Set<BlockPos>,
    ): LayingPreview {
        val from = whole.from
        val to = whole.to
        val laid = whole.network.linksAt(from).first { it.touches(to) }
        val inBetween = along(whole.network.spanTrackOf(laid), from, to, whole.network)
        val cells = inBetween.map { it.at }
        val meetsItself = cells.distinct().size < cells.size || to in cells
        if (meetsItself || cells.any { it in network.anchors || !canBePlaced(it, level) }) {
            return LayingPreview(from, to, whole.network, null, whole.spans, cells, "cannot_place", whole.edgeTurns, inBetween, whole.isToNew)
        }
        val ends = listOf(from, to).fold(network.withAnchor(to)) { sofar, end -> sofar.withTurn(end, whole.network.turnOf(end)) }
        val placed = inBetween.fold(ends) { sofar, anchor -> sofar.withAnchor(anchor.at).withTurn(anchor.at, anchor.turn).withAimHeld(anchor.at, anchor.aim) }
        val spans = (listOf(from) + cells + to).zipWithNext().fold(emptyList<LayingPreview>()) { sofar, (start, end) ->
            val leavingHere = if (start == from) leaving else Leaving.FREE_SIDE
            val reached = sofar.lastOrNull()?.network ?: placed
            val isToNew = end == to && whole.isToNew
            sofar + LayingPreview.ofOneSpan(reached, start, end, gauge, AnchorTurn.NONE, level, car, leavingHere, lettingGoOf, alignsEdges = false, isToNew = isToNew)
        }
        return LayingPreview(
            from = from,
            to = to,
            network = spans.last().network,
            refusal = spans.firstNotNullOfOrNull { it.refusal },
            spans = spans.flatMap { it.spans }.asReversed().distinctBy { it.link }.asReversed(),
            alsoPlaced = cells,
            edgeTurns = whole.edgeTurns,
            inBetween = inBetween,
            isToNew = whole.isToNew,
        )
    }

    private fun canBePlaced(at: BlockPos, level: BlockGetter): Boolean {
        val isInTheWorld = level !is Level || (level.isLoaded(at) && !level.isOutsideBuildHeight(at))
        return isInTheWorld && level.getBlockState(at).canBeReplaced()
    }

    /** The anchors that split [track], running [from] one anchor [to] another in [network], into the fewest spans none of which is too long. */
    private fun along(track: Track, from: BlockPos, to: BlockPos, network: TrackNetwork): List<InBetween> {
        val offsetLeaving = network.turnOf(from).offset
        val offsetArriving = network.turnOf(to).offset
        val isRolled = track.rollAt(0.0) != 0.0 || track.rollAt(track.length) != 0.0
        fun anchorAt(distance: Double): InBetween {
            val holdsItOff = offsetLeaving.lerp(offsetArriving, distance / track.length)
            fun cellAt(along: Double) = BlockPos.containing(track.pointAt(along).subtract(holdsItOff))
            fun missesBy(along: Double) = track.pointAt(along).subtract(holdsItOff).distanceTo(Vec3.atCenterOf(cellAt(along)))
            val near = (-MOVES_ALONG..MOVES_ALONG).sortedBy(::abs).map { distance + it / SIXTEENTHS }
            val nearest = near.minBy { (missesBy(it) * TOLD_APART).roundToInt() }
            val cell = cellAt(nearest)
            val roll = if (isRolled) AnchorTurn.rollOf(track.rollFromTheRightWayUpAt(nearest)) else null
            val turn = AnchorTurn(roll = roll).movedTo(track.pointAt(nearest).subtract(Vec3.atCenterOf(cell)))
            return InBetween(cell, turn, track.towardAt(nearest))
        }
        fun splitInto(spans: Int) = (1..<spans).map { anchorAt(track.length * it / spans) }
        fun isAllWithinASpan(anchors: List<InBetween>) = (listOf(from) + anchors.map { it.at } + to).zipWithNext().all { (start, end) -> isWithinASpan(start, end) }
        val fewest = ceil(from.distSqr(to).let(Math::sqrt) / TrackNetwork.MAX_SPAN).toInt()
        val enoughForItsLength = ceil(track.length / TrackNetwork.MAX_SPAN).toInt()
        return (fewest..enoughForItsLength + MOST_EXTRA_SPANS).asSequence().map(::splitInto).firstOrNull(::isAllWithinASpan)
            ?: splitInto(enoughForItsLength + MOST_EXTRA_SPANS)
    }
}
