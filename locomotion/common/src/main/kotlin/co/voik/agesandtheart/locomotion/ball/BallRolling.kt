package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.track.Booster
import co.voik.agesandtheart.locomotion.track.BoosterStretch
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.SpinnerSetting
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Where a ball is on gravity track: on [link], [along] it from its first end, rolling at [speed] blocks a tick, toward the
 * link's second end where that is positive.
 */
data class BallAt(val link: Link, val along: Double, val speed: Double) {
    companion object {
        val CODEC: Codec<BallAt> = RecordCodecBuilder.create { instance ->
            instance.group(
                Link.CODEC.fieldOf("link").forGetter(BallAt::link),
                Codec.DOUBLE.fieldOf("along").forGetter(BallAt::along),
                Codec.DOUBLE.fieldOf("speed").forGetter(BallAt::speed),
            ).apply(instance, ::BallAt)
        }
    }
}

/**
 * What a tick did to a ball: it rolled on to somewhere, it shattered at a point in the world, or it came to the middle of a
 * dismount station and is held there.
 */
sealed interface BallStep {
    data class Rolled(val at: BallAt) : BallStep
    data class Shattered(val where: Vec3) : BallStep
    data class Arrived(val at: BallAt) : BallStep

    /** Off the track and through the air, its middle at [where] and moving by [velocity] a tick. */
    data class Flying(val where: Vec3, val velocity: Vec3) : BallStep

    /** Come to the spinner at [spinner] by its entry toward [entry], at the end of its track at [at]. */
    data class Caught(val at: BallAt, val spinner: BlockPos, val entry: Int) : BallStep

    /**
     * Held in a hoop of the spinner at [spinner], its middle at [where], turned [turned] radians about the upright since it was
     * caught, and the spider turned to [spiderTurn], the angle round from east of the hoop holding it as the spider was drawn at rest.
     */
    data class Spinning(val where: Vec3, val turned: Double, val spinner: BlockPos, val spiderTurn: Double) : BallStep
}

/**
 * A ball set rolling from [start] at [since], a level's game time; where it is at any later tick follows from the track. One
 * made by a crystaliser is first formed with its middle at [formedAt] for [formsFor] ticks and then drops onto the track for
 * [dropsFor], before it rolls; one made with no track beneath, [start] null, falls freely from where it formed.
 */
data class Roll(val start: BallAt?, val since: Long, val formedAt: Vec3? = null, val formsFor: Int = 0, val dropsFor: Int = 0) {

    /** When it began forming, a level's game time. */
    val formingFrom: Long get() = since - dropsFor - formsFor

    companion object {
        val CODEC: Codec<Roll> = RecordCodecBuilder.create { instance ->
            instance.group(
                BallAt.CODEC.optionalFieldOf("start").forGetter { Optional.ofNullable(it.start) },
                Codec.LONG.fieldOf("since").forGetter(Roll::since),
                Vec3.CODEC.optionalFieldOf("formed_at").forGetter { Optional.ofNullable(it.formedAt) },
                Codec.INT.optionalFieldOf("forms_for", 0).forGetter(Roll::formsFor),
                Codec.INT.optionalFieldOf("drops_for", 0).forGetter(Roll::dropsFor),
            ).apply(instance) { start, since, formedAt, formsFor, dropsFor -> Roll(start.orElse(null), since, formedAt.orElse(null), formsFor, dropsFor) }
        }
    }
}

/**
 * How a ball rolls along gravity track: pulled along by the slope, slowed a little by the rails and more by the air the faster
 * it goes, and held still where the slope is too gentle to start it. It passes from span to span through each anchor, and
 * flies off where the track ends, until gravity track it comes down near catches it. Every tick is worked out the same way on the server and on a client, from the same start.
 */
object BallRolling {

    /** The track of [link] alone, run from its first end to its second. */
    fun trackOf(network: TrackNetwork, link: Link): Track = network.spanTrackOf(link)

