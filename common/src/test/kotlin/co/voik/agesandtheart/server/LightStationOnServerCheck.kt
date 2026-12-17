package co.voik.agesandtheart.server

import co.voik.agesandtheart.optics.Light
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * Being carried from one light station to another (`optics/LightStation`, `optics/LightRoutes`): past a station on the way
 * and a fork the rider looks down, into the one they are bound for; round by the long way where the short one is cut under
 * them; and let out where there is no way left. A station lists the named ones on its network, dark or lit. Riders are armour stands, since choosing a station is a player's to do.
 */
@Tags(NEEDS_SERVER)
class LightStationOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    fun inWorld(command: String) = server.run("execute in minecraft:overworld run $command")

    fun passes(test: String) = inWorld("execute $test").startsWith("Test passed")

    fun set(x: Int, z: Int, block: String, y: Int = Y) = inWorld("setblock $x $y $z $block")

    fun conduit(x: Int, z: Int, y: Int = Y) = set(x, z, "agesandtheart:astrite_conduit", y)

    /** A station at [x] open to the north, its ports to the south. */
    fun station(x: Int) {
        set(x, Z, "agesandtheart:astrite_terminal[half=lower]")
        set(x, Z, "agesandtheart:astrite_terminal[half=upper]", y = Y + 1)
    }

    fun isLit(x: Int) = passes("if block $x $Y $Z agesandtheart:astrite_terminal[lit=true]")

    /**
     * Stations at [x], four east and eight east of it, their backs to one conduit lit by a capacitor nothing else takes
     * from: a branch two blocks along to a dead end, and past the middle station a longer way round to the last one's back.
     */
    fun line(x: Int) {
        inWorld("forceload add ${x - 2} ${Z - 8} ${x + 12} ${Z + 6}")
        server.waitUntil("the stations' chunks loading") {
            passes("if loaded ${x - 2} $Y ${Z - 8}") && passes("if loaded ${x + 12} $Y ${Z + 6}")
        }
        inWorld("fill ${x - 2} ${Y - 1} ${Z - 8} ${x + 12} ${Y - 1} ${Z + 6} minecraft:stone")
        for (along in listOf(0, 4, 8)) station(x + along)
        for (along in 0..8) conduit(x + along, Z + 1)
        for (aside in 0..5) conduit(x + 2, Z - aside)
        for (aside in 2..4) conduit(x + 5, Z + aside)
        for (along in 6..8) conduit(x + along, Z + 4)
        for (aside in 2..3) conduit(x + 8, Z + aside)
        set(x - 1, Z + 1, "agesandtheart:astrite_capacitor[facing=west]{stored:100000}")
        server.sprint(SETTLING_TICKS)
        check(listOf(0, 4, 8).all { isLit(x + it) }) { "a station on a lit line is dark" }
    }

    /** Somebody looking north, down the branch, bound for the last station. */
    fun send(name: String, x: Int) = inWorld(
        "summon agesandtheart:player_light_pulse $x.5 $Y.5 $Z.5 {cell:[I;$x,$Y,$Z],travelling:\"south\",bound_for:[I;${x + 8},$Y,$Z]," +
            "Passengers:[{id:\"minecraft:armor_stand\",Rotation:[180f,0f],Tags:[\"$name\"]}]}",
    )

    fun isInside(name: String, x: Int) = passes("positioned $x.5 $Y.0625 $Z.5 if entity @e[tag=$name,distance=..0.2]")

    fun isStillRidden() = passes("if entity @e[type=agesandtheart:player_light_pulse]")

    /** Runs [whileRiding] once [name] has been a moment on the way from the station at [x], and then sees them to the end of it. */
    fun rideWith(name: String, x: Int, whileRiding: () -> Unit) {
        server.run("tick freeze")
        try {
            send(name, x)
            server.step(TICKS_TO_THE_BRANCH)
            whileRiding()
        } finally {
            server.run("tick unfreeze")
        }
        server.sprint(TICKS_TO_THE_END)
        check(!isStillRidden()) { "$name was never let out" }
    }

    test("a rider is taken past a fork and another station, and set down inside the one they are bound for") {
        line(STRAIGHT_X)
        rideWith(PASSENGER, STRAIGHT_X) {}
        check(isInside(PASSENGER, STRAIGHT_X + 8)) { "the rider did not come out inside their station: ${server.run("data get entity @e[tag=$PASSENGER,limit=1] Pos")}" }
    }

    test("a rider whose way is cut under them goes round by another") {
        line(ROUND_X)
        rideWith(DIVERTED, ROUND_X) { set(ROUND_X + 6, Z + 1, "minecraft:air") }
        check(isInside(DIVERTED, ROUND_X + 8)) { "the rider did not go round: ${server.run("data get entity @e[tag=$DIVERTED,limit=1] Pos")}" }
    }

    test("a rider with no lit way left is let out, not carried on") {
        line(CUT_X)
        rideWith(CUT_OFF, CUT_X) {
            set(CUT_X + 6, Z + 1, "minecraft:air")
            set(CUT_X + 5, Z + 3, "minecraft:air")
        }
        check(passes("positioned ${CUT_X + 5}.5 $Y.0 $Z.5 if entity @e[tag=$CUT_OFF,distance=..2.5]")) {
            "the rider was not let out where their way was cut: ${server.run("data get entity @e[tag=$CUT_OFF,limit=1] Pos")}"
        }
    }

    test("a capacitor keeps stations lit with nothing else on their line, and gives a very little for it") {
        line(ALONE_X)
        fun stored() = inWorld("data get block ${ALONE_X - 1} $Y ${Z + 1} stored").substringAfterLast(' ').toInt()
        val before = stored()
        server.sprint(SETTLING_TICKS)
        val taken = before - stored()
        check(taken in SETTLING_TICKS..<Light.FULL * SETTLING_TICKS / 4) { "three stations took $taken in $SETTLING_TICKS ticks" }
    }

    test("conduits join a station at the back of either half, and nowhere else") {
        line(PORTS_X)
        val x = PORTS_X + 8
        fun joins(side: String, toX: Int, toZ: Int, y: Int): Boolean {
            conduit(toX, toZ, y)
            return passes("if block $toX $y $toZ agesandtheart:astrite_conduit[$side=true]")
        }
        for (y in listOf(Y, Y + 1)) {
            check(joins("north", x, Z + 1, y)) { "a conduit did not join the back at $y" }
            check(!joins("south", x, Z - 1, y)) { "a conduit joined the front at $y" }
            check(!joins("west", x + 1, Z, y)) { "a conduit joined the side at $y" }
        }
        check(!joins("down", x, Z, Y + 2)) { "a conduit joined the top" }
    }

    test("a station lists those joined to it by conduit and laser, lit or dark, and no others") {
        val x = LISTED_X
        inWorld("forceload add ${x - 2} ${Z - 2} ${x + 14} ${Z + 4}")
        server.waitUntil("the listed stations' chunks loading") { passes("if loaded ${x - 2} $Y $Z") && passes("if loaded ${x + 14} $Y $Z") }
        fun lists(at: Int) = server.run("execute in minecraft:overworld run age optics $at $Y $Z").substringAfter("lists: ").lines().first()
        fun settle() = server.sprint(SETTLING_TICKS)
        for ((along, name) in listOf(0 to NEAR, 8 to FAR, 12 to APART)) {
            station(x + along)
            inWorld("data merge block ${x + along} $Y $Z {name:\"$name\"}")
            conduit(x + along, Z + 1)
        }
        conduit(x + 1, Z + 1)
        set(x + 2, Z + 1, "agesandtheart:astrite_emitter[facing=east]")
        set(x + 6, Z + 1, "agesandtheart:astrite_receiver[facing=west]")
        conduit(x + 7, Z + 1)
        settle()
        check(lists(x) == "$FAR (dark)") { "the near station lists ${lists(x)}" }
        check(lists(x + 8) == "$NEAR (dark)") { "the far station lists ${lists(x + 8)}" }

        set(x - 1, Z + 1, "agesandtheart:astrite_capacitor[facing=west]{stored:100000}")
        settle()
        check(lists(x) == "$FAR (lit)") { "the near station lists ${lists(x)} once lit" }

        set(x + 4, Z + 1, "minecraft:stone")
        settle()
        check(lists(x) == "nothing") { "the near station lists ${lists(x)} with the laser walled off" }
    }

    test("a station broken from either half is gone whole") {
        line(BROKEN_X)
        set(BROKEN_X, Z, "minecraft:air", y = Y + 1)
        set(BROKEN_X + 8, Z, "minecraft:air")
        check(passes("if block $BROKEN_X $Y $Z minecraft:air")) { "a lower half was left standing" }
        check(passes("if block ${BROKEN_X + 8} ${Y + 1} $Z minecraft:air")) { "an upper half was left standing" }
    }
}) {
    private companion object {
        const val Y = 180
        const val Z = 3400
        const val STRAIGHT_X = 3400
        const val ROUND_X = 3440
        const val CUT_X = 3480
        const val BROKEN_X = 3520
        const val ALONE_X = 3560
        const val PORTS_X = 3600
        const val LISTED_X = 3640
        const val NEAR = "Near"
        const val FAR = "Far"
        const val APART = "Apart"
        const val PASSENGER = "station_rider"
        const val DIVERTED = "diverted_station_rider"
        const val CUT_OFF = "cut_off_station_rider"
        const val SETTLING_TICKS = 40
        const val TICKS_TO_THE_BRANCH = 3
        const val TICKS_TO_THE_END = 60
    }
}
