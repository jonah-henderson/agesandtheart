package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Climb
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.ride.RideClock
import co.voik.agesandtheart.locomotion.ride.Run
import co.voik.agesandtheart.locomotion.ride.SpeedLimit
import co.voik.agesandtheart.locomotion.track.TrackPoint
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.Mounting
import net.minecraft.core.BlockPos
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.kotest.core.spec.style.FunSpec
import net.minecraft.SharedConstants
import net.minecraft.server.Bootstrap
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.abs

/** What makes a ride smooth: even steps along the track, speed without jumps, and time that never lurches; and gravity felt. */
class RideCheck : FunSpec({

    /** Paces across the scale of compensation: its ends and its middle. */
    val SAMPLED_PACES = listOf(Pace.SMOOTH, Pace.of(0.5), Pace.ROUGH)

    /** The least a car that does not swing leans out on the maglev's bends on a rough ride, in sine of the lean. */
    val ROUGH_LEAN_AT_LEAST = 0.05

    SharedConstants.tryDetectVersion()
    Bootstrap.bootStrap()

    /** A car held by [mounting] as the debug car is, without it: its blocks are ours, which cannot be made once the registries are frozen. */
    fun heldBy(mounting: Mounting) = Holding(mounting, Vec3.ZERO, HALF_A_CAR)

    fun laid(anchors: List<BlockPos>, mounting: Mounting): Track {
        val network = anchors.zipWithNext().fold(TrackNetwork(anchors.toSet(), emptyList())) { laid, (from, to) ->
            laid.withLink(from, to, mounting.gauge, holdsLaidTrack = false).first
        }
        return network.trackOf(checkNotNull(network.chainThrough(anchors.first())))
    }

    fun laid(course: Course): Track =
        laid(course.anchorsFrom(Vec3(100.0, 80.0, -40.0), Vec3(0.0, 0.0, 1.0)).map(BlockPos::containing), course.mounting)

    /** How far a car's top leans to its right, in degrees. */
    fun leanOf(pose: CarPose): Double {
        val up = pose.turned.transform(org.joml.Vector3d(0.0, 1.0, 0.0))
        val right = pose.facing.cross(Vec3(0.0, 1.0, 0.0)).normalize()
        return kotlin.math.asin(up.x * right.x + up.y * right.y + up.z * right.z) * 180 / PI
    }

    for (course in Course.entries) {
        test("equal distances along ${course.key} are equal steps") {
            val track = laid(course)
            val step = 0.05
            val steps = (0..<(track.length / step).toInt()).map { track.pointAt(it * step).distanceTo(track.pointAt((it + 1) * step)) }
            val worst = steps.maxOf { abs(it - step) }
            check(worst < step * 0.01) { "a step of $step blocks came out $worst off" }
        }

        test("a perfectly smooth car on ${course.key} never turns, tips or leans with a jerk") {
            val track = laid(course)
            val sent = checkNotNull(CarState().sent(0, track, Pace.SMOOTH))
            val ticks = checkNotNull(sent.journey).let { journey -> (0..20_000).first { journey.isOverBy(track, it.toDouble()) } }
            val poses = (0..ticks + 1).map { CarPose.of(track, heldBy(course.mounting), sent, it.toDouble()) }
            fun turnedBetween(a: CarPose, b: CarPose) = 2 * kotlin.math.acos(abs(a.turned.dot(b.turned)).coerceAtMost(1.0)) * 180 / PI
            val turns = poses.zipWithNext(::turnedBetween)
            val fastest = turns.max()
            val jerks = turns.zipWithNext { a, b -> abs(b - a) }
            val jerkiest = jerks.max()
            val where = sent.distanceAt(track, jerks.indexOf(jerkiest).toDouble()).toInt()
            println("${course.key}: ${track.length.toInt()} blocks, $ticks ticks, turns at most $fastest degrees a tick, changing by at most $jerkiest, $where blocks along")
            check(fastest < 8) { "it turned $fastest degrees in a tick" }
            check(jerkiest < 2) { "how fast it turned changed by $jerkiest degrees a tick in one tick" }
        }
    }

    test("a run ends exactly where it was sent, without its speed ever jumping, level or on a slope") {
        val ways = mapOf("level" to Climb.LEVEL, "downhill" to Climb { -0.5 }, "uphill" to Climb { 0.5 }, "rolling" to Climb { kotlin.math.sin(it / 7) })
        for (pace in SAMPLED_PACES) for (length in listOf(0.5, 3.0, 20.0, 90.0, 900.0)) for ((name, climb) in ways) {
            val run = Run(length, pace, climb)
            val missedBy = abs(run.distanceAt(run.ticks - 1e-6) - length)
            check(missedBy < 1e-3) { "$pace over $length blocks $name missed by $missedBy" }
            val speeds = (0..run.ticks.toInt() + 2).map { run.distanceAt(it + 1.0) - run.distanceAt(it.toDouble()) }
            val sharpest = speeds.zipWithNext { a, b -> abs(b - a) }.max()
            check(speeds.all { it >= -1e-9 }) { "$pace over $length blocks $name went backwards" }
            check(sharpest < 0.08) { "$pace over $length blocks $name changed speed by $sharpest in a tick" }
        }
    }

    test("a car kept to a speed limit never goes faster, downhill included, and still ends where it was sent") {
        val ways = mapOf("level" to Climb.LEVEL, "downhill" to Climb { -0.5 }, "rolling" to Climb { kotlin.math.sin(it / 7) })
        for (limit in listOf(SpeedLimit(1), SpeedLimit(8), SpeedLimit(SpeedLimit.FASTEST))) for (pace in SAMPLED_PACES) for ((name, climb) in ways) {
            val run = Run(120.0, pace, climb, limit.blocksPerTick)
            val fastest = (0..run.ticks.toInt() * 4).maxOf { run.speedAt(it / 4.0) }
            check(fastest <= limit.blocksPerTick * 1.01) { "$pace $name under ${limit.blocksPerSecond} blocks a second went ${fastest * 20}" }
            check(abs(run.distanceAt(run.ticks - 1e-6) - 120.0) < 1e-3) { "$pace $name under ${limit.blocksPerSecond} blocks a second missed its end" }
        }
    }

    test("a throttle notch moved on the way eases from the speed the car had, and still ends where it was sent") {
        val ways = mapOf("level" to Climb.LEVEL, "downhill" to Climb { -0.5 }, "rolling" to Climb { kotlin.math.sin(it / 7) })
        for (pace in SAMPLED_PACES) for ((from, to) in listOf(pace.topSpeed to pace.topSpeed / 4, pace.topSpeed / 4 to pace.topSpeed)) for ((name, climb) in ways) {
            val run = Run(200.0, pace, climb, speedLimit = to, startingSpeed = from)
            check(abs(run.speedAt(0.0) - from) < 1e-6) { "$pace $name eased from ${run.speedAt(0.0)}, not $from" }
            val speeds = (0..run.ticks.toInt() + 2).map { run.distanceAt(it + 1.0) - run.distanceAt(it.toDouble()) }
            check(speeds.zipWithNext { a, b -> abs(b - a) }.max() < 0.08) { "$pace $name from $from to $to jumped" }
            val fastestLate = (run.ticks.toInt() / 2..run.ticks.toInt()).maxOf { run.speedAt(it.toDouble()) }
            check(fastestLate <= to * 1.01) { "$pace $name came down to no more than $to, but went $fastestLate" }
            check(abs(run.distanceAt(run.ticks - 1e-6) - 200.0) < 1e-3) { "$pace $name missed its end" }
        }
        check(!Run.hasRoomToCarryOn(2.0, Pace.ROUGH, Pace.ROUGH.topSpeed)) { "too near the end to carry on at speed" }
        val level = Track(listOf(TrackPoint(Vec3.ZERO, Vec3(0.0, 0.0, 1.0)), TrackPoint(Vec3(0.0, 0.0, 300.0), Vec3(0.0, 0.0, 1.0))))
        val sent = checkNotNull(CarState().calledTo(0, level, Pace.ROUGH, 280.0))
        val carried = checkNotNull(sent.carriedOnAt(120, level, Pace.ROUGH, Pace.ROUGH.topSpeed / 4))
        check(abs(carried.distanceAt(level, 120.0) - sent.distanceAt(level, 120.0)) < 1e-6) { "carries on from where it was" }
        check(abs(carried.speedAt(level, 120.0) - sent.speedAt(level, 120.0)) < 1e-6) { "at the speed it had" }
        check(abs(carried.distanceAt(level, 2000.0) - 280.0) < 1e-6) { "to where it was going" }
    }

    test("a car runs faster downhill and slower uphill") {
        for (pace in SAMPLED_PACES) {
            val level = Run(120.0, pace).ticks
            val downhill = Run(120.0, pace, Climb { -0.4 }).ticks
            val uphill = Run(120.0, pace, Climb { 0.4 }).ticks
            println("$pace over 120 blocks: $downhill ticks downhill, $level level, $uphill uphill")
            check(downhill < level * 0.95 && uphill > level * 1.05) { "$pace took $downhill ticks downhill, $level level and $uphill uphill" }
        }
    }

    test("a journey back along a slope climbs what it fell") {
        val slope = Track(listOf(TrackPoint(Vec3.ZERO, Vec3(0.0, -0.4, 1.0).normalize()), TrackPoint(Vec3(0.0, -40.0, 100.0), Vec3(0.0, -0.4, 1.0).normalize())))
        val down = checkNotNull(CarState().sent(0, slope, Pace.ROUGH))
        val downTicks = (0..20_000).first { down.isAtRest(slope, it.toDouble()) }
        val turned = checkNotNull(down.turnedRound(downTicks.toLong(), slope))
        val startsBack = downTicks + CarState.TURN_TICKS.toInt()
        val up = checkNotNull(turned.sent(startsBack.toLong(), slope, Pace.ROUGH))
        val upTicks = (startsBack..40_000).first { up.isAtRest(slope, it.toDouble()) } - startsBack
        check(upTicks > downTicks * 1.1) { "it went down in $downTicks ticks and back up in $upTicks" }
    }

    test("only a car hung from one rail swings out on a bend, and a rough ride leans the rest out") {
        val track = laid(Course.MAGLEV)
        val sent = checkNotNull(CarState().sent(0, track, Pace.SMOOTH))
        val roughlySent = checkNotNull(CarState().sent(0, track, Pace.ROUGH))
        fun leansAtMost(mounting: Mounting, state: CarState = sent) = (0..400).maxOf { time ->
            val pose = CarPose.of(track, heldBy(mounting), state, time.toDouble())
            val up = pose.turned.transform(org.joml.Vector3d(0.0, 1.0, 0.0))
            val right = pose.facing.cross(Vec3(0.0, 1.0, 0.0)).normalize()
            abs(up.x * right.x + up.y * right.y + up.z * right.z)
        }
        for (mounting in Mounting.ALL) {
            val lean = leansAtMost(mounting)
            // A car that does not swing still tilts a hair on a sloping bend, its right squared to the chord between where it is held.
            if (mounting.swings) check(lean > 0.1) { "${mounting.key} leaned at most $lean" } else check(lean < NO_VISIBLE_LEAN) { "${mounting.key} leaned $lean" }
            if (!mounting.swings && !mounting.isBeside) {
                val roughLean = leansAtMost(mounting, roughlySent)
                check(roughLean > ROUGH_LEAN_AT_LEAST) { "${mounting.key} leaned at most $roughLean on a rough ride" }
            }
        }
    }

    test("a swinging car does not tremble at full speed along track that is nearly straight") {
        val mounting = Course.STRAIGHT.mounting
        val drifting = (0..40).map { BlockPos(it / 3, 80, it * 8) }
        val track = laid(drifting, mounting)
        val sent = checkNotNull(CarState().sent(0, track, Pace.SMOOTH))
        val ticks = (0..20_000).first { sent.isAtRest(track, it.toDouble()) }
        val leans = (0..ticks).map { leanOf(CarPose.of(track, Holding(mounting, Vec3.ZERO, ON_ONE_BOGEY), sent, it.toDouble())) }
        val fastest = leans.zipWithNext { a, b -> abs(b - a) }.max()
        println("nearly straight: leans at most ${leans.maxOf(::abs)} degrees, by at most $fastest a tick")
        check(fastest < TREMBLES_FROM) { "it leaned $fastest degrees in a tick" }
    }

    test("a throttle change or the brakes on a bend leave a swinging car leaning as it was") {
        val track = laid(Course.MAGLEV)
        val mounting = Course.STRAIGHT.mounting
        val sent = checkNotNull(CarState().sent(0, track, Pace.SMOOTH))
        fun leanAt(state: CarState, time: Double) = leanOf(CarPose.of(track, heldBy(mounting), state, time))
        val mostLeaning = (0L..400L).maxBy { abs(leanAt(sent, it.toDouble())) }
        val lean = leanAt(sent, mostLeaning.toDouble())
        val throttledBack = checkNotNull(sent.carriedOnAt(mostLeaning, track, Pace.SMOOTH, Pace.SMOOTH.topSpeed / 2))
        val braking = checkNotNull(sent.stopped(mostLeaning, track, Pace.SMOOTH))
        val forgetful = throttledBack.copy(journey = throttledBack.journey?.copy(before = null))
        println("on the bend: leans $lean, and ${leanAt(forgetful, mostLeaning.toDouble())} with nothing remembered")
        check(abs(lean) > 5) { "it leaned only $lean on a real bend" }
        for (changed in listOf(throttledBack, braking)) {
            check(abs(leanAt(changed, mostLeaning.toDouble()) - lean) < 1e-6) { "it leaned $lean, then ${leanAt(changed, mostLeaning.toDouble())}" }
            val written = CarState.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, changed).orThrow
            check(CarState.CODEC.parse(com.mojang.serialization.JsonOps.INSTANCE, written).orThrow == changed) { "it is not kept as it was" }
        }
    }

    test("a clock corrected late and unevenly still runs evenly") {
        val clock = RideClock()
        val random = java.util.Random(7)
        var gameTime = 1000L
        val steps = (1..2000).map { tick ->
            gameTime++
            // About once a second the server's word arrives, a few ticks early or late.
            if (tick % 20 == 0) gameTime = 1000L + tick + random.nextInt(9) - 4
            val before = clock.time
            clock.tick(gameTime)
            clock.time - before
        }.drop(1)
        check(steps.all { it in 0.85..1.15 }) { "a tick of the clock ran from ${steps.min()} to ${steps.max()}" }
        check(abs(clock.time - gameTime) < 5) { "it ended ${clock.time - gameTime} ticks out" }
    }

    test("turning round leaves a car facing back the way it came") {
        val track = laid(Course.STRAIGHT)
        val turned = checkNotNull(CarState().turnedRound(0, track))
        val before = CarPose.of(track, heldBy(Course.STRAIGHT.mounting), turned, 0.0)
        val after = CarPose.of(track, heldBy(Course.STRAIGHT.mounting), turned, CarState.TURN_TICKS)
        check(before.facing.dot(after.facing) < -0.999) { "it faced ${before.facing} and then ${after.facing}" }
    }
})

private const val HALF_A_CAR = 1.5
private const val ON_ONE_BOGEY = 0.25
private const val NO_VISIBLE_LEAN = 0.01

/** How far a swinging car leans in a tick where it is seen to tremble rather than sway, in degrees. */
private const val TREMBLES_FROM = 1.5
