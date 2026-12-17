package co.voik.agesandtheart.server

import co.voik.agesandtheart.optics.ArmedBeams
import co.voik.agesandtheart.optics.CollectorMotion
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import kotlin.math.ceil

/**
 * Astrite's optics at noon (`optics/`): a collector's diffuse light focused by an emitter into a laser, taken only at a
 * receiver's receiving face, bounced over a wall, split and merged, light shared across a conduit network and carried
 * by one of its collectors, colours mixed in one, stripes keeping conduits apart and redstone blocking one, a capacitor
 * storing light and a cluster sharing its store, a receiver joining networks by any side but its receiving face and
 * sharing a beam between them, an emitter joining networks by any of its sides and taking a beam at any but its front, redstone putting an emitter out, a creature in a beam's way stopping it, white light burning a zombie out of the sky as daylight does, a laser brought back into its own network adding nothing, emitters
 * chained network to network and a ring of them carrying only what is given, a laser refracted by a rime crystal,
 * lasers armed by arc crystal hurting and burning, and a dispersion lens fed only at its back laying light, its glass
 * showing the colour it shines, mixing colours where two meet, and burning what it lights.
 */
@Tags(NEEDS_SERVER)
class BeamOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    fun inWorld(command: String) = server.run("execute in minecraft:overworld run $command")

    fun passes(test: String) = inWorld("execute $test").startsWith("Test passed")

    fun set(x: Int, z: Int, block: String) = inWorld("setblock $x $Y $z $block")

    fun setAt(x: Int, y: Int, z: Int, block: String) = inWorld("setblock $x $y $z $block")

    fun lit(x: Int, z: Int) = passes("if block $x $Y $z agesandtheart:astrite_receiver[powered=true]")

    fun shines(x: Int, z: Int) = passes("if data block $x $Y $z beam[0]")

    fun bench(x: Int) {
        inWorld("forceload add ${x - 2} ${Z - 10} ${x + 12} ${Z + 10}")
        val corners = listOf(x - 2, x + 12).flatMap { cornerX -> listOf(Z - 10, Z + 10).map { cornerX to it } }
        server.waitUntil("the bench's chunks loading") { corners.all { (cornerX, z) -> passes("if loaded $cornerX $Y $z") } }
        inWorld("time set noon")
        inWorld("weather clear")
    }

    /** A collector at [x] shining east into the back of an emitter, whose laser a reflector turns south to a receiver. */
    fun focusedBench(x: Int) {
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 7, Z, "agesandtheart:astrite_reflector[mirror=west_south]")
        set(x + 7, Z + 4, "agesandtheart:astrite_receiver")
    }

    test("a collector's light focused by an emitter lights a receiver past a reflector") {
        focusedBench(FOCUSED_X)
        server.sprint(SETTLING_TICKS)
        check(lit(FOCUSED_X + 7, Z + 4)) { "the receiver past the reflector was not lit" }
    }

    test("a collector stops giving light once anything stands where its dish would sweep, and gives it again only once unfolded") {
        val x = CROWDED_X
        focusedBench(x)
        server.sprint(SETTLING_TICKS)
        check(lit(x + 7, Z + 4)) { "the receiver was not lit before the collector was crowded" }
        setAt(x + 1, Y + 2, Z + 1, "minecraft:stone")
        server.sprint(ROOM_SETTLING_TICKS)
        check(!lit(x + 7, Z + 4)) { "a collector with stone where its dish would sweep still gave light" }
        setAt(x + 1, Y + 2, Z + 1, "minecraft:air")
        server.sprint(ROOM_SETTLING_TICKS)
        check(!lit(x + 7, Z + 4)) { "the collector gave light while its dish was still unfolding" }
        server.sprint(UNFOLDING_TICKS)
        check(lit(x + 7, Z + 4)) { "the collector gave no light once its dish had unfolded" }
    }

    test("a receiver takes a beam only at its receiving face") {
        focusedBench(FACED_X)
        set(FACED_X + 7, Z + 4, "agesandtheart:astrite_receiver[facing=east]")
        server.sprint(SETTLING_TICKS)
        check(!lit(FACED_X + 7, Z + 4)) { "a beam into a receiver's side lit it" }
        set(FACED_X + 7, Z + 4, "agesandtheart:astrite_receiver[facing=north]")
        server.sprint(SETTLING_TICKS)
        check(lit(FACED_X + 7, Z + 4)) { "a beam into a receiver's receiving face did not light it" }
    }

    test("an emitter takes a beam at any side but its front") {
        focusedBench(FED_ASIDE_X)
        for (facing in listOf("north", "south", "east")) {
            set(FED_ASIDE_X + 2, Z, "agesandtheart:astrite_emitter[facing=$facing]")
            server.sprint(SETTLING_TICKS)
            check(shines(FED_ASIDE_X + 2, Z)) { "an emitter facing $facing was not fed by a beam from the west" }
        }
        set(FED_ASIDE_X + 2, Z, "agesandtheart:astrite_emitter[facing=west]")
        server.sprint(SETTLING_TICKS)
        check(!shines(FED_ASIDE_X + 2, Z)) { "an emitter was fed by a beam at its front" }
    }

    test("four vertical reflectors bounce a laser up, over a wall and down again") {
        val x = BOUNCED_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        setAt(x + 4, Y, Z, "agesandtheart:vertical_astrite_reflector[mirror=west_up]")
        setAt(x + 4, Y + 3, Z, "agesandtheart:vertical_astrite_reflector[mirror=down_east]")
        for (height in 0..2) setAt(x + 6, Y + height, Z, "minecraft:stone")
        setAt(x + 8, Y + 3, Z, "agesandtheart:vertical_astrite_reflector[mirror=west_down]")
        setAt(x + 8, Y, Z, "agesandtheart:vertical_astrite_reflector[mirror=up_east]")
        set(x + 10, Z, "agesandtheart:astrite_receiver[facing=west]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 10, Z)) { "the receiver past the wall was not lit" }
    }

    test("a splitter halves a laser between two receivers, which a doubled laser lights") {
        val x = SPLIT_X
        bench(x)
        for (along in 0..2) set(x + along, Z, "agesandtheart:astrite_conduit")
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        set(x + 1, Z + 1, "agesandtheart:astrite_emitter[facing=south]")
        set(x + 1, Z + 4, "agesandtheart:astrite_splitter[faces=north_east]")
        set(x + 1, Z + 7, "agesandtheart:astrite_receiver")
        set(x + 4, Z + 4, "agesandtheart:astrite_receiver[facing=west]")
        server.sprint(SETTLING_TICKS)
        check(!lit(x + 1, Z + 7) && !lit(x + 4, Z + 4)) { "half a full laser lit a receiver past a splitter" }
        set(x + 2, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 1, Z + 7)) { "the half of a doubled laser carrying straight on did not light its receiver" }
        check(lit(x + 4, Z + 4)) { "the half of a doubled laser turned by a splitter did not light its receiver" }
    }

    test("a laser split and brought back together by a merger is whole again") {
        val x = MERGED_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 4, Z, "agesandtheart:astrite_splitter[faces=west_north]")
        set(x + 4, Z - 4, "agesandtheart:astrite_reflector[mirror=south_east]")
        set(x + 8, Z, "agesandtheart:astrite_reflector[mirror=west_north]")
        set(x + 8, Z - 4, "agesandtheart:astrite_merger[faces=north_west]")
        set(x + 8, Z - 7, "agesandtheart:astrite_receiver[facing=south]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 8, Z - 7)) { "the two halves of a laser merged again did not light a receiver" }
        set(x + 4, Z - 4, "minecraft:air")
        server.sprint(SETTLING_TICKS)
        check(!lit(x + 8, Z - 7)) { "half a laser through a merger lit a receiver" }
    }

    test("a rime crystal refracts a laser every way but back and into its base, in its colour and at full strength") {
        val x = REFRACTED_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        setAt(x + 5, Y - 1, Z, "minecraft:stone")
        set(x + 5, Z, "agesandtheart:red_rime_crystal[facing=up]")
        fun asksRedFacing(facing: String) = "agesandtheart:astrite_receiver[facing=$facing]{crystal:\"red\"}"
        set(x + 8, Z, asksRedFacing("west"))
        set(x + 5, Z - 3, asksRedFacing("south"))
        set(x + 5, Z + 3, asksRedFacing("north"))
        setAt(x + 5, Y + 3, Z, asksRedFacing("down"))
        server.sprint(SETTLING_TICKS)
        check(lit(x + 8, Z)) { "the laser carrying straight on through the crystal did not light a receiver asking red" }
        check(lit(x + 5, Z - 3) && lit(x + 5, Z + 3)) { "the laser refracted to either side did not light both receivers" }
        check(passes("if block ${x + 5} ${Y + 3} $Z agesandtheart:astrite_receiver[powered=true]")) { "the laser refracted up lit nothing" }
        check(passes("if block ${x + 5} ${Y - 1} $Z minecraft:stone")) { "the crystal's base was lost" }
    }

    test("redstone puts an emitter out") {
        focusedBench(SWITCHED_X)
        inWorld("setblock ${SWITCHED_X + 2} ${Y + 1} $Z minecraft:redstone_block")
        server.sprint(SETTLING_TICKS)
        check(!lit(SWITCHED_X + 7, Z + 4)) { "an emitter beside a redstone block still lit its receiver" }
    }

    test("one collector's light shared by two emitters lights neither receiver, and two collectors' lights both") {
        val x = SHARED_X
        bench(x)
        for (along in 0..3) set(x + along, Z, "agesandtheart:astrite_conduit")
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        for (emitterX in listOf(x + 1, x + 3)) {
            set(emitterX, Z + 1, "agesandtheart:astrite_emitter[facing=south]")
            set(emitterX, Z + 5, "agesandtheart:astrite_receiver")
        }
        server.sprint(SETTLING_TICKS)
        check(!lit(x + 1, Z + 5) && !lit(x + 3, Z + 5)) { "half a collector's light lit a receiver" }
        set(x + 2, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 1, Z + 5) && lit(x + 3, Z + 5)) { "each emitter's half of two collectors' light did not light its receiver" }
    }

    test("red and lime light mixed in a network light a receiver asking yellow, and not one asking red") {
        val x = MIXED_X
        bench(x)
        for (along in 0..4) set(x + along, Z, "agesandtheart:astrite_conduit")
        for ((inputX, glass) in listOf(x to "red", x + 2 to "lime")) {
            set(inputX, Z + 4, "agesandtheart:astrite_collector[facing=north]")
            set(inputX, Z + 3, "minecraft:${glass}_stained_glass")
            set(inputX, Z + 1, "agesandtheart:astrite_receiver[facing=south]")
        }
        set(x + 4, Z + 1, "agesandtheart:astrite_receiver[facing=south]{crystal:\"yellow\"}")
        set(x + 4, Z - 1, "agesandtheart:astrite_receiver[facing=north]{crystal:\"red\"}")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 4, Z + 1)) { "red and lime light in one network did not light a receiver asking yellow" }
        check(!lit(x + 4, Z - 1)) { "a receiver asking red was lit by red and lime light mixed" }
    }

    test("conduits of different stripes do not join, and do once they share one") {
        val x = STRIPED_X
        bench(x)
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        set(x, Z, "agesandtheart:astrite_conduit[stripe=red]")
        set(x + 1, Z, "agesandtheart:astrite_conduit[stripe=blue]")
        set(x + 1, Z + 1, "agesandtheart:astrite_emitter[facing=south]")
        set(x + 1, Z + 5, "agesandtheart:astrite_receiver")
        server.sprint(SETTLING_TICKS)
        check(!lit(x + 1, Z + 5)) { "light crossed from a red conduit into a blue one" }
        set(x + 1, Z, "agesandtheart:astrite_conduit[stripe=red]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 1, Z + 5)) { "light did not cross between two red conduits" }
    }

    test("a receiver takes a network's light by any side but its receiving face") {
        val x = TURNED_X
        bench(x)
        set(x + 2, Z, "agesandtheart:astrite_receiver[facing=north]")
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        for (along in 0..1) set(x + along, Z, "agesandtheart:astrite_conduit")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 2, Z)) { "the receiver was not lit by the network joined to its side" }
    }

    test("a receiver shares a beam's light equally between every network joined to it") {
        val x = SHARED_BY_RECEIVER_X
        focusedBench(x)
        val receiverX = x + 7
        val receiverZ = Z + 4
        for ((sideX, emitterFacing) in listOf(receiverX - 1 to "west", receiverX + 1 to "east")) {
            set(sideX, receiverZ, "agesandtheart:astrite_conduit")
            set(sideX, receiverZ + 1, "agesandtheart:astrite_emitter[facing=south]")
            set(sideX, receiverZ + 5, "agesandtheart:astrite_receiver")
        }
        server.sprint(SETTLING_TICKS)
        check(lit(receiverX, receiverZ)) { "the receiver the laser reached was not lit" }
        check(!lit(receiverX - 1, receiverZ + 5) && !lit(receiverX + 1, receiverZ + 5)) {
            "a full light shared two ways from a receiver lit a receiver past either network"
        }
        set(receiverX + 1, receiverZ, "minecraft:air")
        server.sprint(SETTLING_TICKS)
        check(lit(receiverX - 1, receiverZ + 5)) { "the whole of a receiver's light, joined to one network, did not reach past it" }
    }

    test("an emitter joins networks by any of its sides at once, and focuses the light of each") {
        val x = SIDED_X
        bench(x)
        set(x + 2, Z + 1, "agesandtheart:astrite_conduit")
        set(x + 1, Z + 5, "agesandtheart:astrite_receiver")
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        for (along in 0..1) set(x, Z + along, "agesandtheart:astrite_conduit")
        set(x + 1, Z + 1, "agesandtheart:astrite_emitter[facing=south]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 1, Z + 5)) { "the emitter joined by its west side did not focus that network's light" }
        set(x, Z - 1, "minecraft:air")
        set(x + 2, Z, "agesandtheart:astrite_collector[facing=south]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 1, Z + 5)) { "the emitter joined by its east side as well did not focus that network's light" }
    }

    test("a redstone signal on a conduit blocks the light through it, and taking it away lets it through again") {
        val x = BLOCKED_X
        bench(x)
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        for (along in 0..3) set(x + along, Z, "agesandtheart:astrite_conduit")
        set(x + 3, Z + 1, "agesandtheart:astrite_emitter[facing=south]")
        set(x + 3, Z + 5, "agesandtheart:astrite_receiver")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 3, Z + 5)) { "the network did not light the receiver before any signal" }
        setAt(x + 2, Y + 1, Z, "minecraft:redstone_block")
        server.sprint(SETTLING_TICKS)
        check(!lit(x + 3, Z + 5)) { "light passed a conduit with a redstone signal on it" }
        setAt(x + 2, Y + 1, Z, "minecraft:air")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 3, Z + 5)) { "light did not pass the conduit once its signal was gone" }
    }

    test("a capacitor passes its light through by day, fills while its output is blocked, and gives from its store by night") {
        val x = CAPACITOR_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_conduit")
        set(x, Z + 1, "agesandtheart:astrite_capacitor[facing=north]")
        set(x, Z + 2, "agesandtheart:astrite_conduit")
        set(x, Z + 3, "agesandtheart:astrite_receiver[facing=south]")
        setAt(x - 1, Y - 1, Z + 1, "minecraft:stone")
        set(x - 1, Z + 1, "minecraft:comparator[facing=east]")
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        fun isEmpty() = passes("if data block $x $Y ${Z + 1} {stored:0}")
        fun comparatorLit() = passes("if block ${x - 1} $Y ${Z + 1} minecraft:comparator[powered=true]")
        server.sprint(SETTLING_TICKS)
        check(lit(x, Z + 3)) { "the light a capacitor passed through did not light the receiver" }
        check(isEmpty()) { "a capacitor passing all its light through stored some" }

        setAt(x + 1, Y, Z + 2, "minecraft:redstone_block")
        server.sprint(CHARGING_TICKS)
        check(!lit(x, Z + 3)) { "light passed the blocked conduit" }
        check(!isEmpty()) { "a capacitor whose output was blocked did not fill" }
        check(comparatorLit()) { "a comparator did not read a capacitor with light in it" }

        setAt(x + 1, Y, Z + 2, "minecraft:air")
        set(x, Z - 1, "minecraft:air")
        server.sprint(SETTLING_TICKS)
        check(lit(x, Z + 3)) { "a capacitor with light stored did not keep the receiver lit once its collector was gone" }
        server.sprint(CHARGING_TICKS)
        check(isEmpty()) { "a capacitor giving a full light did not run dry in as long as it took to fill" }
        check(!lit(x, Z + 3)) { "an empty capacitor kept the receiver lit" }
        check(!comparatorLit()) { "a comparator still read an empty capacitor" }
    }

    test("two capacitors side by side share one store, which a comparator on either reads") {
        val x = CLUSTER_X
        bench(x)
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        set(x, Z, "agesandtheart:astrite_conduit")
        set(x, Z + 1, "agesandtheart:astrite_capacitor[facing=north]")
        set(x + 1, Z + 1, "agesandtheart:astrite_capacitor[facing=north]")
        setAt(x + 2, Y - 1, Z + 1, "minecraft:stone")
        set(x + 2, Z + 1, "minecraft:comparator[facing=west]")
        server.sprint(SETTLING_TICKS)
        check(passes("unless data block ${x + 1} $Y ${Z + 1} {stored:0}")) { "the capacitor fed by nothing did not share its neighbour's store" }
        check(passes("if block ${x + 2} $Y ${Z + 1} minecraft:comparator[powered=true]")) { "a comparator on the unfed capacitor did not read the shared store" }
        val areDrawnJoined = passes("if block $x $Y ${Z + 1} agesandtheart:astrite_capacitor[joined_right=true,joined_left=false]") &&
            passes("if block ${x + 1} $Y ${Z + 1} agesandtheart:astrite_capacitor[joined_left=true,joined_right=false]")
        check(areDrawnJoined) { "two capacitors side by side were not joined on the sides they share" }
    }

    test("an emitter with a conduit at its front feeds that network in its crystal's colour instead of firing") {
        val x = FEEDING_X
        bench(x)
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        set(x, Z, "agesandtheart:astrite_conduit")
        set(x, Z + 1, "agesandtheart:astrite_emitter[facing=south]{crystal:\"red\"}")
        set(x, Z + 2, "agesandtheart:astrite_conduit")
        set(x, Z + 3, "agesandtheart:astrite_receiver[facing=south]{crystal:\"red\"}")
        server.sprint(SETTLING_TICKS)
        check(passes("if data block $x $Y ${Z + 1} {beam:[]}") || passes("unless data block $x $Y ${Z + 1} beam")) { "an emitter feeding a conduit still fired" }
        check(lit(x, Z + 3)) { "the network an emitter fed did not light a receiver asking its crystal's colour" }
    }

    test("an emitter's laser brought back into its own network adds nothing to it") {
        val x = LOOPED_X
        bench(x)
        for (along in 0..3) set(x + along, Z, "agesandtheart:astrite_conduit")
        set(x + 4, Z, "agesandtheart:astrite_capacitor[facing=west]")
        set(x + 1, Z + 1, "agesandtheart:astrite_emitter[facing=south]")
        set(x + 1, Z + 4, "agesandtheart:astrite_reflector[mirror=north_east]")
        set(x + 3, Z + 4, "agesandtheart:astrite_reflector[mirror=west_north]")
        set(x + 3, Z + 1, "agesandtheart:astrite_receiver[facing=south]")
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        fun isEmpty() = passes("if data block ${x + 4} $Y $Z {stored:0}")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 3, Z + 1)) { "the emitter's laser did not come back round to the receiver" }
        check(isEmpty()) { "the light an emitter's laser brought back round charged a capacitor" }
        set(x + 2, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        server.sprint(SETTLING_TICKS)
        check(!isEmpty()) { "a second collector's light, more than the emitter takes, did not charge the capacitor" }
    }

    test("an emitter feeds a network from one another emitter feeds, which takes nothing back from its own") {
        val x = CHAINED_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_emitter[facing=east]")
        for (along in 1..2) set(x + along, Z, "agesandtheart:astrite_conduit")
        for (along in 1..2) set(x + 2, Z + along, "agesandtheart:astrite_conduit")
        for (along in 0..1) set(x + along, Z + 2, "agesandtheart:astrite_conduit")
        set(x, Z + 1, "agesandtheart:astrite_conduit")
        set(x + 2, Z + 3, "agesandtheart:astrite_emitter[facing=south]")
        for (along in 4..5) set(x + 2, Z + along, "agesandtheart:astrite_conduit")
        set(x + 2, Z + 6, "agesandtheart:astrite_receiver[facing=south]")
        set(x - 4, Z, "agesandtheart:astrite_collector[facing=east]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 2, Z + 6)) { "the second emitter did not pass a full light from the first's network on into its own" }
    }

    test("two emitters each feeding the network the other draws on carry only what the collector gives") {
        val x = RING_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_emitter[facing=east]")
        for (along in 1..2) set(x + along, Z, "agesandtheart:astrite_conduit")
        set(x + 3, Z, "agesandtheart:astrite_capacitor[facing=west]")
        set(x + 2, Z + 1, "agesandtheart:astrite_emitter[facing=south]")
        for (along in 0..2) set(x + along, Z + 2, "agesandtheart:astrite_conduit")
        set(x, Z + 1, "agesandtheart:astrite_conduit")
        set(x - 4, Z, "agesandtheart:astrite_collector[facing=east]")
        fun isEmpty() = passes("if data block ${x + 3} $Y $Z {stored:0}")
        fun firstFeeds() = !inWorld("age optics ${x + 1} $Y $Z").contains("carries a light of 0")
        server.sprint(SETTLING_TICKS)
        repeat(RING_LOOKS) {
            server.sprint(RING_LOOKS_EVERY_TICKS)
            check(firstFeeds()) { "the emitter the collector shines into stopped feeding its network" }
            check(isEmpty()) { "light going round the ring charged a capacitor" }
        }
    }

    test("a creature in a beam's way stops it short, and the beam reaches past once it has gone") {
        val x = STOPPED_X
        focusedBench(x)
        inWorld("summon minecraft:pig ${x + 5} $Y $Z {NoAI:1b,NoGravity:1b,Tags:[\"in_the_way\"]}")
        server.sprint(SETTLING_TICKS)
        check(!lit(x + 7, Z + 4)) { "a receiver was lit through a pig standing in the laser" }
        inWorld("kill @e[tag=in_the_way]")
        server.sprint(SETTLING_TICKS)
        check(lit(x + 7, Z + 4)) { "the receiver was not lit again once the pig had gone" }
    }

    test("an armed laser hurts the first creature in its way and not one behind it") {
        val x = SHIELDED_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 2, Z + 1, "agesandtheart:arc_crystal_block")
        inWorld("summon minecraft:pig ${x + 5} $Y $Z {NoAI:1b,NoGravity:1b,Tags:[\"in_front\"]}")
        inWorld("summon minecraft:pig ${x + 8} $Y $Z {NoAI:1b,NoGravity:1b,Tags:[\"behind\"]}")
        server.sprint(SETTLING_TICKS + ArmedBeams.COUNTED_EVERY.toInt())
        check(!passes("if entity @e[tag=in_front,nbt={Health:10.0f}]")) { "an armed laser did not hurt the pig in front" }
        check(passes("if entity @e[tag=behind,nbt={Health:10.0f}]")) { "an armed laser hurt a pig behind another" }
        inWorld("kill @e[tag=in_front]")
        inWorld("kill @e[tag=behind]")
    }

    /**
     * A collector's light focused east at a zombie under a roof, so only the laser reaches it, through [between] where it
     * is not air, with [wearing] on its head; and whether the zombie was hurt over [DAYLIGHT_TICKS].
     */
    fun zombieBurnt(x: Int, tag: String, between: String = "air", wearing: String? = null): Boolean {
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 4, Z, between)
        setAt(x + 6, Y + 2, Z, "minecraft:stone")
        val helmet = wearing?.let { ",equipment:{head:{id:\"$it\",count:1}}" } ?: ""
        inWorld("summon minecraft:zombie ${x + 6} $Y $Z {NoAI:1b,NoGravity:1b,Tags:[\"$tag\"]$helmet}")
        server.sprint(DAYLIGHT_TICKS)
        val burnt = !passes("if entity @e[tag=$tag,nbt={Health:20.0f}]")
        inWorld("kill @e[tag=$tag]")
        return burnt
    }

    test("a laser of sunlight burns a zombie out of the sky, unless it wears a helmet or the light is coloured") {
        check(zombieBurnt(DAYLIGHT_X, "in_daylight")) { "a white laser did not burn a zombie under a roof" }
        check(!zombieBurnt(HELMETED_X, "helmeted", wearing = "minecraft:leather_helmet")) { "a white laser burnt a zombie wearing a helmet" }
        check(!zombieBurnt(STAINED_X, "in_red_light", between = "minecraft:red_stained_glass")) { "a red laser burnt a zombie" }
    }

    test("a laser hurts a pig standing in it once arc crystal is set beside its emitter") {
        val x = HARMING_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        inWorld("summon minecraft:pig ${x + 6} $Y $Z {NoAI:1b,NoGravity:1b,Tags:[\"in_the_laser\"]}")
        server.sprint(SETTLING_TICKS)
        val unhurt = "if entity @e[tag=in_the_laser,nbt={Health:10.0f}]"
        check(passes(unhurt)) { "a laser with no arc crystal beside its emitter hurt a pig" }
        set(x + 2, Z + 1, "agesandtheart:arc_crystal_block")
        server.sprint(SETTLING_TICKS + ArmedBeams.COUNTED_EVERY.toInt())
        check(!passes(unhurt)) { "a laser armed by arc crystal did not hurt a pig standing in it" }
        inWorld("kill @e[tag=in_the_laser]")
    }

    test("a pig an armed laser kills drops its meat cooked") {
        val x = COOKING_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 2, Z + 1, "agesandtheart:arc_crystal_block")
        inWorld("summon minecraft:pig ${x + 6} $Y $Z {NoAI:1b,NoGravity:1b,Health:1.0f,Tags:[\"cooked_in_the_laser\"]}")
        server.sprint(SETTLING_TICKS + ArmedBeams.COUNTED_EVERY.toInt())
        val near = "x=${x + 6},y=$Y,z=$Z,distance=..4"
        check(!passes("if entity @e[tag=cooked_in_the_laser]")) { "an armed laser did not kill a pig on one heart" }
        check(passes("if entity @e[type=item,$near,nbt={Item:{id:\"minecraft:cooked_porkchop\"}}]")) { "a pig a laser killed dropped no cooked porkchop" }
        check(!passes("if entity @e[type=item,$near,nbt={Item:{id:\"minecraft:porkchop\"}}]")) { "a pig a laser killed dropped raw porkchop" }
        inWorld("kill @e[type=item,$near]")
    }

    test("a laser armed by charged arc crystal burns through stone to a receiver, spending one block's charge on the ninth") {
        val x = BURNING_X
        bench(x)
        inWorld("forceload add ${x + 12} ${Z - 2} ${x + 24} ${Z + 2}")
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 2, Z + 1, "agesandtheart:arc_crystal_block[charge=7]")
        set(x + 2, Z + 2, "agesandtheart:arc_crystal_block[charge=7]")
        inWorld("fill ${x + 3} ${Y - 1} $Z ${x + 21} ${Y - 1} $Z minecraft:glass")
        inWorld("fill ${x + 4} $Y $Z ${x + 19} $Y $Z minecraft:stone")
        set(x + 20, Z, "agesandtheart:astrite_receiver[facing=west]")
        server.sprint(BURNING_SIXTEEN_STONE_TICKS)
        check(passes("if blocks ${x + 4} $Y $Z ${x + 19} $Y $Z ${x + 4} ${Y + 1} $Z all")) { "the stone was not all burnt away" }
        fun chargedAt(z: Int, charge: Int) = passes("if block ${x + 2} $Y $z agesandtheart:arc_crystal_block[charge=$charge]")
        val oneBlockSpentOnce = (chargedAt(Z + 1, 6) && chargedAt(Z + 2, 7)) || (chargedAt(Z + 1, 7) && chargedAt(Z + 2, 6))
        check(oneBlockSpentOnce) { "sixteen blocks burnt did not spend exactly one charge of one block" }
        check(passes("if entity @e[type=item,nbt={Item:{id:\"minecraft:cobblestone\"}}]")) { "burnt stone dropped no cobblestone" }
        check(lit(x + 20, Z)) { "the receiver past the stone was burnt or not lit" }
        inWorld("kill @e[type=item]")
    }

    test("a dispersion lens lays light before the wall its cone reaches, and takes it away once it is no longer fed") {
        val x = DISPERSED_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_disperser[facing=east,aperture=0]")
        set(x + 8, Z, "minecraft:stone")
        server.sprint(SETTLING_TICKS)
        check(passes("if block ${x + 7} $Y $Z agesandtheart:dispersed_light")) { "no light was laid before the wall" }
        check(passes("if block ${x + 2} $Y $Z agesandtheart:astrite_disperser[shining=white]")) { "the shining lens's glass did not show white" }
        set(x, Z, "minecraft:air")
        server.sprint(SETTLING_TICKS)
        check(passes("if block ${x + 7} $Y $Z minecraft:air")) { "the light stayed after the lens went dark" }
        check(passes("if block ${x + 2} $Y $Z agesandtheart:astrite_disperser[shining=none]")) { "the dark lens's glass still showed a colour" }
    }

    test("a dispersion lens takes a network's light only at its back") {
        val x = LENS_BACK_X
        bench(x)
        set(x, Z - 1, "agesandtheart:astrite_collector[facing=south]")
        for (along in 0..1) set(x + along, Z, "agesandtheart:astrite_conduit")
        set(x + 2, Z, "agesandtheart:astrite_disperser[facing=north,aperture=0]")
        set(x + 2, Z - 6, "minecraft:stone")
        set(x + 8, Z, "minecraft:stone")
        server.sprint(SETTLING_TICKS)
        check(passes("if block ${x + 2} $Y ${Z - 5} minecraft:air")) { "a conduit at a lens's side fed it" }
        set(x + 2, Z, "agesandtheart:astrite_disperser[facing=east,aperture=0]")
        server.sprint(SETTLING_TICKS)
        check(passes("if block ${x + 7} $Y $Z agesandtheart:dispersed_light")) { "a conduit at a lens's back did not feed it" }
    }

    test("two dispersion lenses lighting the same air mix their colours, and one going dark leaves the other's") {
        val x = DISPERSED_MIXED_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 1, Z, "minecraft:red_stained_glass")
        set(x + 2, Z, "agesandtheart:astrite_disperser[facing=east,aperture=0]")
        set(x + 8, Z, "minecraft:stone")
        set(x + 7, Z + 8, "agesandtheart:astrite_collector[facing=north]")
        set(x + 7, Z + 7, "minecraft:blue_stained_glass")
        set(x + 7, Z + 6, "agesandtheart:astrite_disperser[facing=north,aperture=0]")
        set(x + 7, Z - 1, "minecraft:stone")
        server.sprint(SETTLING_TICKS)
        val sharedLight = "${x + 7} $Y $Z agesandtheart:dispersed_light"
        check(passes("if block $sharedLight[colour=magenta]")) { "red and blue light laid in one place did not mix to magenta" }
        set(x + 7, Z + 8, "minecraft:air")
        server.sprint(SETTLING_TICKS)
        check(passes("if block $sharedLight[colour=red]")) { "the red lens's light did not stay red once the blue went dark" }
    }

    test("a burning laser spread by a dispersion lens burns what it lights, more slowly than the laser, a charge a step") {
        val x = SPREAD_BURNING_X
        bench(x)
        set(x, Z, "agesandtheart:astrite_collector[facing=east]")
        set(x + 2, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 2, Z + 1, "agesandtheart:arc_crystal_block[charge=7]")
        set(x + 4, Z, "agesandtheart:astrite_disperser[facing=east,aperture=0]")
        set(x + 10, Z, "minecraft:stone")
        server.sprint(LONGER_THAN_A_LASER_BURNS_STONE_TICKS)
        check(passes("if block ${x + 10} $Y $Z minecraft:stone")) { "the spread laser burnt stone as fast as the laser" }
        server.sprint(SPREAD_BURNING_STONE_TICKS)
        check(passes("if block ${x + 10} $Y $Z minecraft:air")) { "the spread laser did not burn the stone it lit" }
        check(passes("if block ${x + 4} $Y $Z agesandtheart:astrite_disperser")) { "the laser burnt the lens" }
        check(passes("if block ${x + 2} $Y ${Z + 1} agesandtheart:arc_crystal_block[charge=6]")) { "the lens's step did not cost one charge" }
        inWorld("kill @e[type=item]")
    }
})

