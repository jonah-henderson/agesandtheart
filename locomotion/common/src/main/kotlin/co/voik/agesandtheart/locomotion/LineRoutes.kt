package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.Crossings
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Held
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.RouteRun
import co.voik.agesandtheart.locomotion.track.Routes
import co.voik.agesandtheart.locomotion.track.Setting
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * A line's legs laid again for a journey: the way through the network its car takes, found by [Routes] from where it stands,
 * its car standing just where it did on the first of them. Worked out alike on the server, which sends it, and on a client,
 * which shows where it would go.
 */
object LineRoutes {
    /**
     * How a car built of [body] crosses a transfer: held beyond it by its bogeys beside the line it meets, as [DockPlans]
     * places them at making, where it has bogeys mounted so.
     */
    fun crossingsOf(body: CarBody): Crossings {
        val box = body.box
        val boxMiddle = Vec3((box.minX() + box.maxX() + 1) / 2.0, (box.minY() + box.maxY() + 1) / 2.0, (box.minZ() + box.maxZ() + 1) / 2.0)
        return Crossings { from, held, facesTheWayItGoes, reached, gauge ->
            val holding = body.holdingFor(held.mounting) ?: return@Crossings null
            val heldAt = body.floorMiddle.subtract(holding.floor)
            val beyond = DockPlans.bogeysBeyond(
                from, holding, heldAt, held.besideFacing, isAfter = true, reached, gauge, box, boxMiddle, facesOnward = facesTheWayItGoes,
            ) ?: return@Crossings null
            val mounting = Mounting(gauge, beyond.rail)
            body.holdingFor(mounting)?.let { Held(mounting, beyond.facing) }
        }
    }

    /** The two ways the car on [line] standing [here] can set off along the span it stands on: onward, then back. */
    fun settingsOf(line: RailLine, network: TrackNetwork, here: Double): List<Setting> {
        val route = line.route
        if (route.size < 2) return emptyList()
        val gauge = line.mounting.gauge
        val held = Held(line.mounting, line.leg.besideFacing)
        val index = route.indices.last { it == 0 || line.track.distanceToPoint(it) <= here }.coerceAtMost(route.lastIndex - 1)
        fun entering(anchor: BlockPos, from: BlockPos): End? =
            network.linksAt(anchor).firstOrNull { it.touches(from) && it.gauge == gauge }?.endAt(anchor)
        val toTheNext = maxOf(line.track.distanceToPoint(index + 1) - here, 0.0)
        val toTheLast = maxOf(here - line.track.distanceToPoint(index), 0.0)
        val faces = line.car.facesOnward
        val onward = entering(route[index + 1], route[index])?.let { Setting(route[index], it, held, faces, toTheNext) }
        val back = entering(route[index], route[index + 1])?.let { Setting(route[index + 1], it, held, !faces, toTheLast) }
        return listOfNotNull(onward, back)
    }

    /** The way the car on [line] standing [here] faces, of [settingsOf]. */
    fun facingSetting(line: RailLine, network: TrackNetwork, here: Double): Setting? =
        settingsOf(line, network, here).getOrNull(if (line.car.facesOnward) 0 else 1)

    /** Every anchor the car on [line], built of [body] and standing [here], can reach. */
    fun reachable(line: RailLine, network: TrackNetwork, body: CarBody, here: Double): Set<BlockPos> =
        Routes.reachable(network, settingsOf(line, network, here), crossingsOf(body))

    /**
     * [line] going to [anchor] by the shortest way its car can ride, from standing [here], and on past it as far as the track
     * runs unswitched; null where none reaches it.
     */
    fun to(line: RailLine, anchor: BlockPos, network: TrackNetwork, body: CarBody, here: Double): RailLine? {
        val runs = Routes.shortest(network, settingsOf(line, network, here), crossingsOf(body)) { it == anchor } ?: return null
        return goingBy(line, runs, network, here)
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
     * and held on each as the run says.
     */
    fun goingBy(line: RailLine, runs: List<RouteRun>, network: TrackNetwork, here: Double): RailLine? {
        val first = runs.firstOrNull()?.chain ?: return null
        val behind = first.anchors.firstOrNull() ?: return null
        val behindIndex = line.route.indexOf(behind).takeIf { it >= 0 } ?: return null
        val isGoingOnward = first.anchors.getOrNull(1)?.let { line.route.indexOf(it) > behindIndex } ?: line.car.facesOnward
        val stillBehind = if (isGoingOnward) line.route.subList(0, behindIndex) else line.route.subList(behindIndex + 1, line.route.size).reversed()
        val withWhatIsBehind = listOf(runs.first().copy(chain = first.copy(anchors = stillBehind + first.anchors))) + runs.drop(1)
        val spanned = withWhatIsBehind.mapNotNull { run -> atLeastASpan(run.chain, network)?.let { run.copy(chain = it) } }
        if (spanned.isEmpty()) return null
        val last = spanned.last()
        val laidRuns = spanned.dropLast(1) + last.copy(chain = Routes.carriedOnPastItsEnd(network, last.chain))
        val legs = laidRuns.map { run -> Leg(run.chain.anchors, network.trackOf(run.chain), run.held.mounting, run.held.besideFacing) }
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
