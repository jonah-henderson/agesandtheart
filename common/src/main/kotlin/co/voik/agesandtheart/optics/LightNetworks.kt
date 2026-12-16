package co.voik.agesandtheart.optics

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.BlockGetter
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
    /**
     * The blocks networks are laid through: a level's, or those of something carried through one. [place] is whichever it
     * is, which what was settled in it is kept by.
     */
    interface LitBlocks {
        val place: Any
        val blocks: BlockGetter
        val now: Long

        /** Whether what stands at [pos] can be told, and whether it ticks, as only what does can be seen to carry light. */
        fun isKnown(pos: BlockPos): Boolean
        fun isTicking(pos: BlockPos): Boolean

        /** What the capacitor at [capacitor] holds, and giving it its [share] of what its cluster was left with. */
        fun storedIn(capacitor: BlockPos): Int
        fun store(capacitor: BlockPos, share: Int)

        /** The light what stands at [endpoint] puts into a network, leaving out light any of [refusing] has focused. */
        fun lightPutIn(endpoint: Endpoint, refusing: Set<BlockPos>): Light?

        /** Whether the receiver at [receiver] takes light out of its networks, as one no beam is reaching does. */
        fun receiverTakesLight(receiver: BlockPos): Boolean
    }

    /** [level]'s own blocks, as they are remembered where they are not loaded ([OpticsMap]). */
    private class InALevel(private val level: ServerLevel) : LitBlocks {
        override val place: Any get() = level
        private val view = OpticsView(level, OpticsMap.of(level))
        private val light = LevelLight.of(level)
        override val blocks: BlockGetter get() = view
        override val now: Long get() = level.gameTime
        override fun isKnown(pos: BlockPos): Boolean = view.isKnown(pos)
        override fun isTicking(pos: BlockPos): Boolean = light.isTicking(level, pos)
        override fun storedIn(capacitor: BlockPos): Int = view.storedIn(capacitor)
        override fun store(capacitor: BlockPos, share: Int) = view.store(capacitor, share)

        /** A collector's light, a lit receiver's share, or what an emitter fed on at its front last tick. */
        override fun lightPutIn(endpoint: Endpoint, refusing: Set<BlockPos>): Light? {
            val pos = endpoint.pos
            val state = view.getBlockState(pos)
            return when (state.block) {
                is SunlightCollectorBlock -> gatheredAt(pos)
                is BeamReceiverBlock -> light.arrivingAt(level, pos, refusing)?.let { BeamReceiverBlock.putIntoEach(view, pos, state, it) }
                is AstriteEmitterBlock ->
                    light.fedBy(level, pos)?.takeIf { feedsOn(this, endpoint) && !it.wasFocusedByAnyOf(refusing) }
                else -> null
            }
        }

        private fun gatheredAt(collector: BlockPos): Light? =
            if (isTicking(collector)) (view.getBlockEntity(collector) as? SunlightCollectorBlockEntity)?.gathered(level)
            else view.opticAt(collector)?.let { GatheredSunlight.remembered(level, it) }

        override fun receiverTakesLight(receiver: BlockPos): Boolean = light.arrivingAt(level, receiver) == null
    }

    /** Past this many conduits a network is not followed further. */
    private const val MOST_CONDUITS = 4096

    /** Past this many networks joined through capacitors, none more is followed. */
    private const val MOST_NETWORKS_JOINED = 64

    /** One network: its conduits, and the blocks it joins with the face it joins each at. */
    data class Network(val conduits: Set<BlockPos>, val endpoints: Set<Endpoint>)

    data class Endpoint(val pos: BlockPos, val face: Direction)

    /** What a network carries this tick, and which endpoint draws it. */
    private class Settled(val network: Network, val toEachOutput: Light?, val carried: Light?, val drawnBy: BlockPos?)

    /** Everything settled in one [LitBlocks.place] this tick. */
    private class Tick(val gameTime: Long) {
        val networks = HashMap<BlockPos, Settled>()
        val clustered = HashSet<BlockPos>()
    }

    /**
     * The tick each place last settled, kept between askers within a tick and dropped with the place. Read and written on
     * the server thread only.
     */
    private val ticks = WeakHashMap<Any, Tick>()

    /**
     * The light reaching the output at [output] from the networks it draws on: the one on its joining side, or every one
     * joined to an emitter's sides but its front or a receiver's but its receiving face, leaving out any it feeds itself.
     */
    fun lightFor(level: ServerLevel, output: BlockPos): Light? = lightFor(InALevel(level), output)

    /** The same where the output stands among blocks [on] that may not be a level's. */
    fun lightFor(on: LitBlocks, output: BlockPos): Light? {
        val state = on.blocks.getBlockState(output)
        val sides = when (state.block) {
            is AstriteEmitterBlock -> AstriteEmitterBlock.drawingSides(state)
            is BeamReceiverBlock -> BeamReceiverBlock.conduitSides(state)
            else -> listOfNotNull(OpticalConduitBlock.joiningSide(state))
        }
        val drawnOn = sides.mapNotNull { settledAt(on, output.relative(it)) }.distinct()
            .filterNot { feedsItself(on, it.network, output) }
        return Light.together(drawnOn.mapNotNull { it.toEachOutput })
    }

    /** The network of the conduit at [conduit], or null where none carries light there. */
    fun networkAt(level: ServerLevel, conduit: BlockPos): Network? = settledAt(InALevel(level), conduit)?.network

    /** All the light the network of the conduit at [conduit] carries, or null where it carries none. */
    fun carriedIn(level: ServerLevel, conduit: BlockPos): Light? = settledAt(InALevel(level), conduit)?.carried

    /**
     * What the networks joined to [endpoint] carry, of those it is the one to draw ([Joined.drawerOf]), so each lit network
     * is drawn once; null where there are none. Where it draws several, they are drawn together in the brightest one's
     * light, but for an emitter, whose front is often another colour and is drawn alone. Only their conduits that are
     * loaded are told.
     */
    fun carriedFrom(level: ServerLevel, endpoint: BlockPos): CarriedLight? {
        val on = InALevel(level)
        val state = on.blocks.getBlockState(endpoint)
        val sides = when (state.block) {
            is AstriteEmitterBlock -> listOf(state.getValue(AstriteEmitterBlock.FACING)) + AstriteEmitterBlock.drawingSides(state)
            else -> OpticalConduitBlock.joiningSides(state).toList()
        }
        val drawnByIt = sides.mapNotNull { settledAt(on, endpoint.relative(it)) }.distinct()
            .filter { it.drawnBy == endpoint && it.carried != null }
        val isAnEmitter = state.block is AstriteEmitterBlock
        val drawn = if (isAnEmitter) drawnByIt.take(1) else drawnByIt
        val brightest = drawn.mapNotNull { it.carried }.maxByOrNull { it.intensity } ?: return null
        val conduits = drawn.flatMap { it.network.conduits }.filter(level::isLoaded).toSet()
        return CarriedLight(conduits, ARGB.opaque(brightest.colour.tint), BeamSegment.strengthOf(brightest))
    }

    /** Whether [endpoint] is an emitter's front, where it feeds a conduit. */
    private fun feedsOn(on: LitBlocks, endpoint: Endpoint): Boolean {
        val state = on.blocks.getBlockState(endpoint.pos)
        return state.block is AstriteEmitterBlock && endpoint.face == state.getValue(AstriteEmitterBlock.FACING)
    }

    /** Whether the emitter at [emitter] feeds [network] at its front, so takes none of that network's light. */
    private fun feedsItself(on: LitBlocks, network: Network, emitter: BlockPos): Boolean =
        network.endpoints.any { it.pos == emitter && feedsOn(on, it) }

    /** Whether [endpoint] is a side of an emitter drawing on [network], one it does not feed itself. */
    private fun drawsOn(on: LitBlocks, network: Network, endpoint: Endpoint): Boolean {
        val isAnEmittersConduitSide = on.blocks.getBlockState(endpoint.pos).block is AstriteEmitterBlock && !feedsOn(on, endpoint)
        return isAnEmittersConduitSide && !feedsItself(on, network, endpoint.pos)
    }

    /** Settles the capacitor cluster at [capacitor] this tick, with every network joined to it, if nothing has yet. */
    fun settleAround(level: ServerLevel, capacitor: BlockPos) {
        val on = InALevel(level)
        val tick = tickOf(on)
        if (capacitor !in tick.clustered) settle(on, tick, startConduit = null, startCapacitor = capacitor)
    }

    private fun tickOf(on: LitBlocks): Tick {
        val last = ticks[on.place]
        if (last != null && last.gameTime == on.now) return last
        return Tick(on.now).also { ticks[on.place] = it }
    }

    private fun settledAt(on: LitBlocks, conduit: BlockPos): Settled? {
        if (!OpticalConduitBlock.carriesLight(on.blocks.getBlockState(conduit))) return null
        val tick = tickOf(on)
        tick.networks[conduit]?.let { return it }
        settle(on, tick, startConduit = conduit, startCapacitor = null)
        return tick.networks[conduit]
    }

    /** Finds every network and cluster joined to where it starts, solves them together, and keeps what was found. */
    private fun settle(on: LitBlocks, tick: Tick, startConduit: BlockPos?, startCapacitor: BlockPos?) {
        val joined = Joined(on)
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
                on.store(capacitor, share)
                tick.clustered += capacitor
            }
        }
    }

    /** The networks and capacitor clusters joined to one another, as they are followed out from a start. */
    private class Joined(private val on: LitBlocks) {
        val networks = mutableListOf<Network>()
        val clusters = mutableListOf<List<BlockPos>>()
        private val networkOf = HashMap<BlockPos, Int>()
        private val clusterOf = HashMap<BlockPos, Int>()
        private val waitingNetworks = ArrayDeque<Network>()
        private val waitingClusters = ArrayDeque<List<BlockPos>>()

        fun addNetwork(start: BlockPos) {
            val isNew = start !in networkOf && OpticalConduitBlock.carriesLight(on.blocks.getBlockState(start))
            if (!isNew || networks.size >= MOST_NETWORKS_JOINED) return
            val network = networkFrom(on, start)
            for (conduit in network.conduits) networkOf[conduit] = networks.size
            networks += network
            waitingNetworks += network
        }

        fun addCluster(capacitor: BlockPos) {
            if (capacitor in clusterOf) return
            val cluster = CapacitorBlock.clusterAt(on.blocks, capacitor)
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
                        val state = on.blocks.getBlockState(capacitor)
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
                ordinary = others.mapNotNull { on.lightPutIn(it, refusing) },
                outputs = others.filter { takesLightOut(on, network, it) }.map { it.pos }.distinct().size,
                chargeFaces = clustersAt(network, CapacitorBlock::chargeFace),
                dischargeFaces = clustersAt(network, CapacitorBlock::dischargeFace),
            )
        }

        /** The clusters of the capacitors joined to [network] at their [face]. */
        private fun clustersAt(network: Network, face: (BlockState) -> Direction): List<Int> = network.endpoints
            .filter { isACapacitor(it.pos) && it.face == face(on.blocks.getBlockState(it.pos)) }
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
                reached.flatMap { at -> networks[at].endpoints.filter { drawsOn(on, networks[at], it) }.map { it.pos } }.toSet()
            }
        }

        fun inputsOf(cluster: List<BlockPos>): LightSolve.ClusterIn = LightSolve.ClusterIn(
            stored = cluster.sumOf(on::storedIn),
            capacity = cluster.size * CapacitorBlock.CAPACITY,
        )

        /**
         * The endpoint that draws the light [network] carries, the first by position of those that tick: one putting light
         * into it, a collector, a lit receiver, an emitter or a capacitor that gave, or where none of those ticks, as the
         * light comes from further than anything is loaded, any other that can.
         */
        fun drawerOf(network: Network, out: LightSolve.NetworkOut): BlockPos? {
            val ticking = network.endpoints.filter { on.isTicking(it.pos) }
            val putting = ticking.filter { endpoint ->
                val isAGivingCapacitor = isACapacitor(endpoint.pos) &&
                    endpoint.face == CapacitorBlock.dischargeFace(on.blocks.getBlockState(endpoint.pos)) &&
                    (clusterOf[endpoint.pos]?.let { out.givenBy.containsKey(it) } == true)
                isAGivingCapacitor || on.lightPutIn(endpoint, refusedBy(network)) != null
            }
            val drawing = putting.ifEmpty { ticking.filter { on.blocks.getBlockState(it.pos).block !is DispersionLensBlock } }
            return drawing.minByOrNull { it.pos.asLong() }?.pos
        }

        private fun isACapacitor(pos: BlockPos): Boolean = on.blocks.getBlockState(pos).block is CapacitorBlock
    }

    private fun networkFrom(on: LitBlocks, start: BlockPos): Network {
        val conduits = mutableSetOf(start)
        val endpoints = mutableSetOf<Endpoint>()
        val waiting = ArrayDeque(listOf(start))
        while (waiting.isNotEmpty() && conduits.size < MOST_CONDUITS) {
            val at = waiting.removeFirst()
            val state = on.blocks.getBlockState(at)
            for (direction in Direction.entries) {
                val next = at.relative(direction)
                if (next in conduits || !on.isKnown(next)) continue
                val nextState = on.blocks.getBlockState(next)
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

    private fun takesLightOut(on: LitBlocks, network: Network, endpoint: Endpoint): Boolean =
        when (on.blocks.getBlockState(endpoint.pos).block) {
            is AstriteEmitterBlock -> drawsOn(on, network, endpoint)
            is DispersionLensBlock -> true
            is BeamReceiverBlock -> on.receiverTakesLight(endpoint.pos)
            else -> false
        }
}
