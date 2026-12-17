package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.ride.RideClock
import co.voik.agesandtheart.locomotion.ride.Run
import io.kotest.core.spec.style.FunSpec
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.abs

/** What makes a ride smooth: even steps along the track, speed without jumps, and time that never lurches. */
class RideCheck : FunSpec({

    fun laid(course: Course) = course.laidFrom(Vec3(100.0, 80.0, -40.0), Vec3(0.0, 0.0, 1.0))

    for (course in Course.entries) {
        test("equal distances along ${course.key} are equal steps") {
            val track = laid(course)
            val step = 0.05
            val steps = (0..<(track.length / step).toInt()).map { track.pointAt(it * step).distanceTo(track.pointAt((it + 1) * step)) }
            val worst = steps.maxOf { abs(it - step) }
            check(worst < step * 0.01) { "a step of $step blocks came out $worst off" }
        }

        test("a car on ${course.key} never turns, tips or leans with a jerk") {
            val track = laid(course)
            val sent = checkNotNull(CarState().sent(0, track.length, course.pace))
            val ticks = checkNotNull(sent.journey).let { journey -> (0..20_000).first { journey.isOverBy(it.toDouble()) } }
            val poses = (0..ticks + 1).map { CarPose.of(track, sent, it.toDouble()) }
            fun turnedBetween(a: CarPose, b: CarPose) = 2 * kotlin.math.acos(abs(a.turned.dot(b.turned)).coerceAtMost(1.0)) * 180 / PI
            val turns = poses.zipWithNext(::turnedBetween)
            val fastest = turns.max()
            val jerks = turns.zipWithNext { a, b -> abs(b - a) }
            val jerkiest = jerks.max()
            val where = sent.distanceAt(jerks.indexOf(jerkiest).toDouble()).toInt()
            println("${course.key}: ${track.length.toInt()} blocks, $ticks ticks, turns at most $fastest degrees a tick, changing by at most $jerkiest, $where blocks along")
            check(fastest < 8) { "it turned $fastest degrees in a tick" }
            check(jerkiest < 2) { "how fast it turned changed by $jerkiest degrees a tick in one tick" }
        }
    }

    test("a run ends exactly where it was sent, without its speed ever jumping") {
        for (pace in Pace.entries) for (length in listOf(0.5, 3.0, 20.0, 90.0, 900.0)) {
            val run = Run(length, pace)
            val missedBy = abs(run.distanceAt(run.ticks - 1e-6) - length)
            check(missedBy < 1e-3) { "$pace over $length blocks missed by $missedBy" }
            val speeds = (0..run.ticks.toInt() + 2).map { run.distanceAt(it + 1.0) - run.distanceAt(it.toDouble()) }
            val sharpest = speeds.zipWithNext { a, b -> abs(b - a) }.max()
            check(speeds.all { it >= -1e-9 }) { "$pace over $length blocks went backwards" }
            check(sharpest < 0.08) { "$pace over $length blocks changed speed by $sharpest in a tick" }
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
        val turned = checkNotNull(CarState().turnedRound(0))
        val before = CarPose.of(track, turned, 0.0)
        val after = CarPose.of(track, turned, CarState.TURN_TICKS)
        check(before.facing.dot(after.facing) < -0.999) { "it faced ${before.facing} and then ${after.facing}" }
    }
})
