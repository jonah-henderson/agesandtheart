package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.BlockPos

/** Mining one span of track leaves the rest of the line lying as it did. */
class MinedSpanCheck : FunSpec({

    fun laid(anchors: List<BlockPos>, holdsLaidTrack: Boolean): TrackNetwork =
        anchors.zipWithNext().fold(TrackNetwork(anchors.toSet(), emptyList())) { network, (from, to) ->
            (network.linked(from, to, Gauge.STANDARD, holdsLaidTrack = holdsLaidTrack) as TrackNetwork.Result.Done).value
        }

    test("the spans either side of one mined keep their shape, to the ends of the line") {
        val anchors = listOf(BlockPos(0, 64, 0), BlockPos(10, 64, 3), BlockPos(18, 66, 11), BlockPos(20, 68, 22), BlockPos(14, 68, 32), BlockPos(3, 66, 36))
        for (holdsLaidTrack in listOf(true, false)) {
            val line = laid(anchors, holdsLaidTrack)
            for (mined in line.links) {
                val left = line.withoutSpan(mined)
                check(left.links == line.links - mined)
                for (link in left.links) {
                    val was = line.spanTrackOf(link)
                    val now = left.spanTrackOf(link)
                    val mostMoved = (0..20).maxOf { was.pointAt(was.length * it / 20).distanceTo(now.pointAt(now.length * it / 20)) }
                    check(mostMoved < 1.0e-6) { "mining ${mined.spanned} moved ${link.spanned} by $mostMoved" }
                }
            }
        }
    }
})
