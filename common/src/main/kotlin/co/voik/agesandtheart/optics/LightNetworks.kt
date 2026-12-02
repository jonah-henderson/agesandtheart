package co.voik.agesandtheart.optics

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ARGB
import net.minecraft.world.level.block.state.BlockState
import java.util.WeakHashMap

/**
 * The light a network of conduits carries: every conduit in it, the colour of all the light put in, and its [strength]
 * as a beam's is drawn ([BeamSegment.strength]).
 */
data class CarriedLight(val conduits: Set<BlockPos>, val colour: Int, val strength: Int = 1) {
    companion object {
        val CODEC: Codec<CarriedLight> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.listOf().xmap({ it.toSet() }, { it.toList() }).fieldOf("conduits").forGetter(CarriedLight::conduits),
                Codec.INT.fieldOf("colour").forGetter(CarriedLight::colour),
                Codec.INT.optionalFieldOf("strength", 1).forGetter(CarriedLight::strength),
            ).apply(instance, ::CarriedLight)
        }
    }
}

/** A block entity putting light into a network, kept on both sides so the light it carries can be drawn. */
interface CarriesLight {
    /** What its network carries, where it is the one that draws it, or null. */
    val carried: CarriedLight?
}

/**
 * Light across optical conduits: everything joined to one network of them shares, at once, the light put into it, and
 * capacitor clusters store it and give it back across the networks they join ([LightSolve], design §7.4).
 *
 * Collectors and receivers a beam is reaching put light in; emitters and dispersion lenses fed by a conduit and receivers
 * no beam is reaching take it out, each asking for a full light. Everything joined through capacitors is solved together,
 * once a tick, the first time anything in it asks, and every other asker that tick reads what was found.
 *
 * No light is put into a network that an emitter drawing on it, or on a network its capacitors give into, has focused
 * already, so light never comes back round to an emitter and adds to itself. An emitter takes nothing from a network it
 * feeds itself.
 */
object LightNetworks {
    /** Past this many conduits a network is not followed further. */
    private const val MOST_CONDUITS = 4096

    /** Past this many networks joined through capacitors, none more is followed. */
    private const val MOST_NETWORKS_JOINED = 64

    /** One network: its conduits, and the blocks it joins with the face it joins each at. */
    data class Network(val conduits: Set<BlockPos>, val endpoints: Set<Endpoint>)

    data class Endpoint(val pos: BlockPos, val face: Direction)

    /** What a network carries this tick, and which endpoint draws it. */
    private class Settled(val network: Network, val toEachOutput: Light?, val carried: Light?, val drawnBy: BlockPos?)

    /** Everything settled in one level this tick. */
    private class Tick(val gameTime: Long) {
        val networks = HashMap<BlockPos, Settled>()
        val clustered = HashSet<BlockPos>()
    }

    /**
     * The tick each level last settled, kept between askers within a tick and dropped with its level. Read and written on
     * the server thread only.
     */
    private val ticks = WeakHashMap<ServerLevel, Tick>()

    /**
     * The light reaching the output at [output] from the networks it draws on: the one on its joining side, or every one
     * joined to an emitter's sides but its front or a receiver's but its receiving face, leaving out any it feeds itself.
     */
    fun lightFor(level: ServerLevel, output: BlockPos): Light? {
        val state = level.getBlockState(output)
        val sides = when (state.block) {
            is AstriteEmitterBlock -> AstriteEmitterBlock.drawingSides(state)
            is BeamReceiverBlock -> BeamReceiverBlock.conduitSides(state)
            else -> listOfNotNull(OpticalConduitBlock.joiningSide(state))
        }
        val drawnOn = sides.mapNotNull { settledAt(level, output.relative(it)) }.distinct()
            .filterNot { feedsItself(level, it.network, output) }
        return Light.together(drawnOn.mapNotNull { it.toEachOutput })
    }

