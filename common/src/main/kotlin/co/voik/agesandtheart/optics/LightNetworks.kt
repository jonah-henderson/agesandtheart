package co.voik.agesandtheart.optics

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.ARGB
import net.minecraft.world.level.block.state.BlockState
import java.util.WeakHashMap

/** The light a network of conduits carries: every conduit in it, and the colour of all the light put in. */
data class CarriedLight(val conduits: Set<BlockPos>, val colour: Int) {
    companion object {
        val CODEC: Codec<CarriedLight> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.listOf().xmap({ it.toSet() }, { it.toList() }).fieldOf("conduits").forGetter(CarriedLight::conduits),
                Codec.INT.fieldOf("colour").forGetter(CarriedLight::colour),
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
 * already, so light never comes back round to an emitter and adds to itself.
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

    /** The light reaching the output at [output] from the network on its one joining side. */
    fun lightFor(level: ServerLevel, output: BlockPos): Light? {
        val side = OpticalConduitBlock.joiningSide(level.getBlockState(output)) ?: return null
        return settledAt(level, output.relative(side))?.toEachOutput
    }

    /**
     * What the network joined to [endpoint] carries, where [endpoint] puts light into it and comes first by position of
     * every endpoint that does, so each lit network is drawn once; null otherwise. A capacitor is asked of the network at
     * its discharge face, and an emitter of the one at its front.
     */
    fun carriedFrom(level: ServerLevel, endpoint: BlockPos): CarriedLight? {
        val state = level.getBlockState(endpoint)
        val side = when (state.block) {
            is CapacitorBlock -> CapacitorBlock.dischargeFace(state)
            is AstriteEmitterBlock -> state.getValue(AstriteEmitterBlock.FACING)
            else -> OpticalConduitBlock.joiningSide(state) ?: return null
        }
        val settled = settledAt(level, endpoint.relative(side)) ?: return null
        if (settled.drawnBy != endpoint) return null
        val light = settled.carried ?: return null
        return CarriedLight(settled.network.conduits, ARGB.opaque(light.colour.tint))
    }

    /**
     * Whether an emitter puts light into the network the emitter at [emitter] takes light from, itself included, in
     * which case that emitter passes none of it on.
     */
    fun isFedByAnEmitter(level: ServerLevel, emitter: BlockPos): Boolean {
        val side = OpticalConduitBlock.joiningSide(level.getBlockState(emitter)) ?: return false
        val network = settledAt(level, emitter.relative(side))?.network ?: return false
        return network.endpoints.any { feedsOn(level, it) }
    }

    /** Whether [endpoint] is an emitter's front, where it feeds a conduit. */
    private fun feedsOn(level: ServerLevel, endpoint: Endpoint): Boolean {
        val state = level.getBlockState(endpoint.pos)
        return state.block is AstriteEmitterBlock && endpoint.face == state.getValue(AstriteEmitterBlock.FACING)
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
                outputs = others.count { takesLightOut(level, it) },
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
                reached.flatMap { emittersDrawingOn(networks[it]) }.toSet()
            }
        }

        /**
         * The emitters taking light from [network]: every one joined to it by its conduit side, but one feeding a conduit
         * while an emitter feeds [network] ([isFedByAnEmitter]).
         */
        private fun emittersDrawingOn(network: Network): List<BlockPos> {
            val anEmitterFeedsIt = network.endpoints.any { feedsOn(level, it) }
            fun draws(endpoint: Endpoint): Boolean {
                val state = level.getBlockState(endpoint.pos)
                val isAnEmittersConduitSide = state.block is AstriteEmitterBlock && !feedsOn(level, endpoint)
                val passesItsNetworkOn = !anEmitterFeedsIt || !AstriteEmitterBlock.feedsAConduit(level, endpoint.pos, state)
                return isAnEmittersConduitSide && passesItsNetworkOn
            }
            return network.endpoints.filter(::draws).map { it.pos }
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
     * The light [endpoint] puts in: a collector's, a lit receiver's, or what an emitter fed on at its front last tick,
     * leaving out light any of [refusing] has focused.
     */
    private fun lightPutIn(level: ServerLevel, endpoint: Endpoint, refusing: Set<BlockPos>): Light? = when (val entity = level.getBlockEntity(endpoint.pos)) {
        is SunlightCollectorBlockEntity -> entity.gathered(level)
        is BeamReceiverBlockEntity -> entity.beamLight(level, refusing)
        is AstriteEmitterBlockEntity -> entity.fedOn?.takeIf { feedsOn(level, endpoint) && !it.wasFocusedByAnyOf(refusing) }
        else -> null
    }

    private fun takesLightOut(level: ServerLevel, endpoint: Endpoint): Boolean = when (val entity = level.getBlockEntity(endpoint.pos)) {
        is AstriteEmitterBlockEntity -> !feedsOn(level, endpoint)
        is DispersionLensBlockEntity -> true
        is BeamReceiverBlockEntity -> entity.beamLight(level) == null
        else -> false
    }
}
