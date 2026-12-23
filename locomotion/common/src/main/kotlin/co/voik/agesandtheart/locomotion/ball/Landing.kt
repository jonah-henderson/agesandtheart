package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil

/**
 * A flying ball caught by gravity track: rolling as [at] from [time] on, its middle then [offset] from where it rides there;
 * or caught by a catch cone and carried through it as [funnel] says until then.
 */
data class Landing(val time: Long, val at: BallAt, val offset: Vec3, val funnel: Funnel? = null) {

    /** From when no block in its way shatters it, the track it is landing on being built of them. */
    val isSafeFrom: Long get() = minOf(time - SAFE_BEFORE_LANDING, funnel?.entered?.toLong() ?: time)

    /** Whether it is inside a catch cone of [network]'s at [now], and will still come out of it onto the track it was to. */
    fun isInAConeAt(now: Long, network: TrackNetwork): Boolean {
        val passing = funnel ?: return false
        return now >= passing.entered && network.isACatchCone(passing.cone) && at.link in network.links
    }

    /** How far from where it rides its middle still is at [now], as it settles onto the track. */
    fun offsetAt(now: Long): Vec3 {
        val left = 1 - (now - time).toDouble() / SETTLES_FOR
        return if (left <= 0) Vec3.ZERO else offset.scale(left * left)
    }

    companion object {
        /** How near where it would ride a ball's middle must come for open track, or the open end of closed track, to catch it. */
        const val CAUGHT_WITHIN = 1.5

        /** How many ticks a ball takes to settle onto the track that caught it. */
        const val SETTLES_FOR = 6L

        /** How many ticks before it lands blocks no longer shatter a ball. */
        private const val SAFE_BEFORE_LANDING = 3L

        const val SAMPLES_A_TICK = 8

        /** How far a ball must have been from all track before coming near some counts as coming back to it. */
        private const val CLEAR_OF_TRACK = 0.25

        /** How far over track counts as risen from it, and how far under where it would ride as having come down through it. */
        private const val OVER_OR_UNDER = 0.02

        /** How far beneath where it would ride a ball may pass and be caught: no further than the rails. */
        private const val LOWEST_CAUGHT = Gauge.BALL_DIAMETER / 2

        /** How fast a ball may be going out past an open end of track and still be caught by it. */
        private const val GOING_OUT_PAST_AN_END = 0.05

        /**
         * Where on [network]'s gravity track a ball on [flight] is caught, after [after]: where it comes down through the line it
         * would ride, or passes nearest it, or where it comes into a catch cone. Null where it meets none before it has flown its longest.
         */
        fun of(network: TrackNetwork, flight: BallRolling.Flight, after: Long = flight.since): Landing? {
            val stretches = network.links.filter { it.gauge.isGravity }.map { Stretch(network, it) }
            if (stretches.isEmpty()) return null
            val mouths = network.catchCones.filter { network.linksAt(it).isNotEmpty() }.mapNotNull { ConeMouth.of(network, it) }
            var hasRisen = false
            var hasComeClear = false
            var before = flight.after(0.0)
            var nearestBefore: Place? = null
            for (sample in 0..BallRolling.LONGEST_FLIGHT * SAMPLES_A_TICK) {
                val ticks = sample.toDouble() / SAMPLES_A_TICK
                val now = flight.after(ticks)
                val takenInBy = if (flight.since + ticks >= after) mouths.firstOrNull { it.takes(now) } else null
                if (takenInBy != null) return throughACone(network, takenInBy, flight, ticks)
                val nearest = stretches.mapNotNull { it.nearestTo(now.where) }.minByOrNull { it.distanceTo(now.where) }
                val caughtAt = when {
                    hasRisen && nearest != null && nearest.isComeDownThrough(before.where, now.where) -> nearest
                    hasComeClear && nearestBefore != null && nearestBefore.isPassedNearestAt(before, nextNearest = nearest, next = now) -> nearestBefore
                    else -> null
                }
                val landing = caughtAt?.let { landingAt(network, it, before, flight.since, ticks - 1.0 / SAMPLES_A_TICK) }
                if (landing != null && landing.time > after) return landing
                if (nearest == null || nearest.distanceTo(now.where) > CLEAR_OF_TRACK) hasComeClear = true
                if (nearest == null || nearest.heightOf(now.where) > OVER_OR_UNDER) hasRisen = true
                before = now
                nearestBefore = nearest
            }
            return null
        }

        /** A ball on [flight] caught by the cone with [mouth], [entry] ticks into it. */
        private fun throughACone(network: TrackNetwork, mouth: ConeMouth, flight: BallRolling.Flight, entry: Double): Landing {
            val funnel = Funnel.through(mouth, flight, entry)
            val link = network.linksAt(mouth.anchor).first()
            val time = ceil(funnel.leaves).toLong()
            val past = (funnel.speed * (time - funnel.leaves)).coerceAtMost(network.lengthOf(link))
            val leavesFromItsStart = link.from.anchor == mouth.anchor
            val at = if (leavesFromItsStart) BallAt(link, past, funnel.speed) else BallAt(link, network.lengthOf(link) - past, -funnel.speed)
            return Landing(time, at, Vec3.ZERO, funnel)
        }

        /** A ball [flying] caught at [place], [ticks] after [since]; null where the track there hangs over it and could not hold it. */
        private fun landingAt(network: TrackNetwork, place: Place, flying: BallStep.Flying, since: Long, ticks: Double): Landing? {
            val speed = flying.velocity.dot(place.toward).coerceIn(-BallRolling.FASTEST, BallRolling.FASTEST)
            val wholeTicks = ceil(ticks).toLong().coerceAtLeast(1)
            val along = (place.along + speed * (wholeTicks - ticks)).coerceIn(0.0, network.lengthOf(place.link))
            val at = BallAt(place.link, along, speed)
            val fallsStraightOff = place.up.y < 0 && BallRolling.leavesTheTrack(network, at)
            return if (fallsStraightOff) null else Landing(since + wholeTicks, at, flying.where.subtract(place.middle))
        }
    }

