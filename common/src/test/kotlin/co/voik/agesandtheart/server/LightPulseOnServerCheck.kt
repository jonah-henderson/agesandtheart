package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * Riding light in astrite boots (`optics/LightPulse`), by villagers put straight into it, since getting in is a player's
 * to do: round a reflector, on through a receiver into a conduit, back out of its dead end in solid rock and all the way
 * to where the light comes from; and nowhere once it has gone out.
 */
@Tags(NEEDS_SERVER)
class LightPulseOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    fun inWorld(command: String) = server.run("execute in minecraft:overworld run $command")

    fun passes(test: String) = inWorld("execute $test").startsWith("Test passed")

    fun set(x: Int, y: Int, z: Int, block: String) = inWorld("setblock $x $y $z $block")

    /** A capacitor whose emitter's laser a reflector turns south into a receiver, with a conduit on into the rock below. */
    fun line(x: Int) {
        inWorld("forceload add ${x - 2} ${Z - 2} ${x + 8} ${Z + 10}")
        server.waitUntil("the line's chunks loading") { passes("if loaded $x $Y $Z") }
        inWorld("fill ${x - 2} ${Y - 1} ${Z - 2} ${x + 8} ${Y - 1} ${Z + 10} minecraft:stone")
        inWorld("fill ${x + 4} ${Y - 5} ${Z + 5} ${x + 8} ${Y - 2} ${Z + 10} minecraft:stone")
        set(x, Y, Z, "agesandtheart:capacitor[facing=west]{stored:100000}")
        set(x + 1, Y, Z, "agesandtheart:optical_conduit")
        set(x + 2, Y, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 6, Y, Z, "agesandtheart:reflector[mirror=west_south]")
        set(x + 6, Y, Z + 7, "agesandtheart:beam_receiver[facing=north]")
        for (z in Z + 8..Z + 9) set(x + 6, Y, z, "agesandtheart:optical_conduit")
        for (down in 1..3) set(x + 6, Y - down, Z + 9, "agesandtheart:optical_conduit")
        server.sprint(SETTLING_TICKS)
        check(passes("if block ${x + 6} $Y ${Z + 7} agesandtheart:beam_receiver[powered=true]")) { "the line is not lit" }
    }

    fun ride(name: String, x: Int) = inWorld(
        "summon agesandtheart:light_pulse ${x + 3}.5 $Y.5 $Z.5 {cell:[I;${x + 3},$Y,$Z],travelling:\"east\"," +
            "Passengers:[{id:\"minecraft:villager\",NoAI:1b,Tags:[\"$name\"]}]}",
    )

    fun isWithin(name: String, x: Int, z: Int, y: Int = Y, reach: Int = 2) =
        passes("positioned $x.5 $y.0 $z.5 if entity @e[tag=$name,distance=..$reach]")

    test("a rider goes round a corner, down a conduit, back from its dead end and upstream to the source") {
        line(THERE_AND_BACK_X)
        server.run("tick freeze")
        try {
            ride(TRAVELLER, THERE_AND_BACK_X)
            server.step(TICKS_TO_THE_DEAD_END)
            check(isWithin(TRAVELLER, THERE_AND_BACK_X + 6, Z + 9, y = Y - 3)) { "the rider never went down into the rock" }
        } finally {
            server.run("tick unfreeze")
        }
        server.sprint(TICKS_BACK)
        check(isWithin(TRAVELLER, THERE_AND_BACK_X, Z)) { "the rider did not come back to where the light comes from" }
        check(!passes("if entity @e[type=agesandtheart:light_pulse]")) { "a pulse was left with nobody in it" }
    }

    test("a rider is let out when the light goes out") {
        line(PUT_OUT_X)
        set(PUT_OUT_X + 1, Y, Z, "minecraft:air")
        server.sprint(SETTLING_TICKS)
        ride(STRANDED, PUT_OUT_X)
        server.sprint(SETTLING_TICKS)
        check(isWithin(STRANDED, PUT_OUT_X + 3, Z)) { "a rider in the dark went on all the same" }
        check(!passes("if entity @e[type=agesandtheart:light_pulse]")) { "a rider in the dark was never let out" }
    }
}) {
    private companion object {
        const val Y = 180
        const val Z = 3000
        const val THERE_AND_BACK_X = 3000
        const val PUT_OUT_X = 3040
        const val TRAVELLER = "light_rider"
        const val STRANDED = "stranded_light_rider"
        const val SETTLING_TICKS = 30

        /** Three blocks to the corner, seven to the receiver, two on and three down; and one to get under way. */
        const val TICKS_TO_THE_DEAD_END = 16
        const val TICKS_BACK = 60
    }
}
