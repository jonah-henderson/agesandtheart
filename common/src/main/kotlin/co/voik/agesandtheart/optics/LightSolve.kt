package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeColour
import kotlin.math.min

/**
 * One tick of light across networks of conduits joined by capacitor clusters (design §7.4), as a pure function of what
 * is put in, what takes out and what each cluster holds.
 *
 * Each network serves its outputs from its ordinary supply first, up to [Light.FULL] each; what is left charges the
 * capacitors on it, or with none goes to the outputs too. Each cluster then fills the gaps its discharge faces reach, real
 * outputs first and other clusters' charge faces after, from what reached its charge faces this tick and then from its
 * store. A cluster never fills a charge face of one that can lead back to it, so no light is made from nothing.
 *
 * Light stations take [A_STATION_TAKES] each, after every output and before any capacitor charges. Where a network's own
 * light falls short of a full one, a cluster that gives its stations theirs keeps the whole network lit at a full light,
 * for that little and no more. They take nothing from an output: one that has only just enough would be lost for it.
 */
internal object LightSolve {

    /** What one light station takes a tick: a full capacitor keeps ten of them lit for ten minutes. */
    const val A_STATION_TAKES = 1

    /**
     * One network: the light put into it by collectors and beam-lit receivers, how many outputs take from it, the cluster
     * of each capacitor face joined to it, and how many light stations stand on it.
     */
    data class NetworkIn(
        val ordinary: List<Light>,
        val outputs: Int,
        val chargeFaces: List<Int> = emptyList(),
        val dischargeFaces: List<Int> = emptyList(),
        val stations: Int = 0,
    )

    data class ClusterIn(val stored: Int, val capacity: Int)

    /** What a network carries this tick: what each of its outputs takes, and all the light in it, for drawing and riding. */
    data class NetworkOut(val toEachOutput: Light?, val carried: Light?)

    data class Solution(val networks: List<NetworkOut>, val stored: List<Int>)

    fun solve(networks: List<NetworkIn>, clusters: List<ClusterIn>): Solution {
        val arriving = IntArray(clusters.size)
        val ordinary = networks.map { Light.together(it.ordinary) }
        val toOutputs = IntArray(networks.size)
        val gap = IntArray(networks.size)
        val stationsGap = IntArray(networks.size)
        for ((at, network) in networks.withIndex()) {
            val supply = ordinary[at]?.intensity ?: 0
            val demand = Light.FULL * network.outputs
            val served = min(supply, demand)
            val stationsTake = network.stations * A_STATION_TAKES
            val takenFromItsOwn = if (supply >= Light.FULL) min(supply - served, stationsTake) else 0
            stationsGap[at] = stationsTake - takenFromItsOwn
            val surplus = supply - served - takenFromItsOwn
            val chargesCapacitors = surplus > 0 && network.chargeFaces.isNotEmpty()
            if (chargesCapacitors) {
                for ((cluster, share) in network.chargeFaces.zip(evenly(surplus, network.chargeFaces.size))) arriving[cluster] += share
            }
            toOutputs[at] = if (chargesCapacitors) served else supply
            gap[at] = demand - served
        }

        val filled = Array(networks.size) { IntArray(clusters.size) }
        val takenByStations = Array(networks.size) { IntArray(clusters.size) }
        val chained = Array(networks.size) { IntArray(clusters.size) }
        val stored = IntArray(clusters.size) { clusters[it].stored }
        val components = ClusterLoops.of(feedsOf(networks, clusters.size))
        val componentOf = IntArray(clusters.size).also { into -> components.forEachIndexed { at, members -> members.forEach { into[it] = at } } }
        // Upstream first, so a cluster has everything chained into it before it gives.
        for (component in components.asReversed()) {
            for (cluster in component) {
                var available = arriving[cluster] + stored[cluster]
                val faces = dischargeFacesOf(networks, cluster)
                val reached = faces.keys.sorted()

                val fills = shared(available, reached.map { network -> min(gap[network], Light.FULL * faces.getValue(network)) })
                for ((at, network) in reached.withIndex()) {
                    gap[network] -= fills[at]
                    filled[network][cluster] += fills[at]
                    available -= fills[at]
                }

                val faceRoom = reached.mapIndexed { at, network -> Light.FULL * faces.getValue(network) - fills[at] }
                val stationsFills = shared(available, reached.mapIndexed { at, network -> min(stationsGap[network], faceRoom[at]) })
                for ((at, network) in reached.withIndex()) {
                    stationsGap[network] -= stationsFills[at]
                    takenByStations[network][cluster] += stationsFills[at]
                    available -= stationsFills[at]
                }

                val given = fills.zip(stationsFills, Int::plus)
                val asks = chainAsks(networks, clusters, cluster, reached, faces, given, componentOf, arriving, stored)
                val gives = shared(available, asks.map { it.amount })
                for ((ask, offered) in asks.zip(gives)) {
                    val room = clusters[ask.into].capacity - stored[ask.into] - arriving[ask.into]
                    val taken = min(offered, room.coerceAtLeast(0))
                    arriving[ask.into] += taken
                    chained[ask.network][cluster] += taken
                    available -= taken
                }

                val gave = networks.indices.sumOf { filled[it][cluster] + takenByStations[it][cluster] + chained[it][cluster] }
                stored[cluster] = (stored[cluster] + arriving[cluster] - gave).coerceIn(0, clusters[cluster].capacity)
            }
        }

        val out = networks.indices.map { at ->
            val fromCapacitors = filled[at].sum()
            val toStations = takenByStations[at].sum()
            val inTheNetwork = fromCapacitors + toStations + chained[at].sum()
            val mixed = Light.together(listOfNotNull(ordinary[at], Light(inTheNetwork, RimeColour.WHITE).takeIf { inTheNetwork > 0 }))
            val isKeptLitForStations = toStations > 0 && stationsGap[at] == 0
            val carried = if (isKeptLitForStations) mixed?.copy(intensity = maxOf(mixed.intensity, Light.FULL)) else mixed
            val toEach = if (networks[at].outputs == 0 || mixed == null) null
            else mixed.copy(intensity = (toOutputs[at] + fromCapacitors) / networks[at].outputs)
            NetworkOut(toEach, carried)
        }
        return Solution(out, stored.toList())
    }