private const val Y = 220
private const val Z = -9200
private const val FOCUSED_X = -9200
private const val SWITCHED_X = -9300
private const val SHARED_X = -9400
private const val MIXED_X = -9500
private const val STRIPED_X = -9600
private const val BOUNCED_X = -9700
private const val SPLIT_X = -9800
private const val MERGED_X = -9900
private const val HARMING_X = -10000
private const val BURNING_X = -10100
private const val DISPERSED_X = -10200
private const val SPREAD_BURNING_X = -10300
private const val DISPERSED_MIXED_X = -10400
private const val COOKING_X = -10500
private const val REFRACTED_X = -10600
private const val TURNED_X = -10700
private const val FACED_X = -10800
private const val SIDED_X = -10900
private const val BLOCKED_X = -11000
private const val CAPACITOR_X = -11100
private const val CLUSTER_X = -11200
private const val FEEDING_X = -11300
private const val LOOPED_X = -11400
private const val CHAINED_X = -11500
private const val RING_X = -11600
private const val STOPPED_X = -11700
private const val SHIELDED_X = -11800
private const val DAYLIGHT_X = -11900
private const val HELMETED_X = -12000
private const val STAINED_X = -12100
private const val CROWDED_X = -12200
private const val SHARED_BY_RECEIVER_X = -12300
private const val LENS_BACK_X = -12400
private const val FED_ASIDE_X = -12500