    /** Where a ball at [at] has its middle, and which way is up from the track there. */
    fun middleOf(network: TrackNetwork, at: BallAt): Vec3 {
        val track = trackOf(network, at.link)
        return track.pointAt(at.along).add(upAt(track, at.along).scale(Gauge.BALL_DIAMETER / 2))
    }

    /** Which way is up from [track] at [along], rolled as the track is. */
    fun upAt(track: Track, along: Double): Vec3 {
        val toward = track.towardAt(along)
        val levelRight = track.rightAt(along)
        val levelUp = levelRight.cross(toward)
        val roll = track.rollAt(along)
        return levelUp.scale(cos(roll)).add(levelRight.scale(sin(roll)))
    }

    /** Which way is right of the way [at] runs along its link, rolled as the track is: what a ball turns about as it rolls. */
    fun rightAt(network: TrackNetwork, at: BallAt): Vec3 {
        val track = trackOf(network, at.link)
        val toward = track.towardAt(at.along)
        return toward.cross(upAt(track, at.along))
    }

    /** Something on its way a ball's run depends on as it was set when the ball came to it. */
    sealed interface Passed

    /** A switch passed: the side of it left by, the span come in by, and the span taken on, none where there was none to take. */
    data class SwitchPassed(val leaving: End, val arrivedBy: Link, val tookOnward: Link?, val wasThrown: Boolean) : Passed

    /** A booster's stretch rolled over, the booster in [cell] as it then was. */
    data class BoosterPassed(val cell: BlockPos, val booster: Booster) : Passed

    /** A spinner come to at [spinner], set as [setting], throwing onto [throwsOnto]: an exit's span and whether it starts there. */
    data class SpinnerPassed(val spinner: BlockPos, val setting: SpinnerSetting, val throwsOnto: Pair<Link, Boolean>?) : Passed

    /** A detector's stretch rolled over, the detector in [cell]; it changes nothing of the run. */
    data class DetectorPassed(val cell: BlockPos) : Passed

    /**
     * A ball at [at] a tick later, through any switch and over any booster as each was set at [time], telling [passed] of each
     * it comes to.
     */
    fun step(network: TrackNetwork, at: BallAt, time: Long = Long.MAX_VALUE, passed: (Passed) -> Unit = {}): BallStep {
        if (at.link !in network.links) return BallStep.Shattered(lastKnown(network, at))
        var now = at
        repeat(STEPS_A_TICK) {
            when (val stopping = stoppingAtAStation(network, now)) {
                null -> Unit
                is BallStep.Rolled -> {
                    now = stopping.at
                    return@repeat
                }
                is BallStep.Shattered, is BallStep.Arrived, is BallStep.Flying, is BallStep.Caught, is BallStep.Spinning -> return stopping
            }
            val track = trackOf(network, now.link)
            val rolled = sped(now.speed, track.towardAt(now.along).y)
            val booster = network.boosterAt(now.link, now.along)
            booster?.let { passed(BoosterPassed(it.cell, it.booster)) }
            network.detectorAt(now.link, now.along)?.let { passed(DetectorPassed(it)) }
            val speed = booster?.let { boosted(rolled, it, time) } ?: rolled
            now = when (val onward = carriedOn(network, now.copy(along = now.along + speed / STEPS_A_TICK, speed = speed), time, passed)) {
                is BallStep.Rolled -> onward.at
                is BallStep.Shattered, is BallStep.Arrived, is BallStep.Flying, is BallStep.Caught, is BallStep.Spinning -> return onward
            }
            if (leavesTheTrack(network, now)) return leaving(network, now)
        }
        return BallStep.Rolled(now)
    }

    /**
     * Whether a ball at [at] leaves its track: on track with no top rail, where the bottom rail would have to pull it rather
     * than push, over a crest taken too fast or upside down too slowly. Track facing up grips it the harder the more it
     * faces up, so that a sag in a curve taken fast does not throw it; upside down, nothing but its speed holds it on.
     */
    fun leavesTheTrack(network: TrackNetwork, at: BallAt): Boolean {
        if (at.link.gauge != Gauge.GRAVITY) return false
        val track = trackOf(network, at.link)
        val up = upAt(track, at.along)
        val pushedBy = at.speed * at.speed * bendTowardTheTop(track, at.along, up) + PULL * up.y
        val grip = PULL * GRIP * up.y.coerceAtLeast(0.0)
        return pushedBy < -grip
    }

