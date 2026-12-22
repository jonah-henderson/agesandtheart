package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ball.BallAt
import co.voik.agesandtheart.locomotion.ball.BallRolling
import co.voik.agesandtheart.locomotion.ball.BallStep
import co.voik.agesandtheart.locomotion.ball.Roll
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.server.Bootstrap
import kotlin.math.abs

/** How a crystal ball rolls on gravity track, as `notes/rail-cars.md` rules it, and the track's refusal to branch. */
class BallRollingCheck : FunSpec({
    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    fun laid(gauge: Gauge, vararg anchors: BlockPos): TrackNetwork =
        anchors.toList().zipWithNext().fold(TrackNetwork(anchors.toSet(), emptyList())) { network, (from, to) ->
            when (val linked = network.linked(from, to, gauge, holdsLaidTrack = false)) {
                is TrackNetwork.Result.Done -> linked.value
                is TrackNetwork.Result.Refused -> error("${linked.why} laying $from to $to")
            }
        }

    /** Every tick of a ball set off at rest from the first end of [network]'s first span, until it shatters or [ticks] pass. */
    fun rolled(network: TrackNetwork, ticks: Int): List<BallStep> {
        val start = BallAt(network.links.first(), 0.0, 0.0)
        return generateSequence<BallStep>(BallStep.Rolled(start)) { step ->
            (step as? BallStep.Rolled)?.let { BallRolling.step(network, it.at) }
        }.take(ticks).toList()
    }

    val top = BlockPos(0, 90, 0)
    val bottom = BlockPos(0, 80, 12)
    val otherTop = BlockPos(0, 90, 24)

    test("a ball let go at the top of a dip rolls back and forth, never as high as it began, and settles at the bottom") {
        val dip = laid(Gauge.GRAVITY, top, bottom, otherTop)
        val steps = rolled(dip, 20_000)
        val places = steps.map { (it as? BallStep.Rolled ?: error("it shattered at tick ${steps.indexOf(it)}")).at }
        val heights = places.map { BallRolling.middleOf(dip, it).y }
        val start = heights.first()
        check(heights.drop(1).all { it < start }) { "it climbed no higher than it began" }
        val settledAt = places.indexOfFirst { it.speed == 0.0 && places.indexOf(it) > 0 }
        check(settledAt in 1..<3_000) { "it settled within a few minutes, at tick $settledAt" }
        check(places.drop(settledAt).all { it == places[settledAt] }) { "once settled it stays" }
        check(heights[settledAt] < BallRolling.middleOf(dip, BallAt(dip.links.first(), dip.lengthOf(dip.links.first()), 0.0)).y + 0.1) {
            "it settled in the bottom of the dip"
        }
    }

    test("a ball rolling off the end of its track shatters there") {
        val slope = laid(Gauge.GRAVITY, top, bottom)
        val steps = rolled(slope, 2_000)
        val last = steps.last()
        check(last is BallStep.Shattered) { "it shattered" }
        val end = BallRolling.middleOf(slope, BallAt(slope.links.single(), slope.lengthOf(slope.links.single()), 0.0))
        check(last.where.distanceTo(end) < 0.01) { "where its track ends" }
    }

    test("a ball rolls through an anchor onto the next span without a jolt") {
        val straight = laid(Gauge.CLOSED_GRAVITY, top, BlockPos(0, 85, 6), bottom)
        val places = rolled(straight, 2_000).mapNotNull { (it as? BallStep.Rolled)?.at }
        check(places.any { it.link != places.first().link }) { "it reached the next span" }
        val moves = places.map { BallRolling.middleOf(straight, it) }.zipWithNext { from, to -> from.distanceTo(to) }
        val speeds = places.drop(1).map { abs(it.speed) }
        moves.zip(speeds).forEachIndexed { tick, (moved, speed) ->
            check(abs(moved - speed) < 0.05) { "it moved as fast as it rolled at tick $tick: $moved against $speed" }
        }
    }

    test("a replay from any start comes to where stepping tick by tick does") {
        val dip = laid(Gauge.GRAVITY, top, bottom, otherTop)
        val stepped = rolled(dip, 500)
        val replay = BallRolling.Replay(Roll(BallAt(dip.links.first(), 0.0, 0.0), since = 1_000))
        check(replay.at(dip, 1_499) == stepped[499])
        check(replay.at(dip, 1_200) == stepped[200]) { "asked for an earlier time it starts again" }
    }

    test("gravity track joins two spans at an anchor at most, and never car track") {
        val run = laid(Gauge.GRAVITY, top, bottom, otherTop)
        val aside = BlockPos(12, 80, 12)
        val branched = run.withAnchor(aside).linked(bottom, aside, Gauge.GRAVITY, holdsLaidTrack = false)
        check((branched as? TrackNetwork.Result.Refused)?.why == LinkRefusal.GRAVITY_TRACK_BRANCHING)
        val carTrack = run.withAnchor(aside).linked(bottom, aside, Gauge.STANDARD, holdsLaidTrack = false)
        check((carTrack as? TrackNetwork.Result.Refused)?.why == LinkRefusal.GRAVITY_TRACK_MEETS_CAR_TRACK)
        val carRun = laid(Gauge.STANDARD, top, bottom)
        val ontoCarTrack = carRun.withAnchor(aside).linked(bottom, aside, Gauge.GRAVITY, holdsLaidTrack = false)
        check((ontoCarTrack as? TrackNetwork.Result.Refused)?.why == LinkRefusal.GRAVITY_TRACK_MEETS_CAR_TRACK)
    }
})
