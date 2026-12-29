package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Held
import co.voik.agesandtheart.locomotion.track.HeldBeyond
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.locomotion.track.RouteRider
import co.voik.agesandtheart.locomotion.track.Routes
import co.voik.agesandtheart.locomotion.track.Setting
import co.voik.agesandtheart.locomotion.track.Steering
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.serialization.JsonOps
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction

/** One-way track: a car's routes never run a one-way span against its way. */
class OneWayCheck : FunSpec({

    val west = BlockPos(0, 64, 0)
    val middle = BlockPos(6, 64, 0)
    val east = BlockPos(12, 64, 0)
    val gauge = Gauge.STANDARD
    val line = listOf(west to middle, middle to east).fold(TrackNetwork(setOf(west, middle, east), emptyList())) { network, (from, to) ->
        (network.linked(from, to, gauge) as TrackNetwork.Result.Done).value
    }
    fun spanBetween(network: TrackNetwork, one: BlockPos, other: BlockPos) = network.links.first { it.touches(one) && it.touches(other) }
    val held = Held(Mounting(gauge, Direction.DOWN))
    val rider = object : RouteRider {
        override fun heldAcross(from: Track, held: Held, facesTheWayItGoes: Boolean, reached: Track, gauge: Gauge): HeldBeyond? = null
        override fun fitsOnADeck(held: Held, reach: Double): Boolean = true
    }
    fun headingEast(network: TrackNetwork) =
        Setting(west, spanBetween(network, west, middle).endAt(middle), held, facesTheWayItGoes = true, distance = 3.0)
    fun reachesTheEastEnd(network: TrackNetwork) = Routes.shortest(network, listOf(headingEast(network)), rider) { it == east } != null

    test("a span one-way against the car's way is never routed along, and one with it is") {
        check(reachesTheEastEnd(line)) { "either way" }
        val against = line.withOneWay(spanBetween(line, middle, east), toward = middle)
        check(!reachesTheEastEnd(against)) { "routed against a one-way span" }
        check(east !in Routes.reachable(against, listOf(headingEast(against)), rider)) { "reached against a one-way span" }
        val onward = Routes.onward(against, headingEast(against), Steering.STRAIGHT, rider) { false }
        check(onward.last().chain.anchors.last() == middle) { "going on stops short of it: $onward" }
        val with = line.withOneWay(spanBetween(line, middle, east), toward = east)
        check(reachesTheEastEnd(with)) { "a span one-way the car's way is routed along" }
    }

    test("a car standing on a one-way span facing against its way goes nowhere along it") {
        val against = line.withOneWay(spanBetween(line, west, middle), toward = west)
        check(Routes.onward(against, headingEast(against), Steering.STRAIGHT, rider) { false }.isEmpty())
        check(!reachesTheEastEnd(against))
    }

    test("track that bends is closed to a car that takes no bends, and straight track, even climbing, is not") {
        val stiff = object : RouteRider by rider {
            override fun takesBends(held: Held): Boolean = false
        }
        fun laidTo(end: BlockPos): TrackNetwork = listOf(west to middle, middle to end).fold(TrackNetwork(setOf(west, middle, end), emptyList())) { network, (from, to) ->
            (network.linked(from, to, gauge) as TrackNetwork.Result.Done).value
        }
        fun reaches(end: BlockPos, network: TrackNetwork, rider: RouteRider) = end in Routes.reachable(network, listOf(headingEast(network)), rider)
        check(reaches(east, line, stiff)) { "straight track is closed" }
        val aside = BlockPos(14, 64, 8)
        val bent = laidTo(aside)
        check(reaches(aside, bent, rider) && !reaches(aside, bent, stiff)) { "a bend is open" }
        val top = BlockPos(0, 76, 0)
        val shaft = (TrackNetwork(setOf(west, top), emptyList()).linked(west, top, gauge) as TrackNetwork.Result.Done).value
        check(!shaft.spanTrackOf(shaft.links.single()).bends) { "a lift's track bends" }
    }

    test("one-way spans are saved, and let go of with their span") {
        val oneWay = line.withOneWay(spanBetween(line, middle, east), toward = east)
        val saved = TrackNetwork.CODEC.encodeStart(JsonOps.INSTANCE, oneWay).getOrThrow()
        val loaded = TrackNetwork.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow()
        check(loaded.oneWayTowardOf(spanBetween(loaded, middle, east)) == east)
        check(loaded.anchors == oneWay.anchors && loaded.links.size == oneWay.links.size)
        val unlinked = oneWay.withoutAnchor(east)
        check(unlinked.oneWays.isEmpty()) { "kept past its span: ${unlinked.oneWays}" }
    }
})
