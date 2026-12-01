package co.voik.agesandtheart.optics

import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.Direction
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** How a collector's focuser turns and its dish unfolds and folds (`optics/CollectorMotion`). */
class CollectorMotionCheck : FunSpec({
    val second = 1_000_000_000L
    val eighth = PI.toFloat() / 4f
    val lowSunInTheEast = Vector3f(1f, 0.2f, 0f).normalize()
    val unfolded = CollectorMotion().dishNow(lowSunInTheEast, 0L)

    /** The motion seen first at night, then the sun up, read every tenth of a second for a minute. */
    val unfolding: List<DishPose> = CollectorMotion().let { motion ->
        motion.dishNow(null, 0L)
        (1..600).map { tenth -> motion.dishNow(lowSunInTheEast, tenth * second / 10) }
    }

    test("its neck is sunk at rest and has risen before any leaf comes out") {
        check(CollectorMotion().dishNow(null, 0L).neckRisen == 0f) { "at rest the neck was not sunk" }
        check(unfolded.neckRisen == 1f) { "unfolded, the neck was at ${unfolded.neckRisen}" }
        for (pose in unfolding) {
            check(pose.neckRisen == 1f || pose.leaves.all { it.isStowed }) { "a leaf came out with the neck at ${pose.neckRisen}" }
        }
    }

    test("seen first by day it is unfolded, and seen first by night folded") {
        check(unfolded.leaves.all { it.slidOut == 1f && it.inclined == 1f }) { "seen by day: $unfolded" }
        check(abs(abs(unfolded.tilt) - CollectorMotion.STEEPEST_TILT) < 1e-4f) { "a low sun did not tilt it steepest: ${unfolded.tilt}" }
        val byNight = CollectorMotion().dishNow(null, 0L)
        check(byNight.leaves.all { it.isStowed } && byNight.tilt == 0f) { "seen by night: $byNight" }
    }

    test("it faces a sun within its reach straight on, whichever way that lies, and a lower one as near as it can") {
        val withinReach = Vector3f(-0.3f, 1f, 0.4f).normalize()
        val facingIt = CollectorMotion().dishNow(withinReach, 0L).facing
        check(facingIt.distance(withinReach) < 1e-4f) { "a sun at $withinReach was faced at $facingIt" }
        val towardTheLowSun = unfolded.facing
        val leansEast = towardTheLowSun.x > 0f && abs(towardTheLowSun.z) < 1e-4f
        check(leansEast) { "a low sun in the east was faced at $towardTheLowSun" }
    }

    test("a sun crossing straight overhead is followed by the tilt alone, and one passing beside it by turning too") {
        fun followedAcross(sunAt: (Float) -> Vector3f): List<DishPose> {
            val motion = CollectorMotion()
            return (0..2000).map { step ->
                val acrossTheSky = step / 2000f * PI.toFloat()
                motion.dishNow(sunAt(acrossTheSky), step * second / 20)
            }
        }
        val overhead = followedAcross { angle -> Vector3f(kotlin.math.cos(angle), kotlin.math.sin(angle), 0f) }
        val yaws = overhead.map { it.yaw }
        check(yaws.max() - yaws.min() < 1e-3f) { "a sun crossing overhead turned the dish from ${yaws.min()} to ${yaws.max()}" }
        check(overhead.first().tilt * overhead.last().tilt < 0f) { "it did not tilt over: ${overhead.first()}, ${overhead.last()}" }
        val atNoon = overhead[1000]
        check(atNoon.facing.distance(Vector3f(0f, 1f, 0f)) < 0.05f) { "at noon it faced ${atNoon.facing}" }

        val besideOverhead = followedAcross { angle -> Vector3f(kotlin.math.cos(angle), kotlin.math.sin(angle), 0.3f).normalize() }
        val atNoonBeside = besideOverhead[1000]
        val sunAtNoonBeside = Vector3f(0f, 1f, 0.3f).normalize()
        check(atNoonBeside.facing.distance(sunAtNoonBeside) < 0.05f) { "a sun beside overhead at noon was faced at ${atNoonBeside.facing}" }
    }

    test("unfolded, each leaf stands in its own eighth, and none swung past one already in place") {
        val eighthsSwung = unfolded.leaves.map { (it.swing / eighth).roundToInt() }
        val eighthsStoodIn = eighthsSwung.map { Math.floorMod(it, 8) }
        check(eighthsStoodIn.sorted() == (0..7).toList()) { "the leaves stand in eighths $eighthsStoodIn" }
        for ((index, swung) in eighthsSwung.withIndex()) {
            val passedThrough = (1..abs(swung)).map { Math.floorMod(it * swung.sign, 8) }
            val alreadyInPlace = eighthsStoodIn.take(index)
            check(passedThrough.none { it in alreadyInPlace }) { "leaf $index swung $swung eighths past one of $alreadyInPlace" }
        }
        check(eighthsSwung == listOf(7, 6, 5, 4, 3, 2, 1, 0)) { "the leaves do not unfold 315 first, then 270, and on: $eighthsSwung" }
    }

    test("a leaf leaves the centre only once the one before it is out, and they go round an eighth apart") {
        for (pose in unfolding) {
            for (index in 1..<pose.leaves.size) {
                val before = pose.leaves[index - 1]
                check(pose.leaves[index].isStowed || before.slidOut == 1f) { "leaf $index came out while leaf ${index - 1} was at $before" }
                val bothSwinging = pose.leaves[index].swing > 0f && before.swing < unfolded.leaves[index - 1].swing
                check(!bothSwinging || abs(before.swing - pose.leaves[index].swing - eighth) < 1e-3f) {
                    "leaves ${index - 1} and $index swinging together are not an eighth apart: $before, ${pose.leaves[index]}"
                }
            }
        }
        val firstLanded = unfolding.indexOfFirst { abs(it.leaves.first().swing - unfolded.leaves.first().swing) < 1e-4f }
        val lastOut = unfolding.indexOfFirst { it.leaves.last().slidOut == 1f }
        check(abs(firstLanded - lastOut) <= 1) { "the first leaf landed at tenth $firstLanded and the last was out at $lastOut" }
        val aMinuteAfterSunrise = unfolding.last()
        val hasFoundTheSun = aMinuteAfterSunrise.facing.distance(unfolded.facing) < 1e-3f
        check(aMinuteAfterSunrise.leaves == unfolded.leaves && hasFoundTheSun) { "a minute after sunrise it was $aMinuteAfterSunrise" }
    }

    test("the dish rises only once every leaf is inclined, and is flat before any leaf declines") {
        val motion = CollectorMotion()
        motion.dishNow(lowSunInTheEast, 0L)
        val folding = (1..600).map { tenth -> motion.dishNow(null, tenth * second / 10) }
        for (pose in unfolding + folding) {
            val isTilted = pose.tilt != 0f
            check(!isTilted || pose.leaves.all { it.inclined == 1f }) { "tilted ${pose.tilt} with a leaf not inclined: $pose" }
        }
        check(folding.last().leaves.all { it.isStowed } && folding.last().tilt == 0f) { "not folded away: ${folding.last()}" }
    }

    test("one just placed unfolds from folded, by day or by night, and by night folds again") {
        for (sun in listOf(lowSunInTheEast, null)) {
            val motion = CollectorMotion()
            val placed = motion.dishNow(sun, 0L, isJustPlaced = true)
            check(placed.leaves.all { it.isStowed }) { "placed under $sun it was first shown $placed" }
            val poses = (1..600).map { tenth -> motion.dishNow(sun, tenth * second / 10, isJustPlaced = true) }
            check(poses.any { pose -> pose.leaves.all { it.inclined == 1f } }) { "placed under $sun it never unfolded" }
            val beforeRising = listOf(placed) + poses.takeWhile { pose -> pose.leaves.any { it.inclined < 1f } }
            check(beforeRising.all { it.yaw == 0f && it.tilt == 0f }) { "placed under $sun it turned before its leaves inclined" }
            val isFoldedAtTheEnd = poses.last().leaves.all { it.isStowed }
            check(isFoldedAtTheEnd == (sun == null)) { "placed under $sun it ended ${poses.last()}" }
        }
    }

    test("its servo drives each motion either way, rests through the pause between each, and each leaf locks as it comes out") {
        fun drivenRuns(poses: List<DishPose>) =
            poses.zipWithNext().count { (before, after) -> !before.driving && after.driving } + if (poses.first().driving) 1 else 0
        check(drivenRuns(unfolding) == 5) { "unfolding, its servo started ${drivenRuns(unfolding)} times, not once for each motion" }
        val isStillWhenTracking = unfolding.takeLast(100).none { it.driving }
        check(isStillWhenTracking) { "its servo drove while it followed the sun" }
        val locks = unfolding.flatMap { it.sounds }
        check(locks == List(8) { CollectorSound.LOCK }) { "unfolding sounded $locks" }
        val motion = CollectorMotion()
        motion.dishNow(lowSunInTheEast, 0L)
        val folding = (1..600).map { tenth -> motion.dishNow(null, tenth * second / 10) }
        check(drivenRuns(folding) == 5) { "folding, its servo started ${drivenRuns(folding)} times, not once for each motion" }
        check(folding.flatMap { it.sounds }.isEmpty()) { "folding, a leaf locked" }
        val seenAfterAWhile = CollectorMotion().apply { dishNow(null, 0L) }.dishNow(lowSunInTheEast, 30 * second)
        check(seenAfterAWhile.sounds.isEmpty()) { "drawn again after thirty seconds, it sounded ${seenAfterAWhile.sounds}" }
    }

    test("unfolding, it tilts to the sun facing as at rest, and only then turns") {
        val aiming = unfolding.filter { it.leaves.all { leaf -> leaf.inclined == 1f } }
        val turningStarts = aiming.indexOfFirst { it.yaw != 0f }
        check(turningStarts > 0) { "it never turned, or turned at once: $turningStarts" }
        val tiltWhenTurningStarts = aiming[turningStarts].tilt
        check(abs(tiltWhenTurningStarts - unfolded.tilt) < 1e-3f) { "it began turning tilted $tiltWhenTurningStarts, short of ${unfolded.tilt}" }
    }

    test("folding, it turns back to face as at rest before it flattens, and flattens before any leaf declines") {
        val motion = CollectorMotion()
        motion.dishNow(lowSunInTheEast, 0L)
        val folding = (1..600).map { tenth -> motion.dishNow(null, tenth * second / 10) }
        val flatteningStarts = folding.indexOfFirst { abs(it.tilt) < abs(unfolded.tilt) - 1e-4f }
        check(folding[flatteningStarts].yaw == 0f) { "it began flattening turned ${folding[flatteningStarts].yaw}" }
        check(folding.last().yaw == 0f) { "it folded away turned ${folding.last().yaw}" }
    }

    test("the focuser eases a quarter turn the short way round, and holds once there") {
        val motion = CollectorMotion()
        val facingNorth = motion.focuserYawNow(Direction.NORTH, 0L)
        val turnStarts = motion.focuserYawNow(Direction.WEST, second)
        val partway = motion.focuserYawNow(Direction.WEST, second + second / 10)
        val facingWest = motion.focuserYawNow(Direction.WEST, 2 * second)
        val quarterAnticlockwise = PI.toFloat() / 2f
        check(facingNorth == 0f && turnStarts == 0f) { "north was turned $facingNorth, then $turnStarts as the turn began" }
        check(partway > 0f && partway < quarterAnticlockwise) { "partway through it was turned $partway" }
        check(abs(facingWest - quarterAnticlockwise) < 1e-4f) { "west was turned $facingWest, not a quarter anticlockwise from above" }
        check(motion.focuserYawNow(Direction.WEST, 3 * second) == facingWest) { "it moved once there" }
    }
})
