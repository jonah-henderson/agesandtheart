package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.CarState
import co.voik.agesandtheart.locomotion.track.Chain
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Held
import co.voik.agesandtheart.locomotion.track.HeldBeyond
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.RouteRider
import co.voik.agesandtheart.locomotion.track.Routes
import co.voik.agesandtheart.locomotion.track.Setting
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3

/**
 * A car standing at the end of [track], about to leave it by the transfer there: held as [holding] says, from [heldAt] in its
 * cells, facing [besideFacing] where that is beside the track, and onward along it where [facesOnward].
 */
class Leaving(val track: Track, val holding: Holding, val heldAt: Vec3, val besideFacing: Direction?, val facesOnward: Boolean) {
    val pose: CarPose by lazy(LazyThreadSafetyMode.NONE) {
        CarPose.of(track, holding, CarState(standingAt = track.length, facesOnward = facesOnward), 0.0, besideFacing = besideFacing)
    }

    /** Where [world] is in its cells, once it has pivoted about where it is held to be turned as [pivoted] is. */
    fun inTheCar(world: Vec3, pivoted: CarPose = pose): Vec3 = pivoted.turnedBack(world.subtract(pivoted.heldAt)).add(heldAt)

    companion object {
        /** A car of [body] leaving [track] held as [held], or null where it has no bogeys to be. */
        fun of(body: CarBody, track: Track, held: Held, facesOnward: Boolean): Leaving? {
            val holding = body.holdingFor(held.mounting) ?: return null
            return Leaving(track, holding, body.floorMiddle.subtract(holding.floor), held.besideFacing, facesOnward)
        }
    }
}

/** Where a bogey would go in a car, in its cells: [cells], each with the side its partner is on where it is wide, holding it as [mounting] says. */
data class BogeyPlace(val cells: Map<BlockPos, Direction?>, val mounting: Mounting) {
    /** The bogey there, of [block]'s kind, as the car holds it. */
    fun statesOf(block: BogeyBlock): Map<BlockPos, BlockState> =
        cells.mapValues { (_, partner) -> block.mountedState(mounting.rail, mounting.trackAxis, partner) }
}

/**
 * The bogeys a car lacks to cross the transfers it can reach, each where it would take the track beyond with the car moving
 * less than a block: found by riding [network] every way the car can go, with the routes' own rider. [bogeyFor] is the block
 * a bogey of a gauge is.
 */
class BogeysWanted(private val network: TrackNetwork, private val bogeyFor: (Gauge) -> BogeyBlock?) {

    private class Missed(val leaving: Leaving, val reached: Track, val gauge: Gauge)

    /**
     * Where [body] wants bogeys, setting off as each of [settings]. Beyond a transfer it cannot cross, it is taken to have
     * the bogey wanted there where only one place would do; where several would, what lies beyond waits on which is chosen.
     */
    fun by(body: CarBody, settings: List<Setting>): List<BogeyPlace> {
        val asked = Asked(network, body.blocks, settings)
        synchronized(answers) { answers[asked] }?.let { return it }
        return workedOut(body, settings).also { synchronized(answers) { answers[asked] = it } }
    }

    private fun workedOut(body: CarBody, settings: List<Setting>): List<BogeyPlace> {
        val wanted = LinkedHashSet<BogeyPlace>()
        var fitted = body
        repeat(MOST_IN_A_ROW) {
            val placesByTransfer = missedBy(fitted, settings).map { placesFor(it, fitted) }.filter { it.isNotEmpty() }
            wanted += placesByTransfer.flatten()
            val certain = placesByTransfer.mapNotNull { it.singleOrNull() }.distinct()
            if (certain.isEmpty()) return wanted.toList()
            fitted = certain.fold(fitted) { sofar, place -> withBogeyAt(place, sofar) ?: sofar }
        }
        return wanted.toList()
    }

    fun withBogeyAt(place: BogeyPlace, body: CarBody): CarBody? = bogeyFor(place.mounting.gauge)?.let { CarBody(body.blocks + place.statesOf(it)) }

    /** The transfers [body] comes to and can cross no way it comes to them. */
    private fun missedBy(body: CarBody, settings: List<Setting>): List<Missed> {
        val rider = LineRoutes.riderOf(body)
        val missed = mutableListOf<Missed>()
        val crossed = HashSet<Track>()
        val watching = object : RouteRider by rider {
            override fun heldAcross(from: Track, held: Held, facesTheWayItGoes: Boolean, reached: Track, gauge: Gauge): HeldBeyond? {
                val beyond = rider.heldAcross(from, held, facesTheWayItGoes, reached, gauge)
                if (beyond != null) crossed += reached
                else Leaving.of(body, from, held, facesTheWayItGoes)?.let { missed += Missed(it, reached, gauge) }
                return beyond
            }
        }
        Routes.reachable(network, settings, watching)
        return missed.filter { it.reached !in crossed }
    }

