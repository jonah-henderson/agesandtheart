package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ball.BallAt
import co.voik.agesandtheart.locomotion.ball.SwitchBlock
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.ball.BallRolling
import co.voik.agesandtheart.locomotion.ball.BallStep
import co.voik.agesandtheart.locomotion.ball.CrystaliserBlock
import co.voik.agesandtheart.locomotion.ball.Roll
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Booster
import co.voik.agesandtheart.locomotion.track.BoosterPower
import co.voik.agesandtheart.locomotion.track.RailSupports
import co.voik.agesandtheart.locomotion.track.SupportGrip
import co.voik.agesandtheart.locomotion.track.SpinnerSetting
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.SwitchSetting
import co.voik.agesandtheart.locomotion.track.End as TrackEnd
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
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

    /** Whether [steps] left the track somewhere along it, rather than off the end of the track. */
    fun leftTheTrackMidway(network: TrackNetwork, steps: List<BallStep>): Boolean {
        val trackEnds = network.links.flatMap { link ->
            listOf(link.from to 0.0, link.to to network.lengthOf(link))
                .filter { (end, _) -> network.linksAt(end.anchor).size == 1 }
                .map { (_, along) -> BallRolling.middleOf(network, BallAt(link, along, 0.0)) }
        }
        fun isOffAnEnd(where: Vec3) = trackEnds.any { it.distanceTo(where) < 0.05 }
        return steps.any { it is BallStep.Flying && !isOffAnEnd(it.where) }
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

    test("a ball rolling off the end of its track flies on from there the way it rolled") {
        val slope = laid(Gauge.GRAVITY, top, bottom)
        val steps = rolled(slope, 2_000)
        val last = steps.last()
        check(last is BallStep.Flying) { "it flew off" }
        val span = slope.links.single()
        val end = BallRolling.middleOf(slope, BallAt(span, slope.lengthOf(span), 0.0))
        check(last.where.distanceTo(end) < 0.01) { "from where its track ends" }
        val way = BallRolling.trackOf(slope, span).towardAt(slope.lengthOf(span))
        val before = (steps[steps.size - 2] as BallStep.Rolled).at.speed
        check(last.velocity.normalize().distanceTo(way) < 1.0e-6 && last.velocity.length() >= before * 0.9) { "on along the track, as fast" }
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

    test("a ball rolling into a dismount station is brought to rest at its anchor and held there") {
        val stationAt = BlockPos(0, 80, 24)
        val withStation = laid(Gauge.GRAVITY, top, bottom, stationAt).withDismountStation(stationAt)
        val station = withStation.links.first { it.touches(stationAt) }
        val steps = rolled(withStation, 2_000)
        val arrival = steps.indexOfFirst { it is BallStep.Arrived }
        check(arrival > 0) { "it arrived" }
        val arrived = steps[arrival] as BallStep.Arrived
        val stationEnd = if (station.to.anchor == stationAt) withStation.lengthOf(station) else 0.0
        check(arrived.at.link == station && arrived.at.along == stationEnd) { "at the station's anchor" }
        check(steps.drop(arrival).all { it == arrived }) { "and held there" }
        val onTheWayIn = steps.take(arrival).mapNotNull { (it as? BallStep.Rolled)?.at }.filter { it.link == station }
        check(onTheWayIn.zipWithNext().all { (before, after) -> abs(after.speed) <= abs(before.speed) + 1.0e-9 }) { "braking all the way in" }
        val replay = BallRolling.Replay(Roll(BallAt(withStation.links.first(), 0.0, 0.0), since = 0))
        replay.at(withStation, 2_000)
        check(replay.endedAt == arrival.toLong()) { "the replay knows when it arrived" }
    }

    test("a dismount station is kept through the codec, and let go of with its anchor") {
        val withStation = laid(Gauge.GRAVITY, top, bottom).withDismountStation(bottom)
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, withStation).getOrThrow()
        val loaded = TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow()
        check(loaded.isADismountStation(bottom))
        check(withStation.withoutAnchor(bottom).dismountStations.isEmpty()) { "it went with the anchor" }
    }

    test("a ball still forming waits where its roll starts until it is sent") {
        val dip = laid(Gauge.GRAVITY, top, bottom, otherTop)
        val start = BallAt(dip.links.first(), 0.0, 0.0)
        val replay = BallRolling.Replay(Roll(start, since = 100, formedAt = BallRolling.middleOf(dip, start), formsFor = 40, dropsFor = 5))
        check(replay.roll.formingFrom == 55L)
        check(replay.at(dip, 80) == BallStep.Rolled(start)) { "it has not set off" }
        check(replay.at(dip, 101) == BallRolling.step(dip, start)) { "and sets off once sent" }
        val saved = Roll.CODEC.encodeStart(JsonOps.INSTANCE, replay.roll).getOrThrow()
        check(Roll.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow() == replay.roll) { "its forming is kept through the codec" }
    }

    test("a span of gravity track is made closed and open again where it lies, and car track never") {
        val open = laid(Gauge.GRAVITY, top, bottom, otherTop)
        val span = open.links.first()
        val closed = open.withSpanRegauged(span, Gauge.CLOSED_GRAVITY)
        check(closed.links.map { it.gauge } == listOf(Gauge.CLOSED_GRAVITY, Gauge.GRAVITY)) { "only that span is closed" }
        val closedSpan = closed.links.first()
        check(closed.spanTrackOf(closedSpan).pointAt(3.0).distanceTo(open.spanTrackOf(span).pointAt(3.0)) < 1.0e-9) { "where it lay" }
        check(closed.withSpanRegauged(closedSpan, Gauge.GRAVITY).links == open.links) { "and opened again" }
        check(open.withSpanRegauged(span, Gauge.GRAVITY) === open) { "already open" }
        check(open.withSpanRegauged(span, Gauge.STANDARD) === open) { "never car track" }
    }

    test("a crystaliser drops its ball onto the highest gravity track beneath it, however far down, and lets it fall with none") {
        val low = laid(Gauge.GRAVITY, BlockPos(0, 60, 0), BlockPos(0, 60, 20))
        val formedAt = CrystaliserBlock.formedBeneath(BlockPos(0, 100, 10))
        val found = checkNotNull(CrystaliserBlock.trackBeneath(low, formedAt)) { "forty blocks down is not too far" }
        val landsAt = BallRolling.middleOf(low, found)
        check(abs(landsAt.x - formedAt.x) < 0.75 && abs(landsAt.z - formedAt.z) < 0.75) { "straight beneath it" }
        check(CrystaliserBlock.trackBeneath(low, CrystaliserBlock.formedBeneath(BlockPos(5, 100, 10))) == null) { "none to the side" }
        check(CrystaliserBlock.trackBeneath(low, CrystaliserBlock.formedBeneath(BlockPos(0, 55, 10))) == null) { "none above" }
        val crossing = low.withAnchor(BlockPos(-10, 80, 10)).withAnchor(BlockPos(10, 80, 10))
            .linked(BlockPos(-10, 80, 10), BlockPos(10, 80, 10), Gauge.GRAVITY, holdsLaidTrack = false)
        val both = (crossing as TrackNetwork.Result.Done).value
        val higher = checkNotNull(CrystaliserBlock.trackBeneath(both, formedAt))
        check(BallRolling.middleOf(both, higher).y > 75) { "the higher of two" }
        val falling = BallRolling.Replay(Roll(null, since = 10, formedAt = formedAt, formsFor = 20))
        val atFirst = falling.at(low, 10)
        check(atFirst is BallStep.Flying && atFirst.where.distanceTo(formedAt) < 1.0e-9) { "it falls from where it formed" }
        check((falling.at(low, 30) as BallStep.Flying).where.y < formedAt.y - 1) { "and falls" }
        val saved = Roll.CODEC.encodeStart(JsonOps.INSTANCE, falling.roll).getOrThrow()
        check(Roll.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow() == falling.roll) { "kept through the codec with no start" }
    }

    /** Every tick of a ball sent up from the first anchor of [network] at [speed], until its roll ends or [ticks] pass. */
    fun sentUp(network: TrackNetwork, speed: Double, ticks: Int): List<BallStep> =
        generateSequence<BallStep>(BallStep.Rolled(BallAt(network.links.first(), 0.0, speed))) { step ->
            (step as? BallStep.Rolled)?.let { BallRolling.step(network, it.at) }
        }.take(ticks).toList()

    val crestFoot = BlockPos(0, 80, 0)
    val crest = BlockPos(0, 83, 10)
    val farFoot = BlockPos(0, 80, 20)

    val loopAnchors = listOf(BlockPos(0, 80, -10), BlockPos(0, 80, 6), BlockPos(0, 86, 12), BlockPos(0, 92, 6), BlockPos(1, 86, 0), BlockPos(1, 80, 6), BlockPos(1, 80, 22))

    /**
     * A loop of [gauge] climbing from the south, over the top heading back, and out a block east of where it came in, its
     * sides' anchors turned straight up and its top's level, laid in the order [anchors] gives.
     */
    fun loopOf(gauge: Gauge, anchors: List<BlockPos> = loopAnchors, holdsLaidTrack: Boolean = false): TrackNetwork {
        val turned = TrackNetwork(anchors.toSet(), emptyList())
            .withTurn(loopAnchors[2], AnchorTurn(yaw = 0, pitch = 18))
            .withTurn(loopAnchors[3], AnchorTurn(yaw = 0, pitch = 0))
            .withTurn(loopAnchors[4], AnchorTurn(yaw = 0, pitch = 18))
        return anchors.zipWithNext().fold(turned) { network, (from, to) ->
            when (val linked = network.linked(from, to, gauge, holdsLaidTrack = holdsLaidTrack)) {
                is TrackNetwork.Result.Done -> linked.value
                is TrackNetwork.Result.Refused -> error("${linked.why} laying $from to $to")
            }
        }
    }

    val loopTop = BlockPos(0, 92, 6)
    val loopExit = BlockPos(1, 80, 22)

    test("up runs on through a loop's anchors, and points down at its top") {
        val loop = loopOf(Gauge.GRAVITY)
        val ups = loop.links.map { link -> BallRolling.trackOf(loop, link).let { BallRolling.upAt(it, 0.0) to BallRolling.upAt(it, it.length) } }
        ups.zipWithNext().forEach { (before, after) -> check(before.second.distanceTo(after.first) < 0.05) { "unbroken through an anchor" } }
        val atTheTop = loop.links.first { it.to.anchor == loopTop }.let { link -> BallRolling.trackOf(loop, link).let { BallRolling.upAt(it, it.length) } }
        check(atTheTop.y < -0.99)
    }

    test("track laid either way round comes out the same, through anchors turned before it was laid") {
        val forward = loopOf(Gauge.GRAVITY, holdsLaidTrack = true)
        val backward = loopOf(Gauge.GRAVITY, loopAnchors.reversed(), holdsLaidTrack = true)
        for ((here, next) in loopAnchors.zipWithNext()) {
            fun spanIn(network: TrackNetwork) = network.links.first { it.touches(here) && it.touches(next) }
            fun pointsAlong(network: TrackNetwork): List<Vec3> {
                val span = spanIn(network)
                val track = BallRolling.trackOf(network, span)
                val shares = (0..8).map { it / 8.0 }.let { if (span.from.anchor == here) it else it.reversed() }
                return shares.map { track.pointAt(track.length * it) }
            }
            val apart = pointsAlong(forward).zip(pointsAlong(backward)).maxOf { (one, other) -> one.distanceTo(other) }
            check(apart < 1.0e-6) { "the span from $here to $next lies the same" }
        }
        check(sentUp(backward, 1.5, 400).any { (it as? BallStep.Rolled)?.at?.link?.touches(loopExit) == true }) { "and a ball goes round it" }
    }

    test("a ball takes a loop fast enough to hold on at the top, and falls from it too slow") {
        val loop = loopOf(Gauge.GRAVITY)
        val fast = sentUp(loop, 1.5, 400)
        check(!leftTheTrackMidway(loop, fast) && fast.any { (it as? BallStep.Rolled)?.at?.link?.touches(loopExit) == true }) { "round and out" }
        val slow = sentUp(loop, 1.1, 400)
        val fellFrom = slow.zipWithNext().firstOrNull { (_, after) -> after is BallStep.Flying }?.first as? BallStep.Rolled
        check(fellFrom?.at?.link?.touches(loopTop) == true) { "it fell near the top" }
        val closedLoop = loopOf(Gauge.CLOSED_GRAVITY)
        check(!leftTheTrackMidway(closedLoop, sentUp(closedLoop, 1.1, 400))) { "closed track holds it" }
    }

    test("a ball takes a crest of open track slowly enough to hold on, and leaves it too fast") {
        val open = laid(Gauge.GRAVITY, crestFoot, crest, farFoot)
        check(leftTheTrackMidway(open, sentUp(open, 1.5, 200))) { "the fast one flew off" }
        val slow = sentUp(open, 0.8, 200)
        check(!leftTheTrackMidway(open, slow)) { "the slow one held on" }
        check(slow.any { (it as? BallStep.Rolled)?.at?.link?.touches(farFoot) == true }) { "and went over the top" }
    }

    test("closed track holds a ball on however fast it takes a crest") {
        val closed = laid(Gauge.CLOSED_GRAVITY, crestFoot, crest, farFoot)
        check(!leftTheTrackMidway(closed, sentUp(closed, 1.5, 200)))
    }

    test("a ball off its track flies on under gravity alone") {
        val open = laid(Gauge.GRAVITY, crestFoot, crest, farFoot)
        val replay = BallRolling.Replay(Roll(BallAt(open.links.first(), 0.0, 1.5), since = 0))
        val left = (0L..200L).first { replay.at(open, it) is BallStep.Flying }
        val flown = (left..left + 10).map { replay.at(open, it) as BallStep.Flying }
        flown.zipWithNext().forEach { (before, after) ->
            check(after.where.subtract(before.where).distanceTo(before.velocity.subtract(0.0, BallRolling.PULL / 2, 0.0)) < 1.0e-9) { "it moved as it was flying" }
            check(abs(before.velocity.y - after.velocity.y - BallRolling.PULL) < 1.0e-9) { "falling faster each tick" }
        }
    }

    val switchAt = BlockPos(0, 80, 10)

    /** A switch's turn as a player facing south leaves it: its branches leave southward. */
    val FACING_SOUTH = AnchorTurn.NONE.facing(0.0, SwitchBlock.FACING_STRIDE_DEGREES)
    val switchIn = BlockPos(0, 85, 0)
    val leftBranchEnd = BlockPos(4, 78, 22)
    val rightBranchEnd = BlockPos(-4, 78, 22)

    /** Gravity track running down from the north into a switch, branching south to its left and right, laid in [order]. */
    fun switched(order: List<Pair<BlockPos, BlockPos>> = listOf(switchIn to switchAt, switchAt to leftBranchEnd, switchAt to rightBranchEnd)): TrackNetwork {
        val placed = TrackNetwork(setOf(switchAt, switchIn, leftBranchEnd, rightBranchEnd), emptyList()).withSwitch(switchAt).withTurn(switchAt, FACING_SOUTH)
        return order.fold(placed) { network, (from, to) ->
            when (val linked = network.linked(from, to, Gauge.GRAVITY)) {
                is TrackNetwork.Result.Done -> linked.value
                is TrackNetwork.Result.Refused -> error("${linked.why} laying $from to $to")
            }
        }
    }

    fun List<BallStep>.reached(anchor: BlockPos) = any { (it as? BallStep.Rolled)?.at?.link?.touches(anchor) == true }

    test("a switch takes one span of gravity track on one side and two on the other, and no car track") {
        val network = switched()
        val sideStub = BlockPos(0, 78, 24).let { network.withAnchor(it) to it }
        check((sideStub.first.linked(switchAt, sideStub.second, Gauge.GRAVITY) as? TrackNetwork.Result.Refused)?.why == LinkRefusal.GRAVITY_TRACK_BRANCHING) { "no third branch" }
        val behind = BlockPos(0, 85, -4).let { network.withAnchor(it) to it }
        check((behind.first.linked(switchAt, behind.second, Gauge.GRAVITY) as? TrackNetwork.Result.Refused)?.why == LinkRefusal.GRAVITY_TRACK_BRANCHING) { "no second way in" }
        val bare = TrackNetwork(setOf(switchAt, switchIn), emptyList()).withSwitch(switchAt).withTurn(switchAt, FACING_SOUTH)
        check((bare.linked(switchIn, switchAt, Gauge.STANDARD) as? TrackNetwork.Result.Refused)?.why == LinkRefusal.SWITCH_TAKES_ONLY_GRAVITY_TRACK)
        val inByItsBack = (bare.linked(switchIn, switchAt, Gauge.GRAVITY) as TrackNetwork.Result.Done).value
        check(inByItsBack.linksAt(TrackEnd(switchAt, Side.BACK)).isNotEmpty()) { "track from behind it comes in at its back, laid first" }
        val secondIn = BlockPos(3, 85, 0).let { inByItsBack.withAnchor(it).linked(it, switchAt, Gauge.GRAVITY) }
        check((secondIn as? TrackNetwork.Result.Refused)?.why == LinkRefusal.GRAVITY_TRACK_BRANCHING) { "and only one" }
        val ways = network.switchWaysAt(switchAt)
        check(ways.left?.touches(leftBranchEnd) == true && ways.right?.touches(rightBranchEnd) == true) { "left, then right, looking out" }
        check(ways.stem?.touches(switchIn) == true)
        val loneRight = switched(listOf(switchIn to switchAt, switchAt to rightBranchEnd)).switchWaysAt(switchAt)
        check(loneRight.left == null && loneRight.right?.touches(rightBranchEnd) == true) { "a lone branch is the side it leaves toward" }
    }

    test("a ball through a switch whose set branch is not laid is flung out along that branch's line") {
        val onlyIn = switched(listOf(switchIn to switchAt))
        val start = BallAt(onlyIn.links.single(), 0.0, 0.0).let { at -> if (at.link.from.anchor == switchIn) at else at.copy(along = onlyIn.lengthOf(at.link)) }
        fun flungFrom(on: TrackNetwork): BallStep {
            val steps = generateSequence<BallStep>(BallStep.Rolled(start)) { step -> (step as? BallStep.Rolled)?.let { BallRolling.step(on, it.at) } }.take(600).toList()
            return steps.last()
        }
        val setLeft = flungFrom(onlyIn)
        check(setLeft is BallStep.Flying) { "flung, not shattered: $setLeft" }
        val setRight = flungFrom(onlyIn.withSwitchThrown(switchAt, 0))
        check(setRight is BallStep.Flying) { "flung, not shattered: $setRight" }
        // Looking south out of the switch, its left is east and its right west.
        check(setLeft.velocity.x > 0 && setRight.velocity.x < 0) { "out along the set branch: ${setLeft.velocity} then ${setRight.velocity}" }
        val loneRight = switched(listOf(switchIn to switchAt, switchAt to rightBranchEnd))
        check(flungFrom(loneRight) is BallStep.Flying) { "set to the unlaid left, flung" }
        val thrownOntoIt = generateSequence<BallStep>(BallStep.Rolled(start)) { step -> (step as? BallStep.Rolled)?.let { BallRolling.step(loneRight.withSwitchThrown(switchAt, 0), it.at) } }.take(600).toList()
        check(thrownOntoIt.reached(rightBranchEnd)) { "set to the laid right, down it" }
    }

    test("a ball takes the branch its switch is set to, laid in any order") {
        val laidBackwards = listOf(rightBranchEnd to switchAt, leftBranchEnd to switchAt, switchAt to switchIn)
        for (network in listOf(switched(), switched(laidBackwards))) {
            val start = BallAt(network.links.first { it.touches(switchIn) }, 0.0, 0.0).let { at -> if (at.link.from.anchor == switchIn) at else at.copy(along = network.lengthOf(at.link)) }
            fun rolledFrom(on: TrackNetwork) = generateSequence<BallStep>(BallStep.Rolled(start)) { step -> (step as? BallStep.Rolled)?.let { BallRolling.step(on, it.at) } }.take(600).toList()
            val setLeft = rolledFrom(network)
            check(setLeft.reached(leftBranchEnd) && !setLeft.reached(rightBranchEnd)) { "left as it was placed" }
            val setRight = rolledFrom(network.withSwitchThrown(switchAt, 0))
            check(setRight.reached(rightBranchEnd) && !setRight.reached(leftBranchEnd)) { "right once thrown" }
        }
    }

    test("a ball coming in by the branch its switch is set to goes on by the one span, and by the other shatters") {
        fun cameInBy(branchEnd: BlockPos, network: TrackNetwork): List<BallStep> {
            val branch = network.links.first { it.touches(branchEnd) }
            val towardTheSwitch = if (branch.from.anchor == branchEnd) BallAt(branch, 0.0, 1.0) else BallAt(branch, network.lengthOf(branch), -1.0)
            return generateSequence<BallStep>(BallStep.Rolled(towardTheSwitch)) { step -> (step as? BallStep.Rolled)?.let { BallRolling.step(network, it.at) } }.take(600).toList()
        }
        val setLeft = switched()
        check(cameInBy(leftBranchEnd, setLeft).reached(switchIn)) { "out by the way in" }
        val fromTheOther = cameInBy(rightBranchEnd, setLeft)
        check(!fromTheOther.reached(switchIn) && fromTheOther.last() is BallStep.Shattered) { "shattered at the switch" }
        check(cameInBy(rightBranchEnd, setLeft.withSwitchThrown(switchAt, 0)).reached(switchIn)) { "until it is thrown" }
    }

    test("a switch thrown before a ball comes to it sends it the new way from there, its run kept up to the switch") {
        val network = switched()
        val start = BallAt(network.links.first { it.touches(switchIn) }, 0.0, 0.0).let { at -> if (at.link.from.anchor == switchIn) at else at.copy(along = network.lengthOf(at.link)) }
        val passes = generateSequence(0L to (BallStep.Rolled(start) as BallStep)) { (time, step) -> (step as? BallStep.Rolled)?.let { time + 1 to BallRolling.step(network, it.at) } }
            .first { (_, step) -> (step as? BallStep.Rolled)?.at?.link?.touches(switchIn) == false }.first
        val later = passes + 40
        fun replayed(on: TrackNetwork) = BallRolling.Replay(Roll(start, since = 0)).also { it.at(on, later) }
        fun wentRight(step: BallStep) = when (step) {
            is BallStep.Rolled -> step.at.link.touches(rightBranchEnd)
            is BallStep.Shattered -> step.where.distanceTo(Vec3.atCenterOf(rightBranchEnd)) < 2
            is BallStep.Flying -> step.where.x < rightBranchEnd.x + 1 && step.velocity.x < 0
            else -> false
        }

        val thrownAfter = network.withSwitchThrown(switchAt, passes + 5)
        check(replayed(network).at(thrownAfter, later) == replayed(network).at(network, later)) { "a ball past it keeps its way" }

        val thrownBefore = network.withSwitchThrown(switchAt, passes - 5)
        val heardLate = replayed(network).at(thrownBefore, later)
        val heardInTime = BallRolling.Replay(Roll(start, since = 0)).at(thrownBefore, later)
        check(heardLate == heardInTime) { "heard of late, the run comes out as if worked out on it all along" }
        check(wentRight(heardLate))

        val thrownTwice = network.withSwitchThrown(switchAt, passes - 5).withSwitchThrown(switchAt, passes + 5)
        val throughBoth = BallRolling.Replay(Roll(start, since = 0)).at(thrownTwice, later)
        check(wentRight(throughBoth)) { "the first throw sent it right, the second came after" }
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, network.withSwitchThrown(switchAt, 42)).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().switchAt(switchAt) == SwitchSetting(isThrown = true, thrownOver = listOf(42)))
    }

    /** [network] with a booster in every cell beneath its first span, powered as [isPowered] says, pushing toward [toward]. */
    fun boostedAll(network: TrackNetwork, isPowered: Boolean, toward: BlockPos): TrackNetwork {
        val link = network.links.first()
        return RailSupports.placesAlong(network.spanTrackOf(link), listOf(SupportGrip.BOTTOM)).fold(network) { boosted, place ->
            boosted.withBooster(place.cell, Booster(link.spanned, toward, BoosterPower(isPowered)))
        }
    }

    fun restingAt(network: TrackNetwork, anchor: BlockPos): BallAt {
        val link = network.links.first()
        return BallAt(link, if (link.from.anchor == anchor) 0.5 else network.lengthOf(link) - 0.5, 0.0)
    }

    fun stepsFrom(network: TrackNetwork, start: BallAt, ticks: Int) =
        generateSequence<BallStep>(BallStep.Rolled(start)) { step -> (step as? BallStep.Rolled)?.let { BallRolling.step(network, it.at) } }.take(ticks).toList()

    val levelStart = BlockPos(0, 80, 0)
    val levelEnd = BlockPos(0, 80, 20)

    test("powered boosters set a ball at rest off the way they face, however the span was laid") {
        for (laid in listOf(laid(Gauge.GRAVITY, levelStart, levelEnd), laid(Gauge.GRAVITY, levelEnd, levelStart))) {
            val unboosted = stepsFrom(laid, restingAt(laid, levelStart), 100)
            check(unboosted.all { it == unboosted.first() }) { "level track holds a ball still" }
            val boosted = boostedAll(laid, isPowered = true, toward = levelEnd)
            val steps = stepsFrom(boosted, restingAt(boosted, levelStart), 400)
            val speeds = steps.mapNotNull { (it as? BallStep.Rolled)?.at?.speed?.let(::abs) }
            check(speeds.zipWithNext().take(20).all { (before, after) -> after > before }) { "speeding up all the while" }
            check(steps.last() is BallStep.Flying) { "off the far end" }
            val pushedBack = stepsFrom(boostedAll(laid, isPowered = true, toward = levelStart), restingAt(laid, levelEnd), 400)
            check(pushedBack.last() is BallStep.Flying && pushedBack.reached(levelStart)) { "and back the other way" }
        }
    }

    test("unpowered boosters bring a ball coming down onto them to a stop, and hold it") {
        val slope = laid(Gauge.GRAVITY, BlockPos(0, 84, 0), BlockPos(0, 80, 20))
        val start = restingAt(slope, BlockPos(0, 84, 0))
        check(stepsFrom(slope, start, 400).last() is BallStep.Flying) { "unbraked, it runs off the end" }
        val braked = stepsFrom(boostedAll(slope, isPowered = false, toward = BlockPos(0, 80, 20)), start, 400)
        check(braked.all { it is BallStep.Rolled }) { "braked, it never reaches the end" }
        check(braked.takeLast(50).all { it == braked.last() }) { "and is held still" }
    }

    test("boosters powered once a ball is on them push it from then, a late hearing worked out alike") {
        val unpowered = boostedAll(laid(Gauge.GRAVITY, levelStart, levelEnd), isPowered = false, toward = levelEnd)
        val start = restingAt(unpowered, levelStart)
        val poweredAt20 = unpowered.boosters.keys.fold(unpowered) { network, cell -> network.withBoosterPowered(cell, true, 20) }
        val heardLate = BallRolling.Replay(Roll(start, since = 0)).also { it.at(unpowered, 60) }.at(poweredAt20, 60)
        val heardInTime = BallRolling.Replay(Roll(start, since = 0)).at(poweredAt20, 60)
        check(heardLate == heardInTime) { "worked out alike" }
        val atTwenty = BallRolling.Replay(Roll(start, since = 0)).at(poweredAt20, 20)
        check(atTwenty == BallStep.Rolled(start)) { "still until it was powered" }
        check(((heardLate as BallStep.Rolled).at.speed) != 0.0) { "and rolling after" }
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, poweredAt20).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().boosters == poweredAt20.boosters)
        check(poweredAt20.withoutAnchor(levelEnd).boosters.isEmpty()) { "gone with their span" }
    }

    test("a detector is told of every ball over it, however fast, and kept with its span") {
        val laid = laid(Gauge.GRAVITY, levelStart, levelEnd)
        val link = laid.links.first()
        val places = RailSupports.placesAlong(laid.spanTrackOf(link), listOf(SupportGrip.BOTTOM))
        val cell = places[places.size / 2].cell
        val watched = laid.withDetector(cell, link.spanned)
        for (speed in listOf(0.3, 1.0, 1.9)) {
            val start = BallAt(link, if (link.from.anchor == levelStart) 0.5 else laid.lengthOf(link) - 0.5, if (link.from.anchor == levelStart) speed else -speed)
            val replay = BallRolling.Replay(Roll(start, since = 0))
            val toldOn = (1L..100L).filter { tick -> replay.at(watched, tick); cell in replay.detectorsPassedInTickTo(tick) }
            check(toldOn.isNotEmpty()) { "told at $speed" }
            check(toldOn.zipWithNext().all { (before, after) -> after == before + 1 }) { "in one run of ticks at $speed" }
        }
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, watched).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().detectors == watched.detectors)
        check(watched.withoutAnchor(levelEnd).detectors.isEmpty()) { "gone with their span" }
    }

    val spinnerAt = BlockPos(0, 80, 0)
    val spinnerIn = BlockPos(0, 84, -20)
    val eastFar = BlockPos(26, 78, 0)
    val westFar = BlockPos(-26, 78, 0)

    val northEntry = BlockPos.containing(TrackNetwork(setOf(spinnerAt), emptyList()).withSpinner(spinnerAt).spinnerEntryAt(spinnerAt, 6))

    /** A spinner fed from the north through its entry there, with track begun at its east and west exits; and those exits' anchors. */
    fun spun(): Pair<TrackNetwork, Pair<BlockPos, BlockPos>> {
        val placed = TrackNetwork(setOf(spinnerAt, spinnerIn, eastFar, westFar), emptyList()).withSpinner(spinnerAt)
        val east = BlockPos.containing(placed.spinnerExitAt(spinnerAt, 0))
        val west = BlockPos.containing(placed.spinnerExitAt(spinnerAt, 4))
        val withExits = placed.withSpinnerExit(spinnerAt, 0, east).withSpinnerExit(spinnerAt, 4, west).withSpinnerEntry(spinnerAt, 6, northEntry)
        val laid = listOf(spinnerIn to northEntry, east to eastFar, west to westFar).fold(withExits) { network, (from, to) ->
            when (val linked = network.linked(from, to, Gauge.GRAVITY)) {
                is TrackNetwork.Result.Done -> linked.value
                is TrackNetwork.Result.Refused -> error("${linked.why} laying $from to $to")
            }
        }
        return laid to (east to west)
    }

    fun spinnerStart(network: TrackNetwork): BallAt {
        val link = network.links.first { it.touches(spinnerIn) }
        return BallAt(link, if (link.from.anchor == spinnerIn) 0.5 else network.lengthOf(link) - 0.5, 0.0)
    }

    fun runOf(network: TrackNetwork, ticks: Long = 400): List<BallStep> {
        val replay = BallRolling.Replay(Roll(spinnerStart(network), since = 0))
        return (0L..ticks).map { replay.at(network, it) }
    }

    fun List<BallStep>.landedBy(anchor: BlockPos) = any { step -> (step as? BallStep.Rolled)?.at?.let { it.link.touches(anchor) && abs(it.speed) > 0 } == true }

    test("a spinner catches a ball, spins it, and throws it onto the exit it is set to") {
        val (network, exits) = spun()
        val (east, west) = exits
        val run = runOf(network)
        val firstSpun = run.indexOfFirst { it is BallStep.Spinning }
        check(firstSpun > 0) { "caught" }
        val spun = run.filterIsInstance<BallStep.Spinning>()
        val northHoop = network.spinnerHoopAt(spinnerAt, 6 * Math.PI / 4)
        check(spun.any { it.where.distanceTo(northHoop) < 1.0e-6 }) { "eased into the hoop facing its entry" }
        check(spun.zipWithNext().all { (before, after) -> after.where.distanceTo(before.where) < 1.5 }) { "carried round without a jump" }
        val firstFlown = run.indexOfFirst { it is BallStep.Flying }
        check(firstFlown > firstSpun) { "spun, then thrown" }
        check(run.landedBy(east) && !run.landedBy(west)) { "onto the east exit" }
        val landed = run.first { step -> (step as? BallStep.Rolled)?.at?.link?.touches(east) == true } as BallStep.Rolled
        val thrownFrom = (run[firstFlown] as BallStep.Flying).where
        val landedAt = BallRolling.middleOf(network, landed.at)
        val lastInFlight = run.subList(firstFlown, run.indexOf(landed)).last { it is BallStep.Flying } as BallStep.Flying
        check(lastInFlight.where.distanceTo(landedAt) < 0.6) { "comes down where its track begins" }
        check(thrownFrom.distanceTo(network.spinnerHoopAt(spinnerAt, 0.0)) < 0.1) { "thrown from the hoop facing its exit" }
        check(thrownFrom.distanceTo(landedAt) > 2) { "through the air" }
        val westward = network.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 4), 0)
        check(runOf(westward).landedBy(west)) { "set west, onto the west exit" }
        val nowhere = network.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 2), 0)
        check(runOf(nowhere).last() is BallStep.Flying) { "with no track there, it flies on" }
        check(network.nextSpinnerExit(spinnerAt) == 4 && westward.nextSpinnerExit(spinnerAt) == 0) { "set round the exits with track" }
    }

    test("a spinner set while a ball comes to it throws it as set when it was caught, a late hearing worked out alike") {
        val (network, exits) = spun()
        val caughtAt = runOf(network).indexOfFirst { it is BallStep.Spinning }.toLong()
        val setBefore = network.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 4), caughtAt - 10)
        val heardLate = BallRolling.Replay(Roll(spinnerStart(network), since = 0)).also { it.at(network, caughtAt + 5) }
        val inTime = BallRolling.Replay(Roll(spinnerStart(network), since = 0))
        check((caughtAt + 5..300L).all { heardLate.at(setBefore, it) == inTime.at(setBefore, it) }) { "worked out alike" }
        check(runOf(setBefore).landedBy(exits.second)) { "thrown west" }
        val setAfter = network.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 4), caughtAt + 2)
        check(runOf(setAfter).landedBy(exits.first)) { "set once it was caught, still thrown east" }
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, setAfter).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().spinners == setAfter.spinners)
        check(network.withoutAnchor(exits.first).spinnerAt(spinnerAt)?.exits?.keys == setOf(4)) { "an exit goes with its anchor" }
        check(network.withoutAnchor(northEntry).spinnerAt(spinnerAt)?.entries?.isEmpty() == true) { "and an entry" }
        check(6 !in network.freeSpinnerExitsOf(spinnerAt) && 6 !in network.freeSpinnerEntriesOf(spinnerAt)) { "a heading holds one or the other" }
        val bare = TrackNetwork(setOf(spinnerAt, spinnerIn), emptyList()).withSpinner(spinnerAt)
        for (gauge in listOf(Gauge.GRAVITY, Gauge.STANDARD)) {
            check((bare.linked(spinnerIn, spinnerAt, gauge) as? TrackNetwork.Result.Refused)?.why == LinkRefusal.SPINNER_TAKES_TRACK_ABOUT_IT) { "no track into the spinner itself" }
        }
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
