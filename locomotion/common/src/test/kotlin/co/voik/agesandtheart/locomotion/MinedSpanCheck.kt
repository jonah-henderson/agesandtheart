package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TrackPoint
import co.voik.agesandtheart.locomotion.track.TrackShape
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3

/** Track is aimed at as it is drawn, and mining one span of it leaves the rest of the line lying as it did. */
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

    test("a look meets track at its rails and ties, however a car rides it, and passes between them") {
        val track = Track(listOf(Vec3(0.0, 64.0, 0.0), Vec3(20.0, 64.0, 0.0)).map { TrackPoint(it, Vec3(1.0, 0.0, 0.0)) })
        fun isMet(gauge: Gauge, mounting: Mounting?, along: Double, across: Double, fromBelow: Boolean = false): Boolean {
            val right = track.frameAt(along).right
            val side = if (fromBelow) -3.0 else 3.0
            val eye = track.pointAt(along).add(right.scale(across)).add(0.0, side, 0.0)
            return TrackShape.metAt(track, gauge, mounting, null, eye, Vec3(0.0, if (fromBelow) 1.0 else -1.0, 0.0), 4.5) != null
        }
        val alongATie = 9.0
        val betweenTies = 10.5
        for (gauge in Gauge.entries) {
            val mountings = if (gauge.isGravity) listOf(null) else listOf(null, Mounting(gauge, Hold.STANDING), Mounting(gauge, Hold.HANGING))
            for (mounting in mountings) for (fromBelow in listOf(false, true)) {
                for (rail in gauge.across) check(isMet(gauge, mounting, betweenTies, rail, fromBelow)) { "$gauge $mounting missed at its rail" }
                val beyond = gauge.across.max() + 0.7
                check(!isMet(gauge, mounting, betweenTies, beyond, fromBelow)) { "$gauge $mounting met beside its rails" }
                if (!gauge.hasTwoRails) continue
                check(!isMet(gauge, mounting, betweenTies, 0.0, fromBelow)) { "$gauge $mounting met between its rails" }
                check(isMet(gauge, mounting, alongATie, 0.0, fromBelow)) { "$gauge $mounting missed at a tie" }
            }
        }
    }
})
