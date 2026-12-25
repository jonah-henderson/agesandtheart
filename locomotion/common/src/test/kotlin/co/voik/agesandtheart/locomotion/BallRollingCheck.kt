package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ball.BallAt
import co.voik.agesandtheart.locomotion.ball.SwitchBlock
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.ball.BallRolling
import co.voik.agesandtheart.locomotion.ball.BallStep
import co.voik.agesandtheart.locomotion.ball.CatchConePlacing
import co.voik.agesandtheart.locomotion.ball.ConeMouth
import co.voik.agesandtheart.locomotion.ball.CrystaliserBlock
import co.voik.agesandtheart.locomotion.ball.Landing
import co.voik.agesandtheart.locomotion.ball.Roll
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Booster
import co.voik.agesandtheart.locomotion.track.BoosterPower
import co.voik.agesandtheart.locomotion.track.RailSupports
import co.voik.agesandtheart.locomotion.track.SupportGrip
import co.voik.agesandtheart.locomotion.track.SpinnerSetting
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.SpinnerPoint
import co.voik.agesandtheart.locomotion.track.SwitchSetting
import co.voik.agesandtheart.locomotion.track.SwitchWay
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
        val flown = (left..200L).map { replay.at(open, it) }.takeWhile { it is BallStep.Flying }.filterIsInstance<BallStep.Flying>()
        check(flown.size > 2) { "it flew for ${flown.size} ticks" }
        flown.zipWithNext().forEach { (before, after) ->
            check(after.where.subtract(before.where).distanceTo(before.velocity.subtract(0.0, BallRolling.PULL / 2, 0.0)) < 1.0e-9) { "it moved as it was flying" }
            check(abs(before.velocity.y - after.velocity.y - BallRolling.PULL) < 1.0e-9) { "falling faster each tick" }
        }
    }

    /** Separate runs of track, each of its gauge through its anchors. */
    fun laidApart(vararg runs: Pair<Gauge, List<BlockPos>>): TrackNetwork {
        val bare = TrackNetwork(runs.flatMap { it.second }.toSet(), emptyList())
        return runs.fold(bare) { network, (gauge, anchors) ->
            anchors.zipWithNext().fold(network) { laidSoFar, (from, to) ->
                (laidSoFar.linked(from, to, gauge, holdsLaidTrack = false) as TrackNetwork.Result.Done).value
            }
        }
    }

    val ramp = Gauge.GRAVITY to listOf(top, bottom, BlockPos(0, 80, 20))
    fun offTheRamp(network: TrackNetwork) =
        BallRolling.Replay(Roll(BallAt(network.links.first { it.touches(top) && it.touches(bottom) }, 0.0, 0.0), since = 0))

    /** Where a ball's middle is drawn at each tick of [replay] up to [ticks]. */
    fun middles(network: TrackNetwork, replay: BallRolling.Replay, ticks: LongRange): List<Vec3> = ticks.map { tick ->
        when (val step = replay.at(network, tick)) {
            is BallStep.Rolled -> BallRolling.middleOf(network, step.at).add(replay.settlingAt(tick))
            is BallStep.Flying -> step.where
            else -> error("neither rolling nor flying at tick $tick: $step")
        }
    }

    /** The tick and place [replay] first comes back to track at after flying, within [ticks]. */
    fun landingOf(network: TrackNetwork, replay: BallRolling.Replay, ticks: Long = 200): Pair<Long, BallAt>? {
        val leaves = (0..ticks).firstOrNull { replay.at(network, it) is BallStep.Flying } ?: return null
        return (leaves..ticks).firstNotNullOfOrNull { tick -> (replay.at(network, tick) as? BallStep.Rolled)?.let { tick to it.at } }
    }

    test("a ball jumps a gap onto lower track and rolls on, keeping its speed along it, without a jolt") {
        for (gauge in listOf(Gauge.GRAVITY, Gauge.CLOSED_GRAVITY)) {
            val beyond = if (gauge == Gauge.GRAVITY) BlockPos(0, 77, 24) else BlockPos(0, 79, 25)
            val gap = laidApart(ramp, gauge to listOf(beyond, beyond.offset(0, 0, 30)))
            val replay = offTheRamp(gap)
            val (landsAt, landed) = landingOf(gap, replay) ?: error("it was not caught by ${gauge.name}")
            check(landed.link.touches(beyond)) { "it landed on the track beyond the gap" }
            val leftAt = (0..landsAt).first { replay.at(gap, it) is BallStep.Flying }
            val leftWith = (replay.at(gap, leftAt) as BallStep.Flying).velocity.z
            check(landed.speed > leftWith * 0.9) { "as fast along the track as it left" }
            val moves = middles(gap, offTheRamp(gap), 0..landsAt + 10).zipWithNext { from, to -> from.distanceTo(to) }
            check(moves.max() < BallRolling.FASTEST) { "it never leapt" }
        }
    }

    test("a ball is caught by open track lying square across its way, and passes closed track") {
        fun across(gauge: Gauge) = laidApart(ramp, gauge to listOf(BlockPos(-10, 77, 28), BlockPos(10, 77, 28)))
        val (_, landed) = across(Gauge.GRAVITY).let { landingOf(it, offTheRamp(it)) } ?: error("open track did not catch it")
        check(abs(landed.speed) < 0.05) { "with next to no speed along it" }
        check(across(Gauge.CLOSED_GRAVITY).let { landingOf(it, offTheRamp(it)) } == null) { "closed track let it by" }
    }

    test("a ball far from any track in its flight is not caught") {
        val far = laidApart(ramp, Gauge.GRAVITY to listOf(BlockPos(6, 77, 22), BlockPos(6, 77, 50)))
        check(landingOf(far, offTheRamp(far)) == null)
    }

    test("track laid under a ball in flight catches it, worked out alike by one told of it later") {
        val bare = laidApart(ramp)
        val beyond = listOf(BlockPos(0, 73, 24), BlockPos(0, 73, 54))
        val withTrack = laidApart(ramp, Gauge.GRAVITY to beyond)
        val replay = offTheRamp(bare)
        val leaves = (0L..200L).first { replay.at(bare, it) is BallStep.Flying }
        replay.at(bare, leaves + 2)
        val told = landingOf(withTrack, replay)
        check(told != null && told.second.link.touches(beyond.first())) { "it was caught by the new track" }
        val toldLater = offTheRamp(bare).also { it.at(bare, leaves + 5) }
        check(landingOf(withTrack, toldLater) == told)
        check(landingOf(withTrack, offTheRamp(withTrack)) == told) { "and by one that knew of it all along" }
    }

    /** Track from a catch cone at its near end, its mouth facing back along z. */
    val coneAt = BlockPos(0, 60, 40)
    val coned = laid(Gauge.GRAVITY, coneAt, BlockPos(0, 60, 60)).withCatchCone(coneAt)

    /** A flight whose ball is [aside] of the middle of the cone's mouth, going [velocity], twenty ticks in. */
    fun flightPast(aside: Vec3, velocity: Vec3): BallRolling.Flight {
        val mouth = ConeMouth.of(coned, coneAt) ?: error("no cone")
        val ticks = 20.0
        val leaving = velocity.add(0.0, BallRolling.PULL * ticks, 0.0)
        val at = mouth.middle.add(aside).add(0.0, 0.0, -0.5)
        val from = at.subtract(leaving.scale(ticks)).add(0.0, BallRolling.PULL * ticks * ticks / 2, 0.0)
        return BallRolling.Flight(from, leaving, 0)
    }

    test("a catch cone catches a ball coming in well off its track and askew, and keeps all its speed") {
        val flight = flightPast(Vec3(2.0, 0.5, 0.0), Vec3(-0.5, -0.6, 0.5))
        val landing = Landing.of(coned, flight) ?: error("missed")
        val funnel = landing.funnel ?: error("caught by the track, not the cone")
        val cameInAt = flight.after(funnel.entered)
        check(abs(landing.at.speed) - cameInAt.velocity.length() in -1.0e-6..1.0e-6) { "at the speed it came in at" }
        check(funnel.at(funnel.entered).where.distanceTo(cameInAt.where) < 1.0e-6) { "without a jump into the cone" }
        check(funnel.at(funnel.leaves).where.distanceTo(BallRolling.middleOf(coned, BallAt(landing.at.link, 0.0, 0.0))) < 1.0e-6) { "nor out of it" }
        check(CatchConePlacing.entryInto(coneAt, coned, flight, struckAt = null) == funnel.entered) { "as its ghost says" }
        check(Landing.of(coned.withoutCatchCone(coneAt), flight)?.at?.speed != landing.at.speed) { "and track alone does not" }
    }

    test("a catch cone lets by a ball going out of it, one too far aside, and one a block stops first") {
        check(Landing.of(coned, flightPast(Vec3.ZERO, Vec3(0.0, 0.3, -1.0)))?.funnel == null) { "going out" }
        check(Landing.of(coned, flightPast(Vec3(4.0, 0.0, 0.0), Vec3(0.0, -0.3, 1.0)))?.funnel == null) { "too far aside" }
        check(CatchConePlacing.entryInto(coneAt, coned, flightPast(Vec3.ZERO, Vec3(0.0, -0.3, 1.0)), struckAt = 5) == null) { "stopped" }
    }

    test("a catch cone takes one span of gravity track, and is kept through the codec and let go of with its anchor") {
        val behind = BlockPos(0, 60, 20)
        val onward = coned.withAnchor(behind).linked(behind, coneAt, Gauge.GRAVITY)
        check((onward as? TrackNetwork.Result.Refused)?.why == LinkRefusal.GRAVITY_TRACK_BRANCHING)
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, coned).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().isACatchCone(coneAt))
        check(!coned.withoutAnchor(coneAt).isACatchCone(coneAt))
    }

    test("a ball thrown off a crest comes back down on the track past it") {
        val open = laidApart(Gauge.GRAVITY to listOf(crestFoot, crest, farFoot, farFoot.offset(0, 0, 32)))
        val replay = BallRolling.Replay(Roll(BallAt(open.links.first { it.touches(crestFoot) }, 0.0, 1.2), since = 0))
        val (landsAt, landed) = landingOf(open, replay) ?: error("it was not caught")
        val leaves = (0..landsAt).first { replay.at(open, it) is BallStep.Flying }
        check(landsAt - leaves > 3) { "it flew before it was caught, from $leaves to $landsAt" }
        check(landed.speed > 0.5) { "and rolls on" }
    }

    test("a ball too slow for a loop falls onto the track beneath and rolls on") {
        val loop = loopOf(Gauge.GRAVITY)
        val replay = BallRolling.Replay(Roll(BallAt(loop.links.first(), 0.0, 1.1), since = 0))
        val (_, landed) = landingOf(loop, replay) ?: error("nothing caught it")
        val up = BallRolling.upAt(BallRolling.trackOf(loop, landed.link), landed.along)
        check(up.y > 0) { "on track that can hold it" }
    }

    val switchAt = BlockPos(0, 80, 10)

    /** A switch's turn as a player facing south leaves it: its branches leave southward. */
    val FACING_SOUTH = AnchorTurn.NONE.facing(0.0, SwitchBlock.FACING_STRIDE_DEGREES)
    val switchIn = BlockPos(0, 85, 0)
    val leftBranchEnd = BlockPos(4, 78, 22)
    val rightBranchEnd = BlockPos(-4, 78, 22)

    val bareSwitch = TrackNetwork(setOf(switchAt, switchIn, leftBranchEnd, rightBranchEnd), emptyList()).withSwitch(switchAt).withTurn(switchAt, FACING_SOUTH)

    /** The anchor at the end of the switch's fixed section toward [way]. */
    fun switchEnd(way: SwitchWay): BlockPos = BlockPos.containing(bareSwitch.switchEndOf(switchAt, way).at)
    val stemEnd = switchEnd(SwitchWay.STEM)

    /** The anchor each of the switch's ways leads on to: down from the north into it, and south to its left and right. */
    val beyondTheSwitch = mapOf(SwitchWay.STEM to switchIn, SwitchWay.LEFT to leftBranchEnd, SwitchWay.RIGHT to rightBranchEnd)

    /** Gravity track through a switch facing south, its sections toward [ways] attached in that order and track laid on from each, toward the switch where [laidInward]. */
    fun switched(ways: List<SwitchWay> = SwitchWay.entries, laidInward: Boolean = false): TrackNetwork = ways.fold(bareSwitch) { network, way ->
        val end = switchEnd(way)
        val attached = network.withSwitchEnd(switchAt, way, end, Gauge.GRAVITY)
        val (from, to) = if (laidInward) beyondTheSwitch.getValue(way) to end else end to beyondTheSwitch.getValue(way)
        when (val linked = attached.linked(from, to, Gauge.GRAVITY)) {
            is TrackNetwork.Result.Done -> linked.value
            is TrackNetwork.Result.Refused -> error("${linked.why} laying $from to $to")
        }
    }

    fun List<BallStep>.reached(anchor: BlockPos) = any { (it as? BallStep.Rolled)?.at?.link?.touches(anchor) == true }

    test("a switch takes one span of gravity track on one side and two on the other, and no car track") {
        check((bareSwitch.linked(switchIn, switchAt, Gauge.STANDARD) as? TrackNetwork.Result.Refused)?.why == LinkRefusal.SWITCH_TAKES_ONLY_GRAVITY_TRACK)
        check((bareSwitch.linked(switchIn, switchAt, Gauge.GRAVITY) as? TrackNetwork.Result.Refused)?.why == LinkRefusal.SWITCH_TAKES_TRACK_AT_ITS_ENDS) { "track meets it only at its sections' ends" }
        check(bareSwitch.freeSwitchWaysOf(switchAt) == SwitchWay.entries)
        val network = switched()
        check(network.freeSwitchWaysOf(switchAt).isEmpty())
        check(network.linksAt(TrackEnd(switchAt, Side.BACK)).single().touches(stemEnd)) { "its way in at its back" }
        val ways = network.switchWaysAt(switchAt)
        check(ways.left?.touches(switchEnd(SwitchWay.LEFT)) == true && ways.right?.touches(switchEnd(SwitchWay.RIGHT)) == true) { "left, then right, looking out" }
        check(ways.stem?.touches(stemEnd) == true)
        check(network.endsLayingAt(stemEnd) && !network.endsLayingAt(switchIn)) { "laying into a section's end stops there" }
        // Looking south out of the switch, its left is east.
        val leftEnd = bareSwitch.switchEndOf(switchAt, SwitchWay.LEFT)
        check(leftEnd.at.x > switchAt.x + 1 && leftEnd.at.z > switchAt.z + 4 && leftEnd.away.x > 0 && leftEnd.away.z > 0) { "its left branch ends out to the south-east: $leftEnd" }
        val loneRight = switched(listOf(SwitchWay.STEM, SwitchWay.RIGHT)).switchWaysAt(switchAt)
        check(loneRight.left == null && loneRight.right?.touches(switchEnd(SwitchWay.RIGHT)) == true) { "a lone branch is the side it leaves toward" }
    }

    test("a ball through a switch whose set branch is not laid is flung out along that branch's line") {
        val onlyIn = switched(listOf(SwitchWay.STEM))
        val start = BallAt(onlyIn.links.single { it.touches(switchIn) }, 0.0, 0.0).let { at -> if (at.link.from.anchor == switchIn) at else at.copy(along = onlyIn.lengthOf(at.link)) }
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
        val loneRight = switched(listOf(SwitchWay.STEM, SwitchWay.RIGHT))
        check(flungFrom(loneRight) is BallStep.Flying) { "set to the unlaid left, flung" }
        val thrownOntoIt = generateSequence<BallStep>(BallStep.Rolled(start)) { step -> (step as? BallStep.Rolled)?.let { BallRolling.step(loneRight.withSwitchThrown(switchAt, 0), it.at) } }.take(600).toList()
        check(thrownOntoIt.reached(rightBranchEnd)) { "set to the laid right, down it" }
    }

    test("a rider is shown the next switch they come to by its way in, and none they come to by a branch") {
        val network = switched()
        val fromTheNorth = network.links.first { it.touches(switchIn) }
        val inward = if (fromTheNorth.from.anchor == switchIn) BallAt(fromTheNorth, 0.5, 0.1) else BallAt(fromTheNorth, network.lengthOf(fromTheNorth) - 0.5, -0.1)
        check(BallRolling.switchAhead(network, inward, 0) == switchAt) { "ahead, by its way in" }
        check(BallRolling.switchAhead(network, inward.copy(speed = -inward.speed), 0) == null) { "not behind" }
        val leftBranch = network.links.first { it.touches(leftBranchEnd) }
        val towardTheSwitch = if (leftBranch.from.anchor == leftBranchEnd) BallAt(leftBranch, 0.5, 0.1) else BallAt(leftBranch, network.lengthOf(leftBranch) - 0.5, -0.1)
        check(BallRolling.switchAhead(network, towardTheSwitch, 0) == null) { "coming in by a branch there is nothing to set" }
    }

    test("a ball takes the branch its switch is set to, laid in any order") {
        val laidBackwards = listOf(SwitchWay.RIGHT, SwitchWay.LEFT, SwitchWay.STEM)
        for (network in listOf(switched(), switched(laidBackwards, laidInward = true))) {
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
            .first { (_, step) -> (step as? BallStep.Rolled)?.at?.link?.let { !it.touches(switchIn) && !it.touches(stemEnd) } == true }.first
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
        return RailSupports.placesAlong(network.spanTrackOf(link), link.gauge, listOf(SupportGrip.BOTTOM)).fold(network) { boosted, place ->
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
        val heardLate = BallRolling.Replay(Roll(start, since = 0)).also { it.at(unpowered, 38) }.at(poweredAt20, 38)
        val heardInTime = BallRolling.Replay(Roll(start, since = 0)).at(poweredAt20, 38)
        check(heardLate == heardInTime) { "worked out alike" }
        val atTwenty = BallRolling.Replay(Roll(start, since = 0)).at(poweredAt20, 20)
        check(atTwenty == BallStep.Rolled(start)) { "still until it was powered" }
        check(((heardLate as BallStep.Rolled).at.speed) != 0.0) { "and rolling after" }
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, poweredAt20).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().boosters == poweredAt20.boosters)
        check(poweredAt20.withoutAnchor(levelEnd).boosters.isEmpty()) { "gone with their span" }
    }

    test("a booster's strength is what it pushes by, from when it is set, and at none it brakes") {
        val level = boostedAll(laid(Gauge.GRAVITY, levelStart, levelEnd), isPowered = true, toward = levelEnd)
        val cells = level.boosters.keys
        check(level.boostersConnectedTo(cells.first()) == cells) { "a row with no gaps is all connected" }
        fun setTo(percent: Int, time: Long) = level.withBoosterStrengths(cells.associateWith { percent }, time)
        fun speedAt(network: TrackNetwork, start: BallAt, time: Long) =
            (BallRolling.Replay(Roll(start, since = 0)).at(network, time) as BallStep.Rolled).at.speed.let(::abs)
        val atRest = restingAt(level, levelStart)
        check(speedAt(setTo(0, 0), atRest, 10) == 0.0) { "held at none" }
        check(speedAt(setTo(50, 0), atRest, 10) < speedAt(level, atRest, 10) && speedAt(level, atRest, 10) < speedAt(setTo(250, 0), atRest, 10))
        check(speedAt(setTo(250, 10), atRest, 10) == speedAt(level, atRest, 10)) { "pushed as it was set then" }
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, setTo(250, 10)).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().boosters == setTo(250, 10).boosters)
    }

    test("a detector is told of every ball over it, however fast, and kept with its span") {
        val laid = laid(Gauge.GRAVITY, levelStart, levelEnd)
        val link = laid.links.first()
        val places = RailSupports.placesAlong(laid.spanTrackOf(link), link.gauge, listOf(SupportGrip.BOTTOM))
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
    val spinnerIn = BlockPos(-4, 100, -8)
    val eastFar = BlockPos(26, 78, 0)
    val westFar = BlockPos(-26, 78, 0)

    val northEntry = BlockPos.containing(TrackNetwork(setOf(spinnerAt), emptyList()).withSpinner(spinnerAt).spinnerPointAt(spinnerAt, 4, SpinnerPoint.ABOVE))

    /** A spinner fed from the north, dropping into the hoop there from closed track over it, with track begun at its east and west exits; and those exits' anchors. */
    fun spun(): Pair<TrackNetwork, Pair<BlockPos, BlockPos>> {
        val placed = TrackNetwork(setOf(spinnerAt, spinnerIn, eastFar, westFar), emptyList()).withSpinner(spinnerAt)
        val east = BlockPos.containing(placed.spinnerExitAt(spinnerAt, 0))
        val west = BlockPos.containing(placed.spinnerExitAt(spinnerAt, 3))
        val withExits = placed.withSpinnerExit(spinnerAt, 0, east).withSpinnerExit(spinnerAt, 3, west).withSpinnerPoint(spinnerAt, 4, SpinnerPoint.ABOVE, northEntry)
        val laid = listOf(Triple(spinnerIn, northEntry, Gauge.CLOSED_GRAVITY), Triple(east, eastFar, Gauge.GRAVITY), Triple(west, westFar, Gauge.GRAVITY)).fold(withExits) { network, (from, to, gauge) ->
            when (val linked = network.linked(from, to, gauge)) {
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
        val northHoop = network.spinnerHoopAt(spinnerAt, TrackNetwork.spinnerHeadingAngleOf(4))
        check(spun.any { it.where.distanceTo(northHoop) < 1.0e-6 }) { "eased into the hoop facing its entry" }
        val caught = spun.first().where
        check(Vec3(caught.x - northHoop.x, 0.0, caught.z - northHoop.z).length() < 0.2 && caught.y > northHoop.y + 0.4) { "dropped in from straight over it: $caught" }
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
        val comingDown = network.spinnerPointAway(spinnerAt, 0, SpinnerPoint.OUTER)
        check(comingDown.y < 0 && comingDown.x > 0) { "its track aimed out and down, as the ball comes down: $comingDown" }
        check(lastInFlight.velocity.normalize().dot(comingDown) > 0.95) { "and the ball comes down along it" }
        val westward = network.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 3), 0)
        check(runOf(westward).landedBy(west)) { "set west, onto the west exit" }
        val nowhere = network.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 2), 0)
        check(runOf(nowhere).last() is BallStep.Flying) { "with no track there, it flies on" }
        check(network.nextSpinnerExit(spinnerAt) == 3 && westward.nextSpinnerExit(spinnerAt) == 4) { "set round the exits with track, the track over a hoop one of them" }
    }

    test("a spinner set while a ball comes to it throws it as set when it was caught, a late hearing worked out alike") {
        val (network, exits) = spun()
        val caughtAt = runOf(network).indexOfFirst { it is BallStep.Spinning }.toLong()
        val setBefore = network.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 3), caughtAt - 10)
        val heardLate = BallRolling.Replay(Roll(spinnerStart(network), since = 0)).also { it.at(network, caughtAt + 5) }
        val inTime = BallRolling.Replay(Roll(spinnerStart(network), since = 0))
        check((caughtAt + 5..300L).all { heardLate.at(setBefore, it) == inTime.at(setBefore, it) }) { "worked out alike" }
        check(runOf(setBefore).landedBy(exits.second)) { "thrown west" }
        val setAfter = network.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 3), caughtAt + 2)
        check(runOf(setAfter).landedBy(exits.first)) { "set once it was caught, still thrown east" }
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, setAfter).getOrThrow()
        check(TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().spinners == setAfter.spinners)
        check(network.withoutAnchor(exits.first).spinnerAt(spinnerAt)?.exits?.keys == setOf(3, 4)) { "an exit goes with its anchor" }
        check(network.endsLayingAt(northEntry) && network.endsLayingAt(exits.first) && !network.endsLayingAt(spinnerIn)) { "laying into a spinner's point stops there" }
        check(network.withoutAnchor(northEntry).spinnerAt(spinnerAt)?.entries?.isEmpty() == true) { "and an entry" }
        check(4 !in network.freeSpinnerExitsOf(spinnerAt) && 4 !in network.freeSpinnerEntriesOf(spinnerAt) && network.freeSpinnerExitsOf(spinnerAt) == listOf(1, 2, 5)) { "a heading holds one or the other" }
        val bare = TrackNetwork(setOf(spinnerAt, spinnerIn), emptyList()).withSpinner(spinnerAt)
        for (gauge in listOf(Gauge.GRAVITY, Gauge.STANDARD)) {
            check((bare.linked(spinnerIn, spinnerAt, gauge) as? TrackNetwork.Result.Refused)?.why == LinkRefusal.SPINNER_TAKES_TRACK_ABOUT_IT) { "no track into the spinner itself" }
        }
    }

    test("a spinner shoots a ball straight up into track over the hoop facing its exit") {
        val (network, _) = spun()
        val overTheHoop = BlockPos.containing(network.spinnerPointAt(spinnerAt, 1, SpinnerPoint.ABOVE))
        val upAndAway = BlockPos(3, 96, 14)
        val withTrackUp = when (val linked = network.withAnchor(upAndAway).withSpinnerPoint(spinnerAt, 1, SpinnerPoint.ABOVE, overTheHoop).linked(overTheHoop, upAndAway, Gauge.CLOSED_GRAVITY)) {
            is TrackNetwork.Result.Done -> linked.value.withSpinnerSet(spinnerAt, SpinnerSetting(exit = 1), 0)
            is TrackNetwork.Result.Refused -> error("${linked.why}")
        }
        val run = runOf(withTrackUp)
        check(run.landedBy(overTheHoop)) { "onto the track over the hoop" }
        val hoop = withTrackUp.spinnerHoopAt(spinnerAt, TrackNetwork.spinnerHeadingAngleOf(1))
        val flown = run.dropWhile { it !is BallStep.Flying }.takeWhile { it is BallStep.Flying }.filterIsInstance<BallStep.Flying>()
        check(flown.isNotEmpty() && flown.all { Vec3(it.where.x - hoop.x, 0.0, it.where.z - hoop.z).length() < 0.2 && it.velocity.y > 0 }) { "straight up out of it: $flown" }
    }

    test("track at a hoop takes the outside of the bend it makes there, the ball riding its inside as round a loop") {
        val eastHoop = TrackNetwork(setOf(spinnerAt), emptyList()).withSpinner(spinnerAt).spinnerHoopAt(spinnerAt, 0.0)
        /** Where track from [far] to the east hoop at [point] lies across the hoop, out from the spinner where positive, and how far the ball there is from the hoop's line. */
        fun trackAcrossTheHoop(point: SpinnerPoint, far: BlockPos): Pair<Double, Double> {
            val placed = TrackNetwork(setOf(spinnerAt, far), emptyList()).withSpinner(spinnerAt)
            val anchor = BlockPos.containing(placed.spinnerPointAt(spinnerAt, 0, point))
            val laid = when (val linked = placed.withSpinnerPoint(spinnerAt, 0, point, anchor).linked(far, anchor, Gauge.CLOSED_GRAVITY)) {
                is TrackNetwork.Result.Done -> linked.value
                is TrackNetwork.Result.Refused -> error("${linked.why}")
            }
            val link = laid.links.single()
            val ballAt = BallAt(link, if (link.from.anchor == anchor) 0.0 else laid.lengthOf(link), 0.0)
            val middle = BallRolling.middleOf(laid, ballAt)
            return laid.pointOf(anchor).x - eastHoop.x to Vec3(middle.x - eastHoop.x, 0.0, middle.z - eastHoop.z).length()
        }
        val cases = mapOf(
            "in from outside, up into the hoop: its inner side" to (trackAcrossTheHoop(SpinnerPoint.BELOW, BlockPos(16, 70, 0)) to -1),
            "in from beyond the far side, under the spinner: its outer side" to (trackAcrossTheHoop(SpinnerPoint.BELOW, BlockPos(-16, 70, 0)) to 1),
            "out over the top and back over the spinner: its outer side" to (trackAcrossTheHoop(SpinnerPoint.ABOVE, BlockPos(-6, 92, 0)) to 1),
            "out over the top and away: its inner side" to (trackAcrossTheHoop(SpinnerPoint.ABOVE, BlockPos(16, 92, 0)) to -1),
        )
        for ((case, found) in cases) {
            val (across, side) = found
            check(across.first * side > 0.5) { "$case: ${across.first}" }
            check(across.second < 0.2) { "$case, the ball straight through the hoop: ${across.second}" }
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