    /** How sharply [track] bends toward [up], its top, at [along]: one over the radius of the bend, less where it bends away. */
    private fun bendTowardTheTop(track: Track, along: Double, up: Vec3): Double {
        val before = (along - BEND_MEASURED_OVER).coerceAtLeast(0.0)
        val after = (along + BEND_MEASURED_OVER).coerceAtMost(track.length)
        if (after - before < BEND_MEASURED_OVER) return 0.0
        return track.towardAt(after).subtract(track.towardAt(before)).scale(1 / (after - before)).dot(up)
    }

    /** A ball leaving its track from [at], flying on the way it rolled. */
    private fun leaving(network: TrackNetwork, at: BallAt): BallStep.Flying {
        val way = trackOf(network, at.link).towardAt(at.along)
        return BallStep.Flying(middleOf(network, at), way.scale(at.speed))
    }

    /**
     * A ball leaving a switch at [switch] from [at] out of the branch it is set to, [isThrown], where none is laid: flying on the
     * way that branch splays out, keeping its climb.
     */
    private fun flungDownABranch(network: TrackNetwork, at: BallAt, switch: BlockPos, isThrown: Boolean): BallStep.Flying {
        val way = trackOf(network, at.link).towardAt(at.along).scale(if (at.speed >= 0) 1.0 else -1.0)
        val level = Vec3(way.x, 0.0, way.z)
        val levelLength = level.length()
        val right = network.switchRightLookingOut(switch)
        val splay = if (isThrown) TrackNetwork.SWITCH_SPLAY else -TrackNetwork.SWITCH_SPLAY
        val forward = if (levelLength > 1.0e-6) level.scale(1 / levelLength) else right.cross(Vec3(0.0, 1.0, 0.0))
        val splayed = forward.scale(cos(splay)).add(right.scale(sin(splay))).scale(levelLength).add(0.0, way.y, 0.0)
        return BallStep.Flying(middleOf(network, at), splayed.scale(abs(at.speed)))
    }

    /**
     * The next switch a ball at [at] comes to by its way in, rolling on the way it rolls and going each way as set at [time],
     * within [SWITCH_AHEAD_WITHIN] blocks: the next where it has a choice. Null where it is caught, its track ends or none is near.
     */
    fun switchAhead(network: TrackNetwork, at: BallAt, time: Long): BlockPos? {
        val isForward = at.speed >= 0
        return switchAheadFrom(network, at.link, isForward, if (isForward) network.lengthOf(at.link) - at.along else at.along, time, SWITCH_AHEAD_SPANS)
    }

    private tailrec fun switchAheadFrom(network: TrackNetwork, link: Link, isForward: Boolean, travelled: Double, time: Long, spansLeft: Int): BlockPos? {
        val reached = if (isForward) link.to else link.from
        val leaving = End(reached.anchor, reached.side.opposite)
        val isAChoice = network.switchAt(reached.anchor) != null && leaving.side == Side.FRONT
        if (isAChoice) return reached.anchor
        val isCaught = network.spinnerEntryOf(reached.anchor) != null
        if (isCaught || travelled > SWITCH_AHEAD_WITHIN || spansLeft == 0) return null
        val onward = network.gravitySpanLeaving(leaving, link, time) ?: return null
        return switchAheadFrom(network, onward, onward.from == leaving, travelled + network.lengthOf(onward), time, spansLeft - 1)
    }

    /** A ball flying from [from] with [velocity] a tick, at [since], under gravity alone. */
    data class Flight(val from: Vec3, val velocity: Vec3, val since: Long) {
        fun at(time: Long): BallStep.Flying = after((time - since).toDouble())

        fun after(ticks: Double): BallStep.Flying {
            val where = from.add(velocity.scale(ticks)).subtract(0.0, PULL * ticks * ticks / 2, 0.0)
            return BallStep.Flying(where, velocity.subtract(0.0, PULL * ticks, 0.0))
        }
    }