    /**
     * What the networks joined to [endpoint] carry, of those it puts light into and comes first by position of every
     * endpoint that does, so each lit network is drawn once; null where there are none. A capacitor is asked of the
     * network at its discharge face, an emitter of the one at its front, and a receiver of every one on its sides. Where it
     * draws several, they are drawn together in the brightest one's light.
     */
    fun carriedFrom(level: ServerLevel, endpoint: BlockPos): CarriedLight? {
        val state = level.getBlockState(endpoint)
        val sides = when (state.block) {
            is CapacitorBlock -> listOf(CapacitorBlock.dischargeFace(state))
            is AstriteEmitterBlock -> listOf(state.getValue(AstriteEmitterBlock.FACING))
            is BeamReceiverBlock -> BeamReceiverBlock.conduitSides(state)
            else -> listOfNotNull(OpticalConduitBlock.joiningSide(state))
        }
        val drawn = sides.mapNotNull { settledAt(level, endpoint.relative(it)) }.distinct()
            .filter { it.drawnBy == endpoint && it.carried != null }
        val brightest = drawn.mapNotNull { it.carried }.maxByOrNull { it.intensity } ?: return null
        val conduits = drawn.flatMap { it.network.conduits }.toSet()
        return CarriedLight(conduits, ARGB.opaque(brightest.colour.tint), BeamSegment.strengthOf(brightest))
    }

    /** Whether [endpoint] is an emitter's front, where it feeds a conduit. */
    private fun feedsOn(level: ServerLevel, endpoint: Endpoint): Boolean {
        val state = level.getBlockState(endpoint.pos)
        return state.block is AstriteEmitterBlock && endpoint.face == state.getValue(AstriteEmitterBlock.FACING)
    }

    /** Whether the emitter at [emitter] feeds [network] at its front, so takes none of that network's light. */
    private fun feedsItself(level: ServerLevel, network: Network, emitter: BlockPos): Boolean =
        network.endpoints.any { it.pos == emitter && feedsOn(level, it) }

    /** Whether [endpoint] is a side of an emitter drawing on [network], one it does not feed itself. */
    private fun drawsOn(level: ServerLevel, network: Network, endpoint: Endpoint): Boolean {
        val isAnEmittersConduitSide = level.getBlockState(endpoint.pos).block is AstriteEmitterBlock && !feedsOn(level, endpoint)
        return isAnEmittersConduitSide && !feedsItself(level, network, endpoint.pos)
    }

    /** Settles the capacitor cluster at [capacitor] this tick, with every network joined to it, if nothing has yet. */
    fun settleAround(level: ServerLevel, capacitor: BlockPos) {
        val tick = tickOf(level)
        if (capacitor !in tick.clustered) settle(level, tick, startConduit = null, startCapacitor = capacitor)
    }

    private fun tickOf(level: ServerLevel): Tick {
        val last = ticks[level]
        if (last != null && last.gameTime == level.gameTime) return last
        return Tick(level.gameTime).also { ticks[level] = it }
    }

    private fun settledAt(level: ServerLevel, conduit: BlockPos): Settled? {
        if (!OpticalConduitBlock.carriesLight(level.getBlockState(conduit))) return null
        val tick = tickOf(level)
        tick.networks[conduit]?.let { return it }
        settle(level, tick, startConduit = conduit, startCapacitor = null)
        return tick.networks[conduit]
    }

