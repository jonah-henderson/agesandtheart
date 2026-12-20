package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.Routes
import co.voik.agesandtheart.locomotion.track.Setting
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import kotlin.math.abs
import net.minecraft.core.BlockPos

/**
 * A line's legs laid again for a journey: the way through the network its car takes, found by [Routes] from where it stands,
 * its car standing just where it did on the first of them. Worked out alike on the server, which sends it, and on a client,
 * which shows where it would go.
 */
object LineRoutes {
    /** Whether the car on [line], built of [body], can ride track at [gauge]: it has a bogey for it. */
    fun canRide(line: RailLine, body: CarBody): (Gauge) -> Boolean {
        val gauges = body.holdings.map { it.mounting.gauge }.ifEmpty { line.mountings.map { it.gauge } }.toSet()
        return { it in gauges }
    }

    /** The two ways the car on [line] standing [here] can set off along the span it stands on: onward, then back. */
    fun settingsOf(line: RailLine, network: TrackNetwork, here: Double): List<Setting> {
        val route = line.route
        if (route.size < 2) return emptyList()
        val gauge = line.mounting.gauge
        val index = route.indices.last { it == 0 || line.track.distanceToPoint(it) <= here }.coerceAtMost(route.lastIndex - 1)
        fun entering(anchor: BlockPos, from: BlockPos): End? =
            network.linksAt(anchor).firstOrNull { it.touches(from) && it.gauge == gauge }?.endAt(anchor)
        val toTheNext = line.track.distanceToPoint(index + 1) - here
        val toTheLast = here - line.track.distanceToPoint(index)
        val onward = entering(route[index + 1], route[index])?.let { Setting(route[index], it, gauge, maxOf(toTheNext, 0.0)) }
        val back = entering(route[index], route[index + 1])?.let { Setting(route[index + 1], it, gauge, maxOf(toTheLast, 0.0)) }
        return listOfNotNull(onward, back)
    }

    /** The way the car on [line] standing [here] faces, of [settingsOf]. */
    fun facingSetting(line: RailLine, network: TrackNetwork, here: Double): Setting? =
        settingsOf(line, network, here).getOrNull(if (line.car.facesOnward) 0 else 1)

    /**
     * [line] going to [anchor] by the shortest way its car can ride, from standing [here], and on past it as far as the track
     * runs unswitched; null where none reaches it.
     */
    fun to(line: RailLine, anchor: BlockPos, network: TrackNetwork, body: CarBody, here: Double): RailLine? {
        val runs = Routes.shortest(network, settingsOf(line, network, here), canRide(line, body)) { it == anchor } ?: return null
        return goingBy(line, runs, network, body, here)
    }

    /** Where [anchor] is along [line], on the last of its legs that runs through it. */
    fun boundAt(line: RailLine, anchor: BlockPos): Bound? {
        val legIndex = line.legs.indexOfLast { anchor in it.route }.takeIf { it >= 0 } ?: return null
        val leg = line.legs[legIndex]
        return Bound(legIndex, leg.track.distanceToPoint(leg.route.lastIndexOf(anchor)))
    }

    /**
     * [line] laid along [runs], the first beginning with the anchor behind its car on the span it stands on [here], and the
     * line's own track behind that kept before it: its car standing where it did and facing as it did, on the first of them. Each leg is mounted as one of the line's own on the same
     * track was, or else by the body's bogeys for its gauge. Null where it has no bogey for one.
     */
    fun goingBy(line: RailLine, runs: List<Chain>, network: TrackNetwork, body: CarBody, here: Double): RailLine? {
        val behind = runs.firstOrNull()?.anchors?.firstOrNull() ?: return null
        val behindIndex = line.route.indexOf(behind).takeIf { it >= 0 } ?: return null
        val isGoingOnward = runs.first().anchors.getOrNull(1)?.let { line.route.indexOf(it) > behindIndex } ?: line.car.facesOnward
        val stillBehind = if (isGoingOnward) line.route.subList(0, behindIndex) else line.route.subList(behindIndex + 1, line.route.size).reversed()
        val withWhatIsBehind = listOf(runs.first().copy(anchors = stillBehind + runs.first().anchors)) + runs.drop(1)
        val spanned = withWhatIsBehind.mapNotNull { atLeastASpan(it, network) }
        if (spanned.isEmpty()) return null
        val laidRuns = spanned.dropLast(1) + Routes.carriedOnPastItsEnd(network, spanned.last())
        val legs = mutableListOf<Leg>()
        for ((index, run) in laidRuns.withIndex()) {
            val known = if (index == 0) KnownMounting.of(line.leg) else line.mountingKnownFor(run)
            val mounting = known?.mounting ?: mountingFor(run.gauge, body, legs.lastOrNull()) ?: return null
            val besideFacing = known?.besideFacing ?: legs.lastOrNull()?.besideFacing?.takeIf { mounting.isBeside }
            legs += Leg(run.anchors, network.trackOf(run), mounting, besideFacing)
        }
        val first = legs.first()
        val standingAt = first.track.distanceToPoint(stillBehind.size) + abs(here - line.track.distanceToPoint(behindIndex))
        val facing = line.track.towardAt(here).scale(if (line.car.facesOnward) 1.0 else -1.0)
        val facesOnward = first.track.towardAt(standingAt).dot(facing) >= 0
        return line.laidAlong(legs).copy(onLeg = 0, crossing = null, car = CarState(facesOnward = facesOnward, standingAt = standingAt))
    }

    /**
     * How a car built of [body] is mounted on track at [gauge] it has never run on, coming off [before]: by a bogey of its
     * for that gauge, held as it was before where it has one held so.
     */
    private fun mountingFor(gauge: Gauge, body: CarBody, before: Leg?): Mounting? {
        val forTheGauge = body.holdings.map { it.mounting }.filter { it.gauge == gauge }
        return forTheGauge.firstOrNull { it.hold == before?.mounting?.hold } ?: forTheGauge.firstOrNull()
    }

    /** [run], where it is a single anchor, carried on to the next anchor its track reaches, so that it is track to stand on. */
    private fun atLeastASpan(run: Chain, network: TrackNetwork): Chain? {
        if (run.anchors.size >= 2) return run
        val anchor = run.anchors.singleOrNull() ?: return null
        val next = network.linksAt(anchor).firstOrNull { it.gauge == run.gauge }?.endAcrossFrom(anchor)?.anchor ?: return null
        return run.copy(anchors = listOf(anchor, next))
    }
}