    /**
     * A step of a ball rolling toward a dismount station at the end of its span, braking as hard as [STATION_BRAKE] and never
     * slower than [STATION_CREEP], whatever the slope, and held there once it reaches it; null where no station lies ahead.
     */
    private fun stoppingAtAStation(network: TrackNetwork, at: BallAt): BallStep? {
        if (at.speed == 0.0) return null
        val length = network.lengthOf(at.link)
        val isOnward = at.speed > 0
        val ahead = if (isOnward) at.link.to.anchor else at.link.from.anchor
        if (!network.isADismountStation(ahead)) return null
        val stopAt = if (isOnward) length else 0.0
        val toTheStation = stopAt - at.along
        val brakedTo = sqrt(2 * STATION_BRAKE * abs(toTheStation))
        val speed = abs(at.speed).coerceAtMost(brakedTo).coerceAtLeast(STATION_CREEP) * sign(at.speed)
        val reachesIt = abs(toTheStation) <= abs(speed) / STEPS_A_TICK
        if (reachesIt) return BallStep.Arrived(at.copy(along = stopAt, speed = 0.0))
        return BallStep.Rolled(at.copy(along = at.along + speed / STEPS_A_TICK, speed = speed))
    }

    /** The speed a ball at [speed] has a step later on track climbing by [climb] the way its link runs. */
    /**
     * [speed] over [stretch] for a step: where the booster pushes at [time], pushed on the way it rolls, or from rest the way
     * the booster faces; else braked toward a stop.
     */
    private fun boosted(speed: Double, stretch: BoosterStretch, time: Long): Double {
        val push = stretch.booster.pushAt(time)
        if (push > 0) {
            val way = if (abs(speed) > AT_REST) sign(speed) else stretch.forward
            return (speed + way * push * BOOST / STEPS_A_TICK).coerceIn(-FASTEST, FASTEST)
        }
        val braked = abs(speed) - BRAKE / STEPS_A_TICK
        return if (braked > 0) braked * sign(speed) else 0.0
    }

    private fun sped(speed: Double, climb: Double): Double {
        val pull = -PULL * climb
        val isHeldStill = abs(speed) < FRICTION / STEPS_A_TICK && abs(pull) < HELD_BELOW
        if (isHeldStill) return 0.0
        val slowing = (FRICTION + DRAG * speed * speed) * sign(speed)
        return (speed + (pull - slowing) / STEPS_A_TICK).coerceIn(-FASTEST, FASTEST)
    }

    /** [at], where it has run past either end of its link, carried on to the next span through that anchor; flying off where there is none, or shattered against a switch set the other way. */
    private fun carriedOn(network: TrackNetwork, at: BallAt, time: Long, passed: (Passed) -> Unit): BallStep {
        var now = at
        while (true) {
            val length = network.lengthOf(now.link)
            val reached = when {
                now.along > length -> now.link.to
                now.along < 0 -> now.link.from
                else -> return BallStep.Rolled(now)
            }
            val past = if (now.along > length) now.along - length else -now.along
            val leaving = End(reached.anchor, reached.side.opposite)
            val caughtBy = network.spinnerEntryOf(reached.anchor)
            val spinner = caughtBy?.let { (pivot, _) -> network.spinnerAt(pivot) }
            if (caughtBy != null && spinner != null) {
                val (pivot, entry) = caughtBy
                val setting = spinner.settingAt(time)
                passed(SpinnerPassed(pivot, setting, network.spinnerExitSpan(pivot, setting.exit)))
                return BallStep.Caught(now.copy(along = now.along.coerceIn(0.0, length), speed = 0.0), pivot, entry)
            }
            val onward = network.gravitySpanLeaving(leaving, now.link, time)
            val switch = network.switchAt(reached.anchor)
            val isThrown = switch?.isThrownAt(time) == true
            if (switch != null) passed(SwitchPassed(leaving, now.link, onward, isThrown))
            val endedAt = now.copy(along = now.along.coerceIn(0.0, length))
            if (network.meetsAClosedBranch(leaving, now.link, time)) return BallStep.Shattered(middleOf(network, endedAt))
            val isOutOfAnUnlaidBranch = onward == null && switch != null && leaving.side == Side.FRONT
            if (isOutOfAnUnlaidBranch) return flungDownABranch(network, endedAt, reached.anchor, isThrown)
            if (onward == null) return leaving(network, endedAt)
            val leavesFromItsStart = onward.from == leaving
            val speed = abs(now.speed)
            now = if (leavesFromItsStart) {
                BallAt(onward, past, speed)
            } else {
                BallAt(onward, network.lengthOf(onward) - past, -speed)
            }
        }
    }

