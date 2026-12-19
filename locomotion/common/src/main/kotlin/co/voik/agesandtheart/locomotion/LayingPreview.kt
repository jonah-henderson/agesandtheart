package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarOnTrack
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.SpanFault
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter

/** A span laying would shape, new or reshaped: its track as it would be, what is wrong with riding it, and where a car would first not fit. */
class ShapedSpan(val link: Link, val track: Track, val faults: Set<SpanFault>, val blockedAt: CarPose?, val blockedCar: CarOnTrack?) {
    val isWrong: Boolean get() = faults.isNotEmpty() || blockedAt != null
}

/**
 * What laying a span from [from] to [to] would do: the [network] it would leave, why it would be refused if it would, and
 * every span it would lay or reshape, since an anchor gaining a span aims itself anew.
 */
class LayingPreview(
    val from: BlockPos,
    val to: BlockPos,
    val network: TrackNetwork,
    val refusal: LinkRefusal?,
    val spans: List<ShapedSpan>,
) {
    /** Why it cannot be laid, as a message's key; null where it can. */
    val problem: String? get() = refusal?.key ?: spans.firstNotNullOfOrNull { span ->
        span.faults.firstOrNull()?.key ?: span.blockedAt?.let { NO_ROOM }
    }

    companion object {
        const val NO_ROOM = "no_room"

        /**
         * Laying from [from] to [to] with rails at [gauge] on [network], in [level]: to an anchor already there, or where none
         * is yet, to one placed and turned as [newAnchorTurn] says. A car's room is looked for where [car] says how one
         * rides this track, there being one on it already; otherwise there is no car yet to know the room of.
         */
        fun of(
            network: TrackNetwork,
            from: BlockPos,
            to: BlockPos,
            gauge: Gauge,
            newAnchorTurn: AnchorTurn,
            level: BlockGetter,
            car: CarOnTrack?,
        ): LayingPreview {
            if (from == to) return LayingPreview(from, to, network, LinkRefusal.SAME_ANCHOR, emptyList())
            val isNewAnchor = to !in network.anchors
            val before = if (isNewAnchor) network.withAnchor(to).withTurn(to, newAnchorTurn) else network
            val refusal = (before.linked(from, to, gauge) as? TrackNetwork.Result.Refused)?.why
            val (after, laid) = before.withLink(from, to, gauge)
            fun isReshaped(link: Link): Boolean = link == laid || before.pointsOf(link) != after.pointsOf(link)
            val spans = after.links
                .filter { it.touches(from) || it.touches(to) }
                .filter(::isReshaped)
                .map { link ->
                    val track = Track(after.pointsOf(link))
                    val blocked = car?.takeIf { it.holding.mounting.gauge == link.gauge }?.let { CarRoom.firstBlocked(track, it, level) }
                    ShapedSpan(link, track, SpanFault.of(track), blocked?.pose, car?.takeIf { blocked != null })
                }
            return LayingPreview(from, to, after, refusal, spans)
        }
    }
}
