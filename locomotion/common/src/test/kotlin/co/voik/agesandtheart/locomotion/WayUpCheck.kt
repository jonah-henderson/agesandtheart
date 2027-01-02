package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Which way up track is where it turns over: the same from either end, in the rails drawn and the track a car rides. */
class WayUpCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    val climb = listOf(BlockPos(0, 80, -20), BlockPos(0, 80, 0), BlockPos(0, 86, 6), BlockPos(0, 92, 0))
    val halfLoop = climb + listOf(BlockPos(0, 92, -12), BlockPos(0, 92, -24), BlockPos(0, 92, -36))
    val fullLoop = climb + listOf(BlockPos(1, 86, -6), BlockPos(1, 80, 0), BlockPos(1, 80, 20))

    /** Track through [anchors], each turned so many steps up, headed as its heading says, and rolled as [rolls] gives it. */
    fun laid(anchors: List<BlockPos>, rolls: Map<Int, Int> = emptyMap()): TrackNetwork {
        val turned = anchors.withIndex().fold(TrackNetwork(anchors.toSet(), emptyList())) { network, (index, anchor) ->
            val isUpright = anchor.y == 86
            network.withTurn(anchor, AnchorTurn(yaw = 0, pitch = if (isUpright) 18 else 0, roll = rolls[index]))
        }
        return anchors.zipWithNext().fold(turned) { network, (from, to) ->
            (network.linked(from, to, Gauge.STANDARD, holdsLaidTrack = false) as TrackNetwork.Result.Done).value
        }
    }

    /** Which way up each of [anchors] is, as a car comes to it from the first and from the last, and as its rails are drawn. */
    fun upsAt(network: TrackNetwork, anchors: List<BlockPos>): List<List<Int>> {
        val run = checkNotNull(network.chainThrough(anchors.first()))
        fun ridden(from: BlockPos): List<Int> {
            val chain = if (run.anchors.first() == from) run else run.copy(anchors = run.anchors.reversed())
            val track = network.trackOf(chain)
            return anchors.map { (track.frameAt(track.distanceToPoint(chain.anchors.indexOf(it))).up.y * 100).roundToInt() }
        }
        val drawn = anchors.map { anchor ->
            val link = network.linksAt(anchor).first()
            val track = network.spanTrackOf(link)
            (track.frameAt(if (link.from.anchor == anchor) 0.0 else track.length).up.y * 100).roundToInt()
        }
        return listOf(ridden(anchors.first()), ridden(anchors.last()), drawn)
    }

    fun checkUps(name: String, anchors: List<BlockPos>, rolls: Map<Int, Int>, expected: List<Int>) = test(name) {
        for (laidIn in listOf(anchors, anchors.reversed())) {
            val rollsAsLaid = rolls.mapKeys { (index, _) -> laidIn.indexOf(anchors[index]) }
            val seen = upsAt(laid(laidIn, rollsAsLaid), anchors)
            check(seen.all { ups -> ups.zip(expected).all { (up, wanted) -> abs(up - wanted) <= 1 } }) { "$seen, not $expected" }
        }
    }

    checkUps("a loop is upside down at its top alone", fullLoop, emptyMap(), listOf(100, 100, 0, -100, 0, 100, 100))
    checkUps("a half loop rolled upright once stays so", halfLoop, mapOf(4 to 0), listOf(100, 100, 0, -100, 100, 100, 100))
    checkUps("and with its foot rolled flat as well", halfLoop, mapOf(1 to 0, 4 to 0), listOf(100, 100, 0, -100, 100, 100, 100))
    checkUps("a half loop left upside down on purpose stays so", halfLoop, mapOf(0 to 0, 6 to 36), listOf(100, 100, 0, -100, -100, -100, -100))
    checkUps("a bank is no way over", halfLoop.drop(3), mapOf(1 to 9), listOf(100, 71, 100, 100))

    test("a half loop nobody rolled is the same way up from either end and as drawn") {
        val seen = upsAt(laid(halfLoop), halfLoop)
        check(seen.distinct().size == 1) { "$seen" }
    }

    test("an anchor's roll as it stands says it is upside down") {
        val network = laid(halfLoop, mapOf(4 to 0))
        check(halfLoop.map { Math.toDegrees(network.rollStandingAt(it)).roundToInt() } == listOf(0, 0, 0, 180, 0, 0, 0))
    }

    test("a barrel roll goes once round and comes out flat") {
        val anchors = (0..5).map { BlockPos(0, 80, it * 10) }
        val network = laid(anchors, mapOf(1 to 0, 2 to 24, 3 to -24, 4 to 0))
        val track = network.trackOf(checkNotNull(network.chainThrough(anchors.first())))
        val rolls = (0..200).map { track.frameAt(track.length * it / 200) }
        val turnedBy = rolls.zipWithNext { one, next -> next.up.dot(one.right) }.sum()
        check(rolls.minOf { it.up.y } < -0.99 && rolls.last().up.y > 0.99)
        check(abs(turnedBy) > 6.2) { "it turned back, by $turnedBy" }
    }
})