    private fun lastKnown(network: TrackNetwork, at: BallAt): Vec3 {
        val stillThere = network.links.firstOrNull { it.spanned == at.link.spanned } ?: return network.pointOf(at.link.from.anchor)
        return middleOf(network, at.copy(link = stillThere, along = at.along.coerceIn(0.0, network.lengthOf(stillThere))))
    }

    /**
     * Where a ball set rolling as [roll] says is at [time], or how its roll ended; asked again for a later time, it goes on from
     * there. [endedAt] is the time its roll ended, once it has.
     */
    /**
     * A ball's run from [roll], worked out a tick at a time as it is asked for and kept. Each switch it passes, and each booster
     * it comes onto, is a checkpoint: where it was the tick it came to it, and how it was set. When the network it is asked
     * about changes, the run goes back to the first checkpoint set otherwise now, keeping all before it, and is worked out
     * again from there.
     */
    class Replay(val roll: Roll) {
        private lateinit var at: BallStep
        private var reached = roll.since
        private var workedOutOn: TrackNetwork? = null
        private val checkpoints = ArrayList<Checkpoint>()
        private var boostersLastTick = emptySet<BlockPos>()
        private val detectorsPassedBy = HashMap<Long, Set<BlockPos>>()
        private var thrown: Thrown? = null

        var endedAt: Long? = null
            private set

        /** Its flight, while it is off the track, and the landing that will end it, if any track is to catch it. */
        var flight: Flight? = null
            private set
        var landing: Landing? = null
            private set
        private var hasSoughtLanding = false

        /** The last landing it made. */
        private var landed: Landing? = null

        init {
            at = beginning()
        }

        /** How far its middle is at [time] from where it rides the track, while it settles after a landing. */
        fun settlingAt(time: Long): Vec3 = landed?.takeIf { time >= it.time }?.offsetAt(time) ?: Vec3.ZERO

        fun at(network: TrackNetwork, time: Long): BallStep {
            if (time < reached) {
                goBackTo(roll.since)
                at = beginning()
            }
            if (network !== workedOutOn) {
                workedOutOn = network
                val isInACone = landing?.isInAConeAt(reached, network) == true
                if (!isInACone) hasSoughtLanding = false
                checkpoints.firstOrNull { it.goesAnotherWayOn(network) }?.let {
                    goBackTo(it.time)
                    at = BallStep.Rolled(it.at)
                }
            }
            while (reached < time) {
                val throwing = thrown
                if (throwing != null && reached < throwing.landsAt) {
                    reached = minOf(time, throwing.landsAt)
                    if (reached == throwing.landsAt) land(throwing)
                    continue
                }
                val flying = flight
                if (flying != null) {
                    if (!hasSoughtLanding) {
                        hasSoughtLanding = true
                        landing = Landing.of(network, flying, after = reached)
                    }
                    val landsAs = landing ?: break
                    reached = minOf(time, landsAs.time)
                    if (reached == landsAs.time) touchDown(landsAs)
                    continue
                }
                val rolling = at as? BallStep.Rolled ?: break
                val stepFrom = reached
                val boostersThisTick = HashSet<BlockPos>()
                val detectorsThisTick = HashSet<BlockPos>()
                val next = step(network, rolling.at, stepFrom) { passed ->
                    if (passed is DetectorPassed) detectorsThisTick += passed.cell
                    val isNewlyOnABooster = passed is BoosterPassed && boostersThisTick.add(passed.cell) && passed.cell !in boostersLastTick
                    if (passed is SwitchPassed || passed is SpinnerPassed || isNewlyOnABooster) checkpoints += Checkpoint(stepFrom, rolling.at, passed)
                }
                boostersLastTick = boostersThisTick
                reached++
                if (detectorsThisTick.isNotEmpty()) detectorsPassedBy[reached] = detectorsThisTick
                detectorsPassedBy.keys.removeAll { it < reached - DETECTORS_KEPT_FOR }
                at = next
                if (next is BallStep.Caught) {
                    thrown = Thrown.of(network, next, since = reached, setAt = stepFrom)
                    continue
                }
                if (next is BallStep.Flying) takeOff(Flight(next.where.add(settlingAt(reached)), next.velocity, reached))
                else if (next !is BallStep.Rolled) endedAt = reached
            }
            val throwing = thrown
            if (throwing != null && time >= throwing.since && time < throwing.landsAt) return throwing.at(time)
            val flying = flight ?: return at
            val throughACone = landing?.funnel?.takeIf { time >= it.entered }
            return throughACone?.at(time.toDouble()) ?: flying.at(maxOf(time, reached))
        }

