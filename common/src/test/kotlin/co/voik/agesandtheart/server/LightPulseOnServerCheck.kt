package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * Riding light in astrite boots (`optics/LightPulse`), by villagers put straight into it, since getting in is a player's
 * to do: round a reflector, on through a receiver into a conduit, back out of its dead end in solid rock and all the way
 * to where the light comes from; nowhere once it has gone out; and thrown out of a dispersion lens, farther the narrower it
 * is, or turned back by one with no room before it.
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
        set(x, Y, Z, "agesandtheart:astrite_capacitor[facing=west]{stored:100000}")
        set(x + 1, Y, Z, "agesandtheart:astrite_conduit")
        set(x + 2, Y, Z, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 6, Y, Z, "agesandtheart:astrite_reflector[mirror=west_south]")
        set(x + 6, Y, Z + 7, "agesandtheart:astrite_receiver[facing=north]")
        for (z in Z + 8..Z + 9) set(x + 6, Y, z, "agesandtheart:astrite_conduit")
        for (down in 1..3) set(x + 6, Y - down, Z + 9, "agesandtheart:astrite_conduit")
        server.sprint(SETTLING_TICKS)
        check(passes("if block ${x + 6} $Y ${Z + 7} agesandtheart:astrite_receiver[powered=true]")) { "the line is not lit" }
    }

    fun ride(name: String, x: Int) = inWorld(
        "summon agesandtheart:player_light_pulse ${x + 3}.5 $Y.5 $Z.5 {cell:[I;${x + 3},$Y,$Z],travelling:\"east\"," +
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
        check(!passes("if entity @e[type=agesandtheart:player_light_pulse]")) { "a pulse was left with nobody in it" }
    }

    test("a rider is let out when the light goes out") {
        line(PUT_OUT_X)
        set(PUT_OUT_X + 1, Y, Z, "minecraft:air")
        server.sprint(SETTLING_TICKS)
        ride(STRANDED, PUT_OUT_X)
        server.sprint(SETTLING_TICKS)
        check(isWithin(STRANDED, PUT_OUT_X + 3, Z)) { "a rider in the dark went on all the same" }
        check(!passes("if entity @e[type=agesandtheart:player_light_pulse]")) { "a rider in the dark was never let out" }
    }

    /** A conduit from a capacitor into the back of a lens open as far as [aperture], with nothing past it but air and a floor. */
    fun intoALens(x: Int, z: Int, aperture: Int) {
        inWorld("forceload add ${x - 2} ${z - 8} ${x + 40} ${z + 8}")
        server.waitUntil("the lens's chunks loading") { passes("if loaded $x $Y $z") && passes("if loaded ${x + 40} $Y ${z + 8}") }
        inWorld("fill $x ${Y - 1} ${z - 8} ${x + 40} ${Y - 1} ${z + 8} minecraft:stone")
        set(x, Y, z, "agesandtheart:astrite_capacitor[facing=west]{stored:100000}")
        for (along in 1..3) set(x + along, Y, z, "agesandtheart:astrite_conduit")
        set(x + 4, Y, z, "agesandtheart:astrite_disperser[facing=east,aperture=$aperture]")
        server.sprint(SETTLING_TICKS)
    }

    fun rideIntoTheLens(name: String, x: Int, z: Int) = inWorld(
        "summon agesandtheart:player_light_pulse ${x + 1}.5 $Y.5 $z.5 {cell:[I;${x + 1},$Y,$z],travelling:\"east\"," +
            "Passengers:[{id:\"minecraft:armor_stand\",Rotation:[-90f,0f],Tags:[\"$name\"]}]}",
    )

    fun eastOf(name: String): Double =
        Regex("""(-?[\d.]+)d""").find(inWorld("data get entity @e[tag=$name,limit=1] Pos[0]"))?.groupValues?.get(1)?.toDouble()
            ?: error("nothing is called $name")

    test("a dispersion lens throws its rider out of its front, farther the narrower it is") {
        val thrown = listOf(NARROWEST to LENS_Z, WIDEST to LENS_Z + 40).map { (aperture, z) ->
            intoALens(LENS_X, z, aperture)
            rideIntoTheLens("$THROWN$aperture", LENS_X, z)
            server.sprint(TICKS_BACK)
            eastOf("$THROWN$aperture") - (LENS_X + 5)
        }
        val (far, near) = thrown
        check(far > 8.0) { "the narrowest lens threw its rider only $far blocks" }
        check(near in 0.5..4.0) { "the widest lens set its rider down $near blocks off" }
    }

    test("a lens with no room before it throws nobody through what stands there") {
        val z = LENS_Z + 80
        intoALens(LENS_X, z, NARROWEST)
        inWorld("fill ${LENS_X + 5} ${Y - 1} ${z - 1} ${LENS_X + 6} ${Y + 2} ${z + 1} minecraft:stone")
        server.sprint(SETTLING_TICKS)
        rideIntoTheLens(KEPT_IN, LENS_X, z)
        server.sprint(TICKS_BACK)
        check(eastOf(KEPT_IN) < LENS_X + 5) { "a rider was thrown through stone" }
    }
}) {
    private companion object {
        const val LENS_X = 3000
        const val LENS_Z = 3100
        const val NARROWEST = 0
        const val WIDEST = 3
        const val THROWN = "thrown_light_rider_"
        const val KEPT_IN = "kept_in_light_rider"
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
