package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.optics.LightSolve.ClusterIn
import co.voik.agesandtheart.optics.LightSolve.NetworkIn
import io.kotest.core.spec.style.FunSpec

/**
 * A tick of light across networks and capacitor clusters ([LightSolve]): sharing as it always was without capacitors,
 * surplus charging them, light passed through by day and given from store by night, clusters sharing out a short store,
 * chains filling the next cluster, and loops never feeding themselves.
 */
class LightSolveCheck : FunSpec({

    fun sunlight(times: Int = 1) = List(times) { Light.SUNLIGHT }

    val empty = ClusterIn(stored = 0, capacity = CapacitorBlock.CAPACITY)
    val full = ClusterIn(stored = CapacitorBlock.CAPACITY, capacity = CapacitorBlock.CAPACITY)

    test("without capacitors a network shares all its light evenly between its outputs, as it always did") {
        val shared = LightSolve.solve(listOf(NetworkIn(sunlight(), outputs = 2)), emptyList())
        check(shared.networks.single().toEachOutput?.intensity == Light.FULL / 2) { "one light was not halved between two outputs" }
        val strong = LightSolve.solve(listOf(NetworkIn(sunlight(5), outputs = 1)), emptyList())
        check(strong.networks.single().toEachOutput?.intensity == Light.FULL * 5) { "five lights into one output did not all reach it" }
    }

    test("five lights fill a capacitor in twelve seconds, and one in a minute") {
        var cluster = empty
        var ticks = 0
        while (cluster.stored < cluster.capacity) {
            val solution = LightSolve.solve(listOf(NetworkIn(sunlight(5), outputs = 0, chargeFaces = listOf(0))), listOf(cluster))
            cluster = cluster.copy(stored = solution.stored.single())
            ticks++
        }
        check(ticks == TWELVE_SECONDS) { "five lights filled a capacitor in $ticks ticks" }
        val one = LightSolve.solve(listOf(NetworkIn(sunlight(), outputs = 0, chargeFaces = listOf(0))), listOf(empty))
        check(one.stored.single() * ONE_MINUTE == CapacitorBlock.CAPACITY) { "one light did not fill a sixtieth of a minute's store a tick" }
    }

    test("by day a capacitor passes its light straight through, and stores nothing it gives") {
        val day = LightSolve.solve(
            listOf(NetworkIn(sunlight(), outputs = 0, chargeFaces = listOf(0)), NetworkIn(emptyList(), outputs = 1, dischargeFaces = listOf(0))),
            listOf(empty),
        )
        check(day.networks[1].toEachOutput?.intensity == Light.FULL) { "the output past the capacitor was not given a full light" }
        check(day.networks[1].toEachOutput?.colour == RimeColour.WHITE) { "light from a capacitor was not white" }
        check(day.stored.single() == 0) { "a capacitor passing all its light through stored some" }
    }

    test("fed twice what it gives, a capacitor supplies a full light and fills at a full light") {
        val solution = LightSolve.solve(
            listOf(NetworkIn(sunlight(2), outputs = 0, chargeFaces = listOf(0)), NetworkIn(emptyList(), outputs = 1, dischargeFaces = listOf(0))),
            listOf(empty),
        )
        check(solution.networks[1].toEachOutput?.intensity == Light.FULL) { "the output was not given a full light" }
        check(solution.stored.single() == Light.FULL) { "the capacitor did not keep the light it did not give" }
    }

    test("with nothing to feed, or its output blocked, a capacitor fills from all its light") {
        val solution = LightSolve.solve(listOf(NetworkIn(sunlight(), outputs = 0, chargeFaces = listOf(0))), listOf(empty))
        check(solution.stored.single() == Light.FULL) { "a capacitor with no output did not keep its light" }
    }

    test("by night a capacitor gives a full light from its store until it is empty") {
        val night = LightSolve.solve(listOf(NetworkIn(emptyList(), outputs = 1, dischargeFaces = listOf(0))), listOf(full))
        check(night.networks.single().toEachOutput?.intensity == Light.FULL) { "a full capacitor did not give a full light" }
        check(night.stored.single() == CapacitorBlock.CAPACITY - Light.FULL) { "giving a full light did not cost a full light" }
        val dry = LightSolve.solve(listOf(NetworkIn(emptyList(), outputs = 1, dischargeFaces = listOf(0))), listOf(empty))
        check(dry.networks.single().toEachOutput == null) { "an empty capacitor gave light" }
    }

    test("a capacitor only makes up what its network's own light leaves short") {
        val solution = LightSolve.solve(
            listOf(NetworkIn(sunlight(), outputs = 2, dischargeFaces = listOf(0))),
            listOf(full),
        )
        check(solution.networks.single().toEachOutput?.intensity == Light.FULL) { "two outputs sharing a light and a capacitor were not each lit" }
        check(solution.stored.single() == CapacitorBlock.CAPACITY - Light.FULL) { "the capacitor gave more than the gap" }
    }

    test("a cluster short of light shares it evenly between the networks it gives to") {
        val solution = LightSolve.solve(
            listOf(
                NetworkIn(emptyList(), outputs = 1, dischargeFaces = listOf(0)),
                NetworkIn(emptyList(), outputs = 1, dischargeFaces = listOf(0)),
            ),
            listOf(ClusterIn(stored = Light.FULL, capacity = 2 * CapacitorBlock.CAPACITY)),
        )
        check(solution.networks.all { it.toEachOutput?.intensity == Light.FULL / 2 }) { "a short store was not shared evenly between two networks" }
    }

    test("a cluster fills the next one's charge face, after its own outputs") {
        val solution = LightSolve.solve(
            listOf(NetworkIn(emptyList(), outputs = 0, chargeFaces = listOf(1), dischargeFaces = listOf(0))),
            listOf(full, empty),
        )
        check(solution.stored[1] == Light.FULL) { "a full cluster did not fill the next one's charge face" }
        check(solution.stored[0] == CapacitorBlock.CAPACITY - Light.FULL) { "the light chained on was not taken from the first cluster" }
    }

    test("clusters that lead back to one another never fill each other, so no light is made") {
        val solution = LightSolve.solve(
            listOf(
                NetworkIn(emptyList(), outputs = 0, chargeFaces = listOf(1), dischargeFaces = listOf(0)),
                NetworkIn(emptyList(), outputs = 0, chargeFaces = listOf(0), dischargeFaces = listOf(1)),
            ),
            listOf(full, ClusterIn(stored = Light.FULL, capacity = CapacitorBlock.CAPACITY)),
        )
        check(solution.stored == listOf(CapacitorBlock.CAPACITY, Light.FULL)) { "clusters in a loop moved light between them: ${solution.stored}" }
    }

    test("a cluster discharging into its own charge face gives nothing to itself") {
        val solution = LightSolve.solve(
            listOf(NetworkIn(emptyList(), outputs = 0, chargeFaces = listOf(0), dischargeFaces = listOf(0))),
            listOf(ClusterIn(stored = Light.FULL, capacity = CapacitorBlock.CAPACITY)),
        )
        check(solution.stored.single() == Light.FULL) { "a cluster fed itself" }
    }

    test("by night a capacitor keeps a line of light stations fully lit for the little they take") {
        val night = LightSolve.solve(listOf(NetworkIn(emptyList(), outputs = 0, dischargeFaces = listOf(0), stations = 3)), listOf(full))
        check(night.networks.single().carried?.intensity == Light.FULL) { "a line of stations on a full capacitor was not fully lit" }
        check(night.stored.single() == CapacitorBlock.CAPACITY - 3 * LightSolve.A_STATION_TAKES) { "three stations did not take what three do" }
        val short = ClusterIn(stored = 2 * LightSolve.A_STATION_TAKES, capacity = CapacitorBlock.CAPACITY)
        val dry = LightSolve.solve(listOf(NetworkIn(emptyList(), outputs = 0, dischargeFaces = listOf(0), stations = 3)), listOf(short))
        check(dry.networks.single().carried?.isStrongEnough != true) { "stations short of what they take were lit" }
    }

    test("stations take from what is left to charge with, and never from an output") {
        val charging = LightSolve.solve(listOf(NetworkIn(sunlight(), outputs = 0, chargeFaces = listOf(0), stations = 1)), listOf(empty))
        check(charging.stored.single() == Light.FULL - LightSolve.A_STATION_TAKES) { "a station took nothing from a line charging a capacitor" }
        val feeding = LightSolve.solve(listOf(NetworkIn(sunlight(), outputs = 1, stations = 1)), emptyList())
        check(feeding.networks.single().toEachOutput?.intensity == Light.FULL) { "a station took light from a laser" }
    }

    test("a line its own light only half lights is made up to a full light for its stations") {
        val dawn = LightSolve.solve(
            listOf(NetworkIn(listOf(Light(Light.FULL / 2, RimeColour.WHITE)), outputs = 0, dischargeFaces = listOf(0), stations = 1)),
            listOf(full),
        )
        check(dawn.networks.single().carried?.intensity == Light.FULL) { "a half-lit line of stations was not made up to a full light" }
        check(dawn.stored.single() == CapacitorBlock.CAPACITY - LightSolve.A_STATION_TAKES) { "making it up cost more than the station takes" }
    }
}) {
    private companion object {
        const val TWELVE_SECONDS = 240
        const val ONE_MINUTE = 1200
    }
}
