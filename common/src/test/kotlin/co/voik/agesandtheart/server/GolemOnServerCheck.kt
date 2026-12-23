package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * The astrite golem's laser (`content/AstriteGolem`): fired at what it fights from range, refilled by light, charged in a
 * beam's colour by a beam on it, and what red, orange, cyan, magenta and blue charges do.
 */
@Tags(NEEDS_SERVER)
class GolemOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    fun inWorld(command: String) = server.run("execute in minecraft:overworld run $command")

    fun passes(test: String) = inWorld("execute $test").startsWith("Test passed")

    fun field(x: Int) {
        inWorld("forceload add ${x - 4} ${Z - 4} ${x + 16} ${Z + 4}")
        server.waitUntil("the field's chunks loading") { passes("if loaded $x $Y $Z") }
        inWorld("fill ${x - 4} ${Y - 1} ${Z - 4} ${x + 16} ${Y - 1} ${Z + 4} minecraft:stone")
        inWorld("weather clear")
    }

    fun golemHasCharge(tag: String, charge: Int) = passes("if entity @e[tag=$tag,nbt={laser_charge:$charge}]")

    fun coloured(x: Int, colour: String, tag: String) {
        field(x)
        inWorld("time set midnight")
        inWorld("summon agesandtheart:astrite_golem $x $Y $Z {laser_colour:\"$colour\",Tags:[\"$tag\"]}")
    }

    fun zombie(x: Int, z: Int, tag: String) =
        inWorld("summon minecraft:zombie $x $Y $z {NoAI:1b,PersistenceRequired:1b,Tags:[\"$tag\"]}")

    fun isHurt(tag: String) = passes("if entity @e[tag=$tag,nbt=!{Health:20.0f}]")

    fun has(tag: String, effect: String) = passes("if entity @e[tag=$tag,nbt={active_effects:[{id:\"agesandtheart:$effect\"}]}]")

    /**
     * Sprints until [isDone], or for as long as a golem could need. It looks for something to fight at random moments, so no
     * fixed time short of that is always enough.
     */
    fun sprintUntil(isDone: () -> Boolean) {
        var sprinted = 0
        while (sprinted < LONG_ENOUGH_TO_FELL_A_ZOMBIE && !isDone()) {
            server.sprint(LOOKED_EVERY)
            sprinted += LOOKED_EVERY
        }
    }

    fun clear(vararg tags: String) = tags.forEach { inWorld("kill @e[tag=$it]") }

    test("a golem fires at a zombie out of its reach until it falls, spending charge") {
        val x = FIRING_X
        field(x)
        inWorld("time set midnight")
        inWorld("summon agesandtheart:astrite_golem $x $Y $Z {Tags:[\"firing_golem\"]}")
        inWorld("summon minecraft:zombie ${x + 10} $Y $Z {NoAI:1b,PersistenceRequired:1b,Tags:[\"laser_target\"]}")
        server.sprint(LONG_ENOUGH_TO_FELL_A_ZOMBIE)
        check(!passes("if entity @e[tag=laser_target]")) { "a zombie ten blocks from a golem was still standing" }
        check(!golemHasCharge("firing_golem", FULL_CHARGE)) { "the golem felled the zombie without spending any charge" }
        inWorld("kill @e[tag=firing_golem]")
    }

    test("a golem fires at a zombie at arm's reach as well as swinging at it") {
        val x = CLOSE_X
        field(x)
        inWorld("time set midnight")
        inWorld("summon agesandtheart:astrite_golem $x $Y $Z {Tags:[\"close_golem\"]}")
        zombie(x + 2, Z, "close_zombie")
        sprintUntil { !golemHasCharge("close_golem", FULL_CHARGE) }
        check(!golemHasCharge("close_golem", FULL_CHARGE)) { "a golem beside a zombie did not fire at it" }
        clear("close_golem", "close_zombie")
    }

    test("a golem forms with a dispersion lens's light in the corners of its shape") {
        val x = LIT_SHAPE_X
        field(x)
        inWorld("setblock $x $Y $Z agesandtheart:astrite_block")
        inWorld("fill ${x - 1} ${Y + 1} $Z ${x + 1} ${Y + 1} $Z agesandtheart:astrite_block")
        inWorld("setblock ${x - 1} $Y $Z agesandtheart:dispersed_light")
        inWorld("setblock ${x + 1} ${Y + 2} $Z agesandtheart:dispersed_light")
        inWorld("setblock $x ${Y + 2} $Z minecraft:carved_pumpkin")
        check(passes("if entity @e[type=agesandtheart:astrite_golem,x=$x,y=$Y,z=$Z,distance=..2]")) {
            "a golem's shape with dispersed light in its corners did not stand up"
        }
        inWorld("kill @e[type=agesandtheart:astrite_golem,x=$x,y=$Y,z=$Z,distance=..2]")
    }

    test("a drained golem refills in sunlight, and not in the dark") {
        val x = REFILLING_X
        field(x)
        inWorld("time set midnight")
        inWorld("summon agesandtheart:astrite_golem $x $Y $Z {laser_charge:0,NoAI:1b,Tags:[\"drained_golem\"]}")
        server.sprint(REFILLING_TICKS)
        check(golemHasCharge("drained_golem", 0)) { "a golem refilled at midnight with no light about it" }
        inWorld("time set noon")
        server.sprint(REFILLING_TICKS)
        check(!golemHasCharge("drained_golem", 0)) { "a golem standing in the noon sun did not refill" }
        inWorld("kill @e[tag=drained_golem]")
    }

    for ((glass, firesThrough) in listOf("glass" to true, "red_stained_glass" to false)) {
        test("a golem ${if (firesThrough) "finds and fires at" else "does not fire at"} a zombie behind $glass") {
            val x = if (firesThrough) THROUGH_GLASS_X else STAINED_GLASS_X
            field(x)
            inWorld("time set midnight")
            inWorld("fill ${x + 4} $Y ${Z - 4} ${x + 4} ${Y + 4} ${Z + 4} minecraft:$glass")
            inWorld("summon agesandtheart:astrite_golem $x $Y $Z {Tags:[\"glazed_golem\"]}")
            zombie(x + 10, Z, "glazed_zombie")
            fun isUntouched() = passes("if entity @e[tag=glazed_zombie,nbt={Health:20.0f}]")
            sprintUntil { !isUntouched() }
            check(isUntouched() != firesThrough) {
                if (firesThrough) "a golem behind clear glass did not shoot the zombie past it"
                else "a golem shot a zombie through stained glass"
            }
            clear("glazed_golem", "glazed_zombie")
        }
    }

    test("a red golem holds twice the charge") {
        val x = RED_X
        coloured(x, "red", "red_golem")
        inWorld("data merge entity @e[tag=red_golem,limit=1] {laser_charge:${FULL_CHARGE * 2}}")
        check(golemHasCharge("red_golem", FULL_CHARGE * 2)) { "a red golem did not hold twice a plain one's charge" }
        clear("red_golem")
    }

    test("an unfocused beam through red glass charges a golem red") {
        val x = CHARGED_RED_X
        field(x)
        inWorld("time set noon")
        inWorld("setblock $x $Y $Z agesandtheart:astrite_collector[facing=east]")
        inWorld("setblock ${x + 2} $Y $Z minecraft:red_stained_glass")
        inWorld("summon agesandtheart:astrite_golem ${x + 5.5} $Y ${Z + 0.5} {laser_charge:0,NoAI:1b,Tags:[\"beamed_golem\"]}")
        server.sprint(REFILLING_TICKS)
        check(passes("if entity @e[tag=beamed_golem,nbt={laser_colour:\"red\"}]")) { "a golem in a red beam was not charged red" }
        check(!golemHasCharge("beamed_golem", 0)) { "a golem in a beam was not charged" }
        clear("beamed_golem")
    }

    test("a charged golem in a beam of another colour turns over to it only as slowly as it would fill from empty") {
        val x = TURNED_X
        field(x)
        inWorld("time set noon")
        inWorld("setblock $x $Y $Z agesandtheart:astrite_collector[facing=east]")
        inWorld("setblock ${x + 2} $Y $Z minecraft:blue_stained_glass")
        inWorld("summon agesandtheart:astrite_golem ${x + 5.5} $Y ${Z + 0.5} {NoAI:1b,Tags:[\"turning_golem\"]}")
        server.sprint(REFILLING_TICKS)
        check(passes("if entity @e[tag=turning_golem,nbt={laser_colour:\"white\"}]")) { "a charged golem turned blue at once" }
        server.sprint(FILLING_FROM_EMPTY_IN_A_BEAM)
        check(passes("if entity @e[tag=turning_golem,nbt={laser_colour:\"blue\",laser_charge:$FULL_CHARGE}]")) {
            "a charged golem in a blue beam was not full and blue once it had had time to fill from empty"
        }
        clear("turning_golem")
    }

    for ((colour, effect) in listOf("cyan" to "immobilized", "magenta" to "confused")) {
        test("a $colour golem turns from a $effect zombie to one that is not") {
            val x = if (colour == "cyan") SECOND_FREEZE_X else SECOND_MUDDLE_X
            coloured(x, colour, "turning_${colour}_golem")
            zombie(x + 10, Z, "turning_${colour}_zombie")
            zombie(x + 10, Z + 3, "turning_${colour}_zombie")
            val unaffected = "@e[tag=turning_${colour}_zombie,nbt=!{active_effects:[{id:\"agesandtheart:$effect\"}]}]"
            sprintUntil { !passes("if entity $unaffected") }
            check(!passes("if entity $unaffected")) { "a $colour golem left a zombie untouched while another was $effect" }
            clear("turning_${colour}_golem", "turning_${colour}_zombie")
        }
    }

    test("an orange shot reaches the zombies about the one it aims at") {
        val x = ORANGE_X
        coloured(x, "orange", "orange_golem")
        zombie(x + 10, Z, "orange_zombie")
        zombie(x + 10, Z + 2, "orange_zombie")
        zombie(x + 10, Z - 2, "orange_zombie")
        sprintUntil { !passes("if entity @e[tag=orange_zombie,nbt={Health:20.0f}]") }
        check(!passes("if entity @e[tag=orange_zombie,nbt={Health:20.0f}]")) { "an orange shot left a zombie by its aim untouched" }
        clear("orange_golem", "orange_zombie")
    }

    test("a cyan shot freezes and a magenta one muddles") {
        coloured(CYAN_X, "cyan", "cyan_golem")
        zombie(CYAN_X + 10, Z, "cyan_zombie")
        sprintUntil { isHurt("cyan_zombie") }
        check(isHurt("cyan_zombie") && has("cyan_zombie", "immobilized")) { "a zombie shot cyan was not frozen" }
        clear("cyan_golem", "cyan_zombie")
        coloured(MAGENTA_X, "magenta", "magenta_golem")
        zombie(MAGENTA_X + 10, Z, "magenta_zombie")
        sprintUntil { isHurt("magenta_zombie") }
        check(isHurt("magenta_zombie") && has("magenta_zombie", "confused")) { "a zombie shot magenta was not muddled" }
        clear("magenta_golem", "magenta_zombie")
    }

    test("a blue shot punts what it reaches far away") {
        val x = BLUE_X
        coloured(x, "blue", "blue_golem")
        inWorld("summon minecraft:zombie ${x + 4} $Y $Z {PersistenceRequired:1b,Tags:[\"punted_zombie\"]}")
        sprintUntil { !passes("positioned $x $Y $Z if entity @e[tag=punted_zombie,distance=..${PUNTED_PAST}]") }
        check(!passes("positioned $x $Y $Z if entity @e[tag=punted_zombie,distance=..${PUNTED_PAST}]")) {
            "a zombie shot blue was still near the golem"
        }
        clear("blue_golem", "punted_zombie")
    }
})