    /** Finds every network and cluster joined to where it starts, solves them together, and keeps what was found. */
    private fun settle(level: ServerLevel, tick: Tick, startConduit: BlockPos?, startCapacitor: BlockPos?) {
        val joined = Joined(level)
        startConduit?.let(joined::addNetwork)
        startCapacitor?.let(joined::addCluster)
        joined.followAll()

        val solution = LightSolve.solve(joined.networks.map(joined::inputsOf), joined.clusters.map(joined::inputsOf))

        for ((at, network) in joined.networks.withIndex()) {
            val out = solution.networks[at]
            val settled = Settled(network, out.toEachOutput, out.carried, joined.drawerOf(network, out))
            for (conduit in network.conduits) tick.networks[conduit] = settled
        }
        for ((at, cluster) in joined.clusters.withIndex()) {
            val shares = LightSolve.evenly(solution.stored[at], cluster.size)
            for ((capacitor, share) in cluster.zip(shares)) {
                (level.getBlockEntity(capacitor) as? CapacitorBlockEntity)?.storeShare(share)
                tick.clustered += capacitor
            }
        }
    }

    /** The networks and capacitor clusters joined to one another, as they are followed out from a start. */
    private class Joined(val level: ServerLevel) {
        val networks = mutableListOf<Network>()
        val clusters = mutableListOf<List<BlockPos>>()
        private val networkOf = HashMap<BlockPos, Int>()
        private val clusterOf = HashMap<BlockPos, Int>()
        private val waitingNetworks = ArrayDeque<Network>()
        private val waitingClusters = ArrayDeque<List<BlockPos>>()

        fun addNetwork(start: BlockPos) {
            val isNew = start !in networkOf && OpticalConduitBlock.carriesLight(level.getBlockState(start))
            if (!isNew || networks.size >= MOST_NETWORKS_JOINED) return
            val network = networkFrom(level, start)
            for (conduit in network.conduits) networkOf[conduit] = networks.size
            networks += network
            waitingNetworks += network
        }

        fun addCluster(capacitor: BlockPos) {
            if (capacitor in clusterOf) return
            val cluster = CapacitorBlock.clusterAt(level, capacitor)
            for (member in cluster) clusterOf[member] = clusters.size
            clusters += cluster
            waitingClusters += cluster
        }

        fun followAll() {
            while (waitingNetworks.isNotEmpty() || waitingClusters.isNotEmpty()) {
                waitingNetworks.removeFirstOrNull()?.let { network ->
                    network.endpoints.filter { isACapacitor(it.pos) }.forEach { addCluster(it.pos) }
                }
                waitingClusters.removeFirstOrNull()?.let { cluster ->
                    for (capacitor in cluster) {
                        val state = level.getBlockState(capacitor)
                        addNetwork(capacitor.relative(CapacitorBlock.chargeFace(state)))
                        addNetwork(capacitor.relative(CapacitorBlock.dischargeFace(state)))
                    }
                }
            }
        }

        fun inputsOf(network: Network): LightSolve.NetworkIn {
            val others = network.endpoints.filterNot { isACapacitor(it.pos) }
            val refusing = refusedBy(network)
            return LightSolve.NetworkIn(
                ordinary = others.mapNotNull { lightPutIn(level, it, refusing) },
                outputs = others.filter { takesLightOut(level, network, it) }.map { it.pos }.distinct().size,
                chargeFaces = clustersAt(network, CapacitorBlock::chargeFace),
                dischargeFaces = clustersAt(network, CapacitorBlock::dischargeFace),
            )
        }

        /** The clusters of the capacitors joined to [network] at their [face]. */
        private fun clustersAt(network: Network, face: (BlockState) -> Direction): List<Int> = network.endpoints
            .filter { isACapacitor(it.pos) && it.face == face(level.getBlockState(it.pos)) }
            .mapNotNull { clusterOf[it.pos] }

        private val refusals = HashMap<Int, Set<BlockPos>>()