    /** A charge face of another cluster that a cluster may fill: how much it asks, on which network, and whose it is. */
    private data class ChainAsk(val network: Int, val into: Int, val amount: Int)

    /**
     * What the charge faces of clusters downstream of [cluster] ask on each network it reaches: up to [Light.FULL] a face
     * while that cluster has room, and no more on a network than [cluster]'s faces there have left after its fills.
     */
    private fun chainAsks(
        networks: List<NetworkIn>,
        clusters: List<ClusterIn>,
        cluster: Int,
        reached: List<Int>,
        faces: Map<Int, Int>,
        fills: List<Int>,
        componentOf: IntArray,
        arriving: IntArray,
        stored: IntArray,
    ): List<ChainAsk> = reached.withIndex().flatMap { (at, network) ->
        fun leadsBack(other: Int) = componentOf[other] == componentOf[cluster]
        val downstream = networks[network].chargeFaces.filterNot(::leadsBack).groupingBy { it }.eachCount()
        val asks = downstream.map { (into, count) ->
            val room = (clusters[into].capacity - stored[into] - arriving[into]).coerceAtLeast(0)
            ChainAsk(network, into, min(Light.FULL * count, room))
        }
        val faceRoom = Light.FULL * faces.getValue(network) - fills[at]
        asks.zip(shared(faceRoom, asks.map { it.amount })) { ask, allowed -> ask.copy(amount = allowed) }
    }

    /** Which clusters each cluster's discharge faces reach the charge faces of. */
    private fun feedsOf(networks: List<NetworkIn>, clusters: Int): List<Set<Int>> {
        val feeds = List(clusters) { mutableSetOf<Int>() }
        for (network in networks) for (from in network.dischargeFaces) feeds[from] += network.chargeFaces
        return feeds
    }

    private fun dischargeFacesOf(networks: List<NetworkIn>, cluster: Int): Map<Int, Int> =
        networks.withIndex().associate { (at, network) -> at to network.dischargeFaces.count { it == cluster } }.filterValues { it > 0 }

    /** [amount] split [ways] ways, the remainder going one each to the first. */
    fun evenly(amount: Int, ways: Int): List<Int> = List(ways) { at -> amount / ways + if (at < amount % ways) 1 else 0 }

    /**
     * [amount] shared among [asks] as evenly as it goes, none given more than it asks, so what one does not need goes to
     * the rest; all of each ask where there is enough.
     */
    fun shared(amount: Int, asks: List<Int>): List<Int> {
        val given = IntArray(asks.size)
        var left = amount.coerceAtLeast(0)
        while (left > 0) {
            val open = asks.indices.filter { given[it] < asks[it] }
            if (open.isEmpty()) break
            val shares = evenly(left, open.size)
            for ((index, share) in open.zip(shares)) {
                val taken = min(share, asks[index] - given[index])
                given[index] += taken
                left -= taken
            }
            if (shares.all { it == 0 }) break
        }
        return given.toList()
    }
}

/**
 * The clusters that lead back to one another by discharge faces and charge faces, found by Tarjan's strongly connected
 * components: each component is a set of clusters every one of which can reach the rest, and a cluster that leads back
 * to none is a component alone. Components come out downstream first.
 */
internal object ClusterLoops {
    fun of(feeds: List<Set<Int>>): List<List<Int>> {
        val order = IntArray(feeds.size) { UNSEEN }
        val lowest = IntArray(feeds.size)
        val onStack = BooleanArray(feeds.size)
        val stack = ArrayDeque<Int>()
        val components = mutableListOf<List<Int>>()
        var counter = 0

        fun visit(cluster: Int) {
            order[cluster] = counter
            lowest[cluster] = counter
            counter++
            stack.addLast(cluster)
            onStack[cluster] = true
            for (next in feeds[cluster]) {
                if (order[next] == UNSEEN) {
                    visit(next)
                    lowest[cluster] = min(lowest[cluster], lowest[next])
                } else if (onStack[next]) {
                    lowest[cluster] = min(lowest[cluster], order[next])
                }
            }
            if (lowest[cluster] != order[cluster]) return
            val component = mutableListOf<Int>()
            while (true) {
                val member = stack.removeLast()
                onStack[member] = false
                component += member
                if (member == cluster) break
            }
            components += component.sorted()
        }

        for (cluster in feeds.indices) if (order[cluster] == UNSEEN) visit(cluster)
        return components
    }

    private const val UNSEEN = -1
}
