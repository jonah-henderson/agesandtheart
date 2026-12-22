package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin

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

/** What a tick did to a ball: it rolled on to somewhere, or it shattered at a point in the world. */
sealed interface BallStep {
    data class Rolled(val at: BallAt) : BallStep
    data class Shattered(val where: Vec3) : BallStep
}

/** A ball set rolling from [start] at [since], a level's game time; where it is at any later tick follows from the track. */
data class Roll(val start: BallAt, val since: Long) {
    companion object {
        val CODEC: Codec<Roll> = RecordCodecBuilder.create { instance ->
            instance.group(
                BallAt.CODEC.fieldOf("start").forGetter(Roll::start),
                Codec.LONG.fieldOf("since").forGetter(Roll::since),
            ).apply(instance, ::Roll)
        }
    }
}

/**
 * How a ball rolls along gravity track: pulled along by the slope, slowed a little by the rails and more by the air the faster
 * it goes, and held still where the slope is too gentle to start it. It passes from span to span through each anchor, and
 * shatters where the track ends. Every tick is worked out the same way on the server and on a client, from the same start.
 */
object BallRolling {

    /** The track of [link] alone, run from its first end to its second. */
    fun trackOf(network: TrackNetwork, link: Link): Track = network.trackOf(Chain(listOf(link.from.anchor, link.to.anchor), link.gauge))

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

    /** A ball at [at] a tick later. */
    fun step(network: TrackNetwork, at: BallAt): BallStep {
        if (at.link !in network.links) return BallStep.Shattered(lastKnown(network, at))
        var now = at
        repeat(STEPS_A_TICK) {
            val track = trackOf(network, now.link)
            val speed = sped(now.speed, track.towardAt(now.along).y)
            now = when (val onward = carriedOn(network, now.copy(along = now.along + speed / STEPS_A_TICK, speed = speed))) {
                is BallStep.Rolled -> onward.at
                is BallStep.Shattered -> return onward
            }
        }
        return BallStep.Rolled(now)
    }

    /** The speed a ball at [speed] has a step later on track climbing by [climb] the way its link runs. */
    private fun sped(speed: Double, climb: Double): Double {
        val pull = -PULL * climb
        val isHeldStill = abs(speed) < FRICTION / STEPS_A_TICK && abs(pull) < HELD_BELOW
        if (isHeldStill) return 0.0
        val slowing = (FRICTION + DRAG * speed * speed) * sign(speed)
        return (speed + (pull - slowing) / STEPS_A_TICK).coerceIn(-FASTEST, FASTEST)
    }

    /** [at], where it has run past either end of its link, carried on to the next span through that anchor; shattered where there is none. */
    private fun carriedOn(network: TrackNetwork, at: BallAt): BallStep {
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
            val onward = network.linksAt(leaving).singleOrNull { it.gauge.isGravity }
                ?: return BallStep.Shattered(middleOf(network, now.copy(along = now.along.coerceIn(0.0, length))))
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

    /** Where a ball set rolling as [roll] says is at [time], or how it shattered; asked again for a later time, it goes on from there. */
    class Replay(val roll: Roll) {
        private var at: BallStep = BallStep.Rolled(roll.start)
        private var reached = roll.since

        fun at(network: TrackNetwork, time: Long): BallStep {
            if (time < reached) {
                at = BallStep.Rolled(roll.start)
                reached = roll.since
            }
            while (reached < time) {
                val rolling = at as? BallStep.Rolled ?: return at
                at = step(network, rolling.at)
                reached++
            }
            return at
        }
    }

    /** How many steps a tick is worked out in, so a fast ball meets each bend. */
    private const val STEPS_A_TICK = 4

    /** How hard the slope pulls a ball along, in blocks a tick each tick, where the track runs straight down. */
    const val PULL = 0.04

    /** How much the rails slow a rolling ball, and how much the air does for each block a tick it rolls, squared. */
    const val FRICTION = 0.0008
    const val DRAG = 0.006

    /** How gentle a slope holds a stopped ball still. */
    private const val HELD_BELOW = FRICTION * 2

    /** The fastest a ball rolls, in blocks a tick. */
    const val FASTEST = 2.0
}