        /** Where a thrown ball comes down: on its exit's track, or, with none, flying on past where it would begin. */
        private fun land(throwing: Thrown) {
            val landing = throwing.landing
            if (landing != null) {
                at = BallStep.Rolled(landing)
                return
            }
            val flying = Flight(throwing.hub, throwing.velocity, throwing.throwsAt)
            at = flying.at(throwing.throwsAt)
            takeOff(flying)
        }

        private fun takeOff(flying: Flight) {
            flight = flying
            landing = null
            hasSoughtLanding = false
        }

        private fun touchDown(landing: Landing) {
            at = BallStep.Rolled(landing.at)
            landed = landing
            flight = null
            this.landing = null
        }

        /** The detectors it passed over in the tick that ended at [time], once that tick is worked out. */
        fun detectorsPassedInTickTo(time: Long): Set<BlockPos> = detectorsPassedBy[time].orEmpty()

        /** Where its run begins: rolling from its start, or falling from where it formed where it has none. */
        private fun beginning(): BallStep {
            val start = roll.start
            if (start != null) return BallStep.Rolled(start)
            val falling = Flight(roll.formedAt ?: Vec3.ZERO, Vec3.ZERO, roll.since)
            takeOff(falling)
            return falling.at(roll.since)
        }

        /** Forgets all of its run after [time]. */
        private fun goBackTo(time: Long) {
            reached = time
            endedAt = null
            flight = null
            landing = null
            landed = landed?.takeIf { it.time <= time }
            checkpoints.removeAll { it.time >= time }
            boostersLastTick = emptySet()
            detectorsPassedBy.keys.removeAll { it > time }
            thrown = thrown?.takeIf { it.landsAt <= time }
        }
    }

    /** Where a run was the tick it came to a switch or onto a booster, at [time], and how that was set. */
    private class Checkpoint(val time: Long, val at: BallAt, val passed: Passed) {
        fun goesAnotherWayOn(network: TrackNetwork): Boolean = when (passed) {
            is SwitchPassed -> {
                val isThrownNow = network.switchAt(passed.leaving.anchor)?.isThrownAt(time) == true
                isThrownNow != passed.wasThrown || network.gravitySpanLeaving(passed.leaving, passed.arrivedBy, time) != passed.tookOnward
            }
            is BoosterPassed -> network.boosters[passed.cell] != passed.booster
            is DetectorPassed -> false
            is SpinnerPassed -> {
                val setting = network.spinnerAt(passed.spinner)?.settingAt(time)
                setting != passed.setting || network.spinnerExitSpan(passed.spinner, passed.setting.exit) != passed.throwsOnto
            }
        }
    }

