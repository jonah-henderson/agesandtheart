package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Held
import co.voik.agesandtheart.locomotion.track.HeldBeyond
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.RouteRider
import co.voik.agesandtheart.locomotion.track.RouteRun
import co.voik.agesandtheart.locomotion.track.Routes
import co.voik.agesandtheart.locomotion.track.Setting
import co.voik.agesandtheart.locomotion.track.SpanBetween
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import kotlin.math.abs
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction

/**
 * A line's legs laid again for a journey: the way through the network its car takes, found by [Routes] from where it stands,
 * its car standing just where it did on the first of them. Worked out alike on the server, which sends it, and on a client,
 * which shows where it would go.
 */
object LineRoutes {
    private const val HALF_A_BLOCK = 0.5

    /** How far any part of a car crossing a transfer as it stands may move, from standing at one end to standing at the other, in blocks. */
    const val MOST_MOTION_ACROSS = 3.0

    /**
     * What a route asks of a car built of [body]: across a transfer, it is held beyond by its bogeys on the side of it that
     * track is, where it has bogeys mounted so and no part of it moves further than [MOST_MOTION_ACROSS] crossing; or else
     * turned as [TurningAcross] says; and it fits on a turntable's deck where its ends, held at the pivot, stand within the
     * deck. Track that bends is closed to it where it has too many bogeys to keep them all on that, unless it is taken to
     * bend [whateverItsBogeys].
     */
    fun riderOf(body: CarBody, whateverItsBogeys: Boolean = false): RouteRider {
        val box = body.box
        val corners = listOf(box.minX(), box.maxX() + 1).flatMap { x ->
            listOf(box.minY(), box.maxY() + 1).flatMap { y -> listOf(box.minZ(), box.maxZ() + 1).map { z -> body.fromFloor(BlockPos(x, y, z)) } }
        }
        return object : RouteRider {
            override fun heldAcross(from: Track, held: Held, facesTheWayItGoes: Boolean, reached: Track, gauge: Gauge): HeldBeyond? {
                val leaving = Leaving.of(body, from, held, facesTheWayItGoes) ?: return null
                return asItStands(leaving, reached, gauge)?.let { HeldBeyond(it) } ?: TurningAcross.onto(leaving, reached, gauge, body)
            }

            private fun asItStands(leaving: Leaving, reached: Track, gauge: Gauge): Held? {
                val runs = Direction.getApproximateNearest(leaving.pose.turnedBack(reached.towardAt(0.0))).axis
                val runsAcrossTheCar = runs == Direction.Axis.X
                if (runsAcrossTheCar) return null
                val rail = BogeysWanted.railToward(leaving.inTheCar(reached.pointAt(0.0)), runs.isVertical, body.boxMiddle)
                val holdingBeyond = body.holdingFor(Mounting(gauge, rail)) ?: return null
                val facing = Direction.getApproximateNearest(leaving.pose.facing.x, 0.0, leaving.pose.facing.z).takeIf { runs.isVertical }
                val after = CarPose.of(reached, holdingBeyond, CarState(standingAt = 0.0, facesOnward = leaving.facesOnward), 0.0, besideFacing = facing)
                return Held(holdingBeyond.mounting, facing).takeIf { mostMovedBetween(leaving.pose, after) <= MOST_MOTION_ACROSS }
            }

            /** How far the corner of the car that moves furthest goes from [before] to [after], so that turning counts as well as sliding. */
            private fun mostMovedBetween(before: CarPose, after: CarPose): Double = corners.maxOf { corner ->
                before.placeFromFloor(corner).distanceTo(after.placeFromFloor(corner))
            }

            override fun takesBends(held: Held): Boolean = whateverItsBogeys || !body.hasTooManyBogeysToBend(held.mounting)

            override fun fitsOnADeck(held: Held, reach: Double): Boolean {
                val holding = body.holdingFor(held.mounting) ?: return false
                val ends = body.endsAhead(holding)
                return maxOf(abs(ends.start), abs(ends.endInclusive)) + HALF_A_BLOCK <= reach
            }
        }
    }

    /** The two ways the car on [line] standing [here] can set off along the span it stands on, onward and back, where laid. */
    fun settingsOf(line: RailLine, network: TrackNetwork, here: Double): List<Setting> =
        listOfNotNull(settingOf(line, network, here, isOnward = true), settingOf(line, network, here, isOnward = false))