/** Long enough that daylight's one chance in twenty-five a tick all but surely catches. */
private const val DAYLIGHT_TICKS = 200

/** Sixteen stone at a full laser's thirty ticks apiece, and room to spare. */
private const val BURNING_SIXTEEN_STONE_TICKS = 560

/** A full laser burns stone in thirty ticks, and the arc is counted every ten; spread, it takes sixty. */
private const val LONGER_THAN_A_LASER_BURNS_STONE_TICKS = 40
private const val SPREAD_BURNING_STONE_TICKS = 120

/** Light is passed on every tick, and this is room to spare for a chain of three. */
private const val SETTLING_TICKS = 10

/** Long enough for a collector to look at its room again, which it does once a second, and its light to settle. */
private const val ROOM_SETTLING_TICKS = 30

/** As long as a collector's dish takes to unfold, and a little more for its light to settle. */
private val UNFOLDING_TICKS: Int = ceil(CollectorMotion.UNFOLDING_SECONDS * 20).toInt() + SETTLING_TICKS

/** How many times, a few ticks apart, a ring of emitters is looked at for light that comes and goes. */
private const val RING_LOOKS = 8
private const val RING_LOOKS_EVERY_TICKS = 3

/** Long enough to put a few seconds of light into a capacitor, and to give it all back. */
private const val CHARGING_TICKS = 100