    /**
     * A ball caught at [since] by the spinner at [spinner], from [caughtAt]: eased into the hoop facing its entry, at [fromAngle],
     * while the spider turns from [restingTurn] to bring a hoop there; carried round with the spider through [turn] radians,
     * clockwise where positive; then thrown from [hub], the hoop facing its exit, at [velocity], to come down at [landsAt] on its
     * exit's track at [landing]. With no track there, it flies on.
     */
    private class Thrown(
        val since: Long,
        val spinner: BlockPos,
        val caughtAt: Vec3,
        val hoopAt: (Double) -> Vec3,
        val fromAngle: Double,
        val turn: Double,
        val restingTurn: Double,
        val velocity: Vec3,
        val landing: BallAt?,
        val fliesFor: Long,
    ) {
        val throwsAt: Long get() = since + SPINS_FOR
        val landsAt: Long get() = if (landing != null) throwsAt + fliesFor else throwsAt
        val hub: Vec3 get() = hoopAt(fromAngle + turn)

        fun at(time: Long): BallStep {
            if (time >= throwsAt) return Flight(hub, velocity, throwsAt).at(time)
            val ticks = (time - since).toDouble()
            if (ticks < SETTLES_FOR) {
                val settled = eased(ticks / SETTLES_FOR)
                val where = caughtAt.lerp(hoopAt(fromAngle), settled)
                return BallStep.Spinning(where, 0.0, spinner, restingTurn + (fromAngle - restingTurn) * settled)
            }
            val turned = turn * eased((ticks - SETTLES_FOR) / (SPINS_FOR - SETTLES_FOR))
            return BallStep.Spinning(hoopAt(fromAngle + turned), turned, spinner, fromAngle + turned)
        }

        companion object {
            fun of(network: TrackNetwork, caught: BallStep.Caught, since: Long, setAt: Long): Thrown {
                val pivot = caught.spinner
                val setting = network.spinnerAt(pivot)?.settingAt(setAt) ?: SpinnerSetting()
                val fromAngle = angleOf(caught.entry)
                val exitAngle = angleOf(setting.exit)
                val sign = if (setting.isClockwise) 1.0 else -1.0
                val turn = sign * (FULL_TURN * TURNS_BEFORE_THROWING + Math.floorMod(sign.toInt() * (setting.exit - caught.entry), TrackNetwork.SPINNER_HEADINGS) * angleOf(1))
                val exitSpan = network.spinnerExitSpan(pivot, setting.exit)
                val onTrack = exitSpan?.let { (link, startsThere) ->
                    val runsOn = if (startsThere) 1.0 else -1.0
                    BallAt(link, if (startsThere) 0.0 else network.lengthOf(link), 0.0) to runsOn
                }
                val hub = network.spinnerHoopAt(pivot, exitAngle)
                val toward = onTrack?.let { middleOf(network, it.first) } ?: network.spinnerExitAt(pivot, setting.exit).add(0.0, Gauge.BALL_DIAMETER / 2, 0.0)
                val apart = toward.subtract(hub)
                val isStraightUp = onTrack != null && apart.y > 0 && Vec3(apart.x, 0.0, apart.z).length() < STRAIGHT_UP_WITHIN
                val fliesFor = if (isStraightUp) shotUpFor(apart.y) else FLIES_FOR
                val velocity = thrownVelocity(hub, toward, fliesFor)
                val landing = onTrack?.let { (at, runsOn) ->
                    val trackAway = trackOf(network, at.link).towardAt(at.along).scale(runsOn)
                    val speed = maxOf(landingVelocity(velocity, fliesFor).dot(trackAway), LEAST_LANDING_SPEED)
                    at.copy(speed = runsOn * speed)
                }
                val restingTurn = nearestHoopTurn(exitAngle, fromAngle)
                return Thrown(since, pivot, middleOf(network, caught.at), { network.spinnerHoopAt(pivot, it) }, fromAngle, turn, restingTurn, velocity, landing, fliesFor)
            }

            /** How long a ball shot straight up takes to rise [height] blocks onto track, meeting it about as fast as [SHOT_UP_SPEED]. */
            private fun shotUpFor(height: Double): Long {
                val launchedAt = sqrt(SHOT_UP_SPEED * SHOT_UP_SPEED + 2 * PULL * height)
                return ceil((launchedAt - SHOT_UP_SPEED) / PULL).toLong().coerceAtLeast(1)
            }

            private fun angleOf(heading: Int): Double = TrackNetwork.spinnerHeadingAngleOf(heading)

            /** The spider at rest with a hoop at [restingAt], turned by a whole number of hoops to as near [toward] as it comes. */
            private fun nearestHoopTurn(restingAt: Double, toward: Double): Double {
                val apart = FULL_TURN / SpinnerHoops.COUNT
                return restingAt + Math.round((toward - restingAt) / apart) * apart
            }

            private fun eased(share: Double): Double = share * share * (3 - 2 * share)
        }
    }