    /**
     * A place on the track where a ball's middle would ride at [middle], [up] from the track running [toward]; [outward] is the
     * way out past the end of the track, where this is an open end of it.
     */
    private class Place(val link: Link, val along: Double, val middle: Vec3, val up: Vec3, val toward: Vec3, val outward: Vec3?) {
        fun distanceTo(where: Vec3): Double = middle.distanceTo(where)

        fun heightOf(where: Vec3): Double = where.subtract(middle).dot(up)

        fun isComeDownThrough(from: Vec3, to: Vec3): Boolean {
            val isNear = minOf(distanceTo(from), distanceTo(to)) <= CAUGHT_WITHIN
            return outward == null && isNear && heightOf(from) >= -OVER_OR_UNDER && heightOf(to) < -OVER_OR_UNDER
        }

        fun isPassedNearestAt(flying: BallStep.Flying, nextNearest: Place?, next: BallStep.Flying): Boolean {
            val isNearest = nextNearest == null || nextNearest.distanceTo(next.where) > distanceTo(flying.where)
            val isNearEnough = distanceTo(flying.where) <= CAUGHT_WITHIN && heightOf(flying.where) >= -LOWEST_CAUGHT
            val isGoingOut = outward != null && flying.velocity.dot(outward) > GOING_OUT_PAST_AN_END
            return isNearest && isNearEnough && !isGoingOut
        }
    }

    /** The places along [link] that can catch a ball: all of open track, and only the open ends of closed track. */
    private class Stretch(private val network: TrackNetwork, private val link: Link) {
        private val length = network.lengthOf(link)
        private val bounds = AABB(network.pointOf(link.from.anchor), network.pointOf(link.to.anchor))
            .inflate(length / 2 + Gauge.BALL_DIAMETER + CAUGHT_WITHIN)
        private val opensAtItsStart = isOpen(link.from)
        private val opensAtItsEnd = isOpen(link.to)
        private val isOpenTrack = link.gauge == Gauge.GRAVITY

        /** How far along it each point of [middles] is, evenly spread, both its ends among them. */
        private val alongs: List<Double> by lazy {
            val pieces = ceil(length / PIECE_LENGTH).toInt().coerceAtLeast(1)
            (0..pieces).map { length * it / pieces }
        }
        private val middles: List<Vec3> by lazy { alongs.map { BallRolling.middleOf(network, BallAt(link, it, 0.0)) } }

        private fun isOpen(end: End): Boolean = network.linksAt(End(end.anchor, end.side.opposite)).none { it.gauge.isGravity }

        /** The place on it nearest [where], if it is anywhere near. */
        fun nearestTo(where: Vec3): Place? {
            if (!bounds.contains(where)) return null
            if (isOpenTrack) return placeAt(nearestAlong(where))
            val openEnds = listOfNotNull(0.0.takeIf { opensAtItsStart }, length.takeIf { opensAtItsEnd })
            return openEnds.map(::placeAt).minByOrNull { it.distanceTo(where) }
        }

        private fun nearestAlong(where: Vec3): Double {
            var nearest = 0.0
            var nearestDistance = Double.MAX_VALUE
            for (piece in 0..<middles.lastIndex) {
                val piecesWay = middles[piece + 1].subtract(middles[piece])
                val share = (where.subtract(middles[piece]).dot(piecesWay) / piecesWay.lengthSqr()).coerceIn(0.0, 1.0)
                val distance = middles[piece].add(piecesWay.scale(share)).distanceToSqr(where)
                if (distance < nearestDistance) {
                    nearestDistance = distance
                    nearest = alongs[piece] + (alongs[piece + 1] - alongs[piece]) * share
                }
            }
            return nearest
        }

        private fun placeAt(along: Double): Place {
            val track = BallRolling.trackOf(network, link)
            val toward = track.towardAt(along)
            val outward = when {
                along <= 0.0 && opensAtItsStart -> toward.reverse()
                along >= length && opensAtItsEnd -> toward
                else -> null
            }
            return Place(link, along, BallRolling.middleOf(network, BallAt(link, along, 0.0)), BallRolling.upAt(track, along), toward, outward)
        }

        private companion object {
            const val PIECE_LENGTH = 0.25
        }
    }
}