        /**
         * The emitters whose light [network] takes in no more: those drawing on it, and on every network its capacitors
         * give into, however many clusters along.
         */
        private fun refusedBy(network: Network): Set<BlockPos> {
            val start = networkOf.getValue(network.conduits.first())
            return refusals.getOrPut(start) {
                val reached = mutableSetOf(start)
                val waiting = ArrayDeque(listOf(start))
                while (waiting.isNotEmpty()) {
                    val charging = clustersAt(networks[waiting.removeFirst()], CapacitorBlock::chargeFace).toSet()
                    fun isGivenIntoByOneOf(next: Int) = clustersAt(networks[next], CapacitorBlock::dischargeFace).any { it in charging }
                    for (next in networks.indices.filter(::isGivenIntoByOneOf)) if (reached.add(next)) waiting += next
                }
                reached.flatMap { at -> networks[at].endpoints.filter { drawsOn(level, networks[at], it) }.map { it.pos } }.toSet()
            }
        }

        fun inputsOf(cluster: List<BlockPos>): LightSolve.ClusterIn = LightSolve.ClusterIn(
            stored = cluster.sumOf { (level.getBlockEntity(it) as? CapacitorBlockEntity)?.stored ?: 0 },
            capacity = cluster.size * CapacitorBlock.CAPACITY,
        )

        /** Whichever endpoint putting light into [network] comes first by position: a collector, a lit receiver, or a capacitor that gave. */
        fun drawerOf(network: Network, out: LightSolve.NetworkOut): BlockPos? {
            val putting = network.endpoints.filter { endpoint ->
                val isAGivingCapacitor = isACapacitor(endpoint.pos) &&
                    endpoint.face == CapacitorBlock.dischargeFace(level.getBlockState(endpoint.pos)) &&
                    (clusterOf[endpoint.pos]?.let { out.givenBy.containsKey(it) } == true)
                isAGivingCapacitor || lightPutIn(level, endpoint, refusedBy(network)) != null
            }
            return putting.minByOrNull { it.pos.asLong() }?.pos
        }

        private fun isACapacitor(pos: BlockPos): Boolean = level.getBlockState(pos).block is CapacitorBlock
    }

    private fun networkFrom(level: ServerLevel, start: BlockPos): Network {
        val conduits = mutableSetOf(start)
        val endpoints = mutableSetOf<Endpoint>()
        val waiting = ArrayDeque(listOf(start))
        while (waiting.isNotEmpty() && conduits.size < MOST_CONDUITS) {
            val at = waiting.removeFirst()
            val state = level.getBlockState(at)
            for (direction in Direction.entries) {
                val next = at.relative(direction)
                if (next in conduits || !level.isLoaded(next)) continue
                val nextState = level.getBlockState(next)
                when {
                    !OpticalConduitBlock.joins(state, direction, nextState) -> {}
                    nextState.block is OpticalConduitBlock && !OpticalConduitBlock.carriesLight(nextState) -> {}
                    nextState.block is OpticalConduitBlock -> {
                        conduits += next
                        waiting += next
                    }
                    else -> endpoints += Endpoint(next, direction.opposite)
                }
            }
        }
        return Network(conduits, endpoints)
    }

    /**
     * The light [endpoint] puts in: a collector's, a lit receiver's share, or what an emitter fed on at its front last
     * tick, leaving out light any of [refusing] has focused.
     */
    private fun lightPutIn(level: ServerLevel, endpoint: Endpoint, refusing: Set<BlockPos>): Light? = when (val entity = level.getBlockEntity(endpoint.pos)) {
        is SunlightCollectorBlockEntity -> entity.gathered(level)
        is BeamReceiverBlockEntity -> entity.lightPutIntoEach(level, refusing)
        is AstriteEmitterBlockEntity -> entity.fedOn?.takeIf { feedsOn(level, endpoint) && !it.wasFocusedByAnyOf(refusing) }
        else -> null
    }

    private fun takesLightOut(level: ServerLevel, network: Network, endpoint: Endpoint): Boolean = when (val entity = level.getBlockEntity(endpoint.pos)) {
        is AstriteEmitterBlockEntity -> drawsOn(level, network, endpoint)
        is DispersionLensBlockEntity -> true
        is BeamReceiverBlockEntity -> entity.beamLight(level) == null
        else -> false
    }
}