    /**
     * How long a spinner holds a ball before it throws it, the first of it easing the ball into its hoop; how many whole turns
     * it carries it before coming round to its exit; how long the throw takes, and how fast the ball rolls on.
     */
    private const val SPINS_FOR = 40L
    private const val SETTLES_FOR = 8L
    private const val TURNS_BEFORE_THROWING = 1
    private const val FULL_TURN = 2 * Math.PI
    private const val FLIES_FOR = 20L

    /** How fast a ball a spinner shoots straight up meets the track over its hoop; how slow a thrown ball lands on track at least; and how near straight over the hoop that track's ball is to be shot up to it. */
    private const val SHOT_UP_SPEED = 0.5
    private const val LEAST_LANDING_SPEED = 0.1
    private const val STRAIGHT_UP_WITHIN = 1.0

    /** How a spinner throws a ball from [from] to land at [to] after [fliesFor] ticks, under gravity alone, a tick. */
    fun thrownVelocity(from: Vec3, to: Vec3, fliesFor: Long = FLIES_FOR): Vec3 =
        to.subtract(from).scale(1.0 / fliesFor).add(0.0, PULL * fliesFor / 2, 0.0)

    /** How a ball thrown with [velocity] is flying after [fliesFor] ticks, a tick. */
    fun landingVelocity(velocity: Vec3, fliesFor: Long = FLIES_FOR): Vec3 = velocity.subtract(0.0, PULL * fliesFor, 0.0)

    /** How far ahead a rider sees and sets the next switch, in blocks, and across how many spans at most. */
    private const val SWITCH_AHEAD_WITHIN = 48.0
    private const val SWITCH_AHEAD_SPANS = 32

    /** How many ticks back a run remembers the detectors it passed. */
    private const val DETECTORS_KEPT_FOR = 20L

    /** How many steps a tick is worked out in, so a fast ball meets each bend. */
    private const val STEPS_A_TICK = 4

    /** How hard a powered booster at full strength pushes a ball, and an unpowered one brakes it, in blocks a tick each tick; and how slow is at rest. */
    private const val BOOST = 0.08
    private const val BRAKE = 0.03
    private const val AT_REST = 1.0e-4

    /** How hard the slope pulls a ball along, in blocks a tick each tick, where the track runs straight down. */
    const val PULL = 0.04

    /** How much the rails slow a rolling ball, and how much the air does for each block a tick it rolls, squared. */
    const val FRICTION = 0.0008
    const val DRAG = 0.006

    /** How gentle a slope holds a stopped ball still. */
    private const val HELD_BELOW = FRICTION * 2

    /** How hard track facing straight up grips a ball, against gravity's pull; and how far either way a bend is measured over. */
    private const val GRIP = 1.0
    private const val BEND_MEASURED_OVER = 0.25

    /** How hard a dismount station brakes a ball, in blocks a tick each tick, and the slowest it brings one in. */
    const val STATION_BRAKE = 0.06
    const val STATION_CREEP = 0.05

    /** How long a ball may fly off its track, in ticks, before it shatters regardless. */
    const val LONGEST_FLIGHT = 200L

    /** The fastest a ball rolls, in blocks a tick. */
    const val FASTEST = 2.0
}