private const val Y = 220
private const val Z = -9400
private const val FIRING_X = -11000
private const val REFILLING_X = -11100
private const val RED_X = -12200
private const val CHARGED_RED_X = -12300
private const val ORANGE_X = -12400
private const val CYAN_X = -12500
private const val MAGENTA_X = -12600
private const val BLUE_X = -12700
private const val TURNED_X = -12800
private const val CLOSE_X = -12900
private const val LIT_SHAPE_X = -13000
private const val SECOND_FREEZE_X = -13100
private const val SECOND_MUDDLE_X = -13200
private const val THROUGH_GLASS_X = -13300
private const val STAINED_GLASS_X = -13400
private const val FULL_CHARGE = 48

/** Four shots at a shot a second, with time to find the zombie and turn to it. */
private const val LONG_ENOUGH_TO_FELL_A_ZOMBIE = 160

/** How many ticks pass between looks at whether a golem has done what is waited for. */
private const val LOOKED_EVERY = 10

/** A plain charge's worth of shots at a shot every two seconds, and a little more. */
private const val FILLING_FROM_EMPTY_IN_A_BEAM = FULL_CHARGE * 40 + 40

/** Further from the golem than a zombie walking toward it could be after a punt. */
private const val PUNTED_PAST = 20

/** Two shots' worth of noon sun, with the light read once a second. */
private const val REFILLING_TICKS = 100