    /** The way the car on [line] standing [here] faces, or the way behind it where [isBackwards]. */
    fun facingSetting(line: RailLine, network: TrackNetwork, here: Double, isBackwards: Boolean = false): Setting? =
        settingOf(line, network, here, isOnward = line.car.facesOnward != isBackwards)

    /** The car on [line] standing [here] setting off along the span it stands on, onward along its leg where [isOnward]. */
    private fun settingOf(line: RailLine, network: TrackNetwork, here: Double, isOnward: Boolean): Setting? {
        val route = line.route
        if (route.size < 2) return null
        val gauge = line.mounting.gauge
        val held = Held(line.mounting, line.leg.besideFacing)
        val index = route.indices.last { it == 0 || line.track.distanceToPoint(it) <= here }.coerceAtMost(route.lastIndex - 1)
        val (behind, ahead) = if (isOnward) route[index] to route[index + 1] else route[index + 1] to route[index]
        val distance = if (isOnward) line.track.distanceToPoint(index + 1) - here else here - line.track.distanceToPoint(index)
        val entered = network.linksAt(ahead).firstOrNull { it.touches(behind) && it.gauge == gauge }?.endAt(ahead) ?: return null
        val facesTheWayItGoes = line.car.facesOnward == isOnward
        return Setting(behind, entered, held, facesTheWayItGoes, maxOf(distance, 0.0))
    }

    /** Every anchor the car on [line], built of [body] and standing [here], can reach. */
    fun reachable(line: RailLine, network: TrackNetwork, body: CarBody, here: Double): Set<BlockPos> =
        Routes.reachable(network, settingsOf(line, network, here), riderOf(body))

    /**
     * [line] going to [anchor] by the shortest way its car can ride, from standing [here], and on past it as far as the track
     * runs unswitched; null where none reaches it.
     */
    fun to(line: RailLine, anchor: BlockPos, network: TrackNetwork, body: CarBody, here: Double, standing: List<BookedStretch> = emptyList()): RailLine? =
        toNearest(line, network, body, here, standing) { it == anchor }?.first

    /**
     * [line] laid to go to the nearest anchor that [isGoal], round the cars [standing] and the spans [avoiding] where it can,
     * and through them where it cannot and [mayGoThrough]; with the anchor it reaches. Null where none is reached.
     */
    fun toNearest(
        line: RailLine,
        network: TrackNetwork,
        body: CarBody,
        here: Double,
        standing: List<BookedStretch>,
        avoiding: Set<SpanBetween> = emptySet(),
        mayGoThrough: Boolean = true,
        isGoal: (BlockPos) -> Boolean,
    ): Pair<RailLine, BlockPos>? {
        val rider = riderOf(body)
        val settings = settingsOf(line, network, here)
        val isAvoidingAny = standing.isNotEmpty() || avoiding.isNotEmpty()
        val roundThem = if (isAvoidingAny) roundCarsStanding(settings, network, rider, standing, avoiding, isGoal) else null
        val throughThem = if (roundThem == null && (mayGoThrough || !isAvoidingAny)) Routes.shortest(network, settings, rider, isGoal = isGoal) else null
        val runs = roundThem ?: throughThem ?: return null
        val reached = runs.last().chain.anchors.last()
        return goingBy(line, runs, network, here, rider)?.let { it to reached }
    }

    /**
     * The shortest way to an anchor that [isGoal] along no span a car [standing] holds nor any of [avoiding]; leaving the
     * span the car is on toward none of those standing.
     * Null where there is no such way.
     */
    private fun roundCarsStanding(
        settings: List<Setting>,
        network: TrackNetwork,
        rider: RouteRider,
        standing: List<BookedStretch>,
        avoiding: Set<SpanBetween>,
        isGoal: (BlockPos) -> Boolean,
    ): List<RouteRun>? {
        val held = standing.groupBy { it.span }
        fun isPassable(link: Link): Boolean {
            val span = SpanBetween.of(link.from.anchor, link.to.anchor)
            return span !in held && span !in avoiding
        }
        fun isClearAhead(setting: Setting): Boolean {
            val span = SpanBetween.of(setting.behind, setting.entered.anchor)
            val stretches = held[span] ?: return true
            val link = network.linksAt(setting.entered.anchor).firstOrNull { it.touches(setting.behind) } ?: return true
            val length = network.lengthOf(link)
            val isHeadedForItsFirst = setting.entered.anchor == span.first
            val here = if (isHeadedForItsFirst) setting.distance else length - setting.distance
            fun isAhead(stretch: BookedStretch): Boolean {
                val middle = (stretch.from + stretch.to) / 2
                return if (isHeadedForItsFirst) middle < here else middle > here
            }
            return stretches.none(::isAhead)
        }
        val clear = settings.filter(::isClearAhead).ifEmpty { return null }
        return Routes.shortest(network, clear, rider, ::isPassable, isGoal)
    }