    /**
     * Where one bogey would take the track [missed]: for track running up, on each side a car on a single bogey can turn to
     * it, and otherwise where that track is as the car stands, which turns on the bogey wanted if it must.
     */
    private fun placesFor(missed: Missed, body: CarBody): List<BogeyPlace> {
        val leaving = missed.leaving
        val runsUp = Direction.getApproximateNearest(missed.reached.towardAt(0.0)).axis.isVertical
        val turnsToEachSide = runsUp && body.isOnASingleBogey(leaving.holding.mounting)
        fun facing(side: Direction): CarPose {
            val beside = Holding(Mounting(missed.gauge, Direction.SOUTH), Vec3.ZERO, HALF_A_BLOCK)
            val after = CarPose.of(missed.reached, beside, CarState(standingAt = 0.0), 0.0, besideFacing = side)
            return CarPose.turnedAs(leaving.pose, after.turned)
        }
        val poses = if (turnsToEachSide) Direction.Plane.HORIZONTAL.map(::facing) else listOf(leaving.pose)
        fun takesItAcross(place: BogeyPlace): Boolean {
            val fitted = withBogeyAt(place, body) ?: return false
            val held = Held(leaving.holding.mounting, leaving.besideFacing)
            return LineRoutes.riderOf(fitted).heldAcross(leaving.track, held, leaving.facesOnward, missed.reached, missed.gauge) != null
        }
        return poses.mapNotNull { placeIn(it, missed, runsUp, body) }.distinct().filter(::takesItAcross)
    }

    /**
     * The best place for a bogey in [body] pivoted as [pose]: within a block of where the track [missed] is then, somewhere
     * free and against the car where one is, and the nearest of those.
     */
    private fun placeIn(pose: CarPose, missed: Missed, runsUp: Boolean, body: CarBody): BogeyPlace? {
        val lineAt = missed.leaving.inTheCar(missed.reached.pointAt(0.0), pose)
        val rail = railToward(lineAt, runsUp, body.boxMiddle)
        val mounting = Mounting(missed.gauge, rail)
        val across = DockPlans.thirdAxis(mounting.trackAxis, rail.axis)
        fun movedBy(place: BogeyPlace) = CarBody.heldAt(place.cells.keys, mounting).distanceTo(lineAt)
        fun isInTheWay(place: BogeyPlace) = place.cells.keys.any { it in body.blocks }
        fun isAgainstTheCar(place: BogeyPlace) = place.cells.keys.any { cell -> Direction.entries.any { it != rail && cell.relative(it) in body.blocks } }
        val steps = listOf(0.0, -1.0, 1.0)
        return steps.flatMap { x -> steps.flatMap { y -> steps.map { z -> Vec3(x, y, z) } } }
            .map { BogeyPlace(DockPlans.cellsAround(lineAt.add(it), across, missed.gauge), mounting) }
            .filter { movedBy(it) < MOVES_LESS_THAN }
            .minWithOrNull(compareBy(::isInTheWay, { !isAgainstTheCar(it) }, ::movedBy))
    }

    companion object {
        /** How far a car may move, in blocks, crossing by a bogey put where one is shown. */
        private const val MOVES_LESS_THAN = 1.0 - 1.0e-6
        private const val MOST_IN_A_ROW = 8
        private const val HALF_A_BLOCK = 0.5
        private const val ANSWERS_KEPT = 32

        private data class Asked(val network: TrackNetwork, val blocks: Map<BlockPos, BlockState>, val settings: List<Setting>)

        /** The latest answers, since ghosts are asked for every tick and a network and a car seldom change. */
        private val answers = object : LinkedHashMap<Asked, List<BogeyPlace>>(ANSWERS_KEPT, 0.75f, true) {
            override fun removeEldestEntry(eldest: Map.Entry<Asked, List<BogeyPlace>>): Boolean = size > ANSWERS_KEPT
        }

        /** The way track at [lineAt] in a car lies from the bogey that would hold the car on it: out from the car's [middle]. */
        fun railToward(lineAt: Vec3, runsUp: Boolean, middle: Vec3): Direction {
            val sides = if (runsUp) Direction.Plane.HORIZONTAL.toList() else listOf(Direction.UP, Direction.DOWN)
            return sides.maxBy { it.unitVec3.dot(lineAt.subtract(middle)) }
        }

        /** Every way a car standing at [anchor] on [chain], held as [held] and facing onward along it where [facesOnward], can set off. */
        fun settingsAt(anchor: BlockPos, chain: Chain, network: TrackNetwork, held: Held, facesOnward: Boolean): List<Setting> {
            val index = chain.anchors.indexOf(anchor)
            fun going(from: BlockPos, to: BlockPos, isOnward: Boolean): Setting? {
                val entered = network.linksAt(to).firstOrNull { it.touches(from) && it.gauge == chain.gauge }?.endAt(to) ?: return null
                return Setting(from, entered, held, facesTheWayItGoes = facesOnward == isOnward, distance = 0.0)
            }
            val spans = listOfNotNull(
                chain.anchors.getOrNull(index - 1)?.let { it to anchor },
                chain.anchors.getOrNull(index + 1)?.let { anchor to it },
            )
            return spans.flatMap { (behind, ahead) -> listOfNotNull(going(behind, ahead, isOnward = true), going(ahead, behind, isOnward = false)) }
        }
    }
}