    /** Whether only its having too many bogeys to bend keeps the car on [line], built of [body] and standing [here], from [anchor]. */
    fun isKeptByABendFrom(anchor: BlockPos, line: RailLine, network: TrackNetwork, body: CarBody, here: Double): Boolean {
        val settings = settingsOf(line, network, here)
        val couldReach = Routes.reachable(network, settings, riderOf(body, whateverItsBogeys = true))
        return anchor in couldReach && anchor !in Routes.reachable(network, settings, riderOf(body))
    }

    /** Where [anchor] is along [line], on the last of its legs that runs through it. */
    fun boundAt(line: RailLine, anchor: BlockPos): Bound? {
        val legIndex = line.legs.indexOfLast { anchor in it.route }.takeIf { it >= 0 } ?: return null
        val leg = line.legs[legIndex]
        return Bound(legIndex, leg.track.distanceToPoint(leg.route.lastIndexOf(anchor)))
    }

    /**
     * [line] laid along [runs], the first beginning with the anchor behind its car on the span it stands on [here], and the
     * line's own track behind that kept before it: its car standing where it did and facing as it did, on the first of them,
     * and held on each as the run says. The last is carried on past its end as far as [rider] could go.
     */
    fun goingBy(line: RailLine, runs: List<RouteRun>, network: TrackNetwork, here: Double, rider: RouteRider): RailLine? {
        val first = runs.firstOrNull()?.chain ?: return null
        val behind = first.anchors.firstOrNull() ?: return null
        val behindIndex = line.route.indexOf(behind).takeIf { it >= 0 } ?: return null
        val isGoingOnward = first.anchors.getOrNull(1)?.let { line.route.indexOf(it) > behindIndex } ?: line.car.facesOnward
        val stillBehind = if (isGoingOnward) line.route.subList(0, behindIndex) else line.route.subList(behindIndex + 1, line.route.size).reversed()
        val withWhatIsBehind = listOf(runs.first().copy(chain = first.copy(anchors = stillBehind + first.anchors))) + runs.drop(1)
        val spanned = withWhatIsBehind.mapNotNull { run -> atLeastASpan(run.chain, network)?.let { run.copy(chain = it) } }
        if (spanned.isEmpty()) return null
        val last = spanned.last()
        val laidRuns = spanned.dropLast(1) + last.copy(chain = Routes.carriedOnPastItsEnd(network, last.chain) { Routes.takesTheBendsOf(it, network, last.held, rider) })
        val legs = laidRuns.map { run -> Leg(run.chain.anchors, network.trackOf(run.chain), run.held.mounting, run.held.besideFacing, run.turn) }
        val firstLeg = legs.first()
        val standingAt = firstLeg.track.distanceToPoint(stillBehind.size) + abs(here - line.track.distanceToPoint(behindIndex))
        val facing = line.track.towardAt(here).scale(if (line.car.facesOnward) 1.0 else -1.0)
        val facesOnward = firstLeg.track.towardAt(standingAt).dot(facing) >= 0
        return line.laidAlong(legs).copy(onLeg = 0, crossing = null, car = CarState(facesOnward = facesOnward, standingAt = standingAt))
    }

    /** [run], where it is a single anchor, carried on to the next anchor its track reaches, so that it is track to stand on. */
    private fun atLeastASpan(run: Chain, network: TrackNetwork): Chain? {
        if (run.anchors.size >= 2) return run
        val anchor = run.anchors.singleOrNull() ?: return null
        val next = network.linksAt(anchor).firstOrNull { it.gauge == run.gauge }?.endAcrossFrom(anchor)?.anchor ?: return null
        return run.copy(anchors = listOf(anchor, next))
    }
}
