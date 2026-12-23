package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * That a grinder and a pulper work only with what they need beside them, and what they make of it.
 *
 * On a server because the recipes are datapack JSON and the stations' neighbours are real blocks. Each
 * station is built high over its own forceloaded chunk, loaded through `item replace` as a player's
 * right-click would, and the clock sprinted past one run.
 */
@Tags(NEEDS_SERVER)
class StationOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    fun at(x: Int) = "$x $STATION_Y 0"

    fun build(x: Int, station: String, vararg neighbours: Pair<Int, String>) {
        server.run("forceload add $x 0")
        // A sprint is over in a moment, and a station whose chunk is not ticking yet would sit through all of it.
        server.waitUntil("the chunk of the $station at $x loading") { server.run("execute if loaded ${at(x)}").startsWith("Test passed") }
        server.run("setblock ${at(x)} agesandtheart:$station")
        for ((offset, block) in neighbours) server.run("setblock $x $STATION_Y $offset $block")
    }

    fun load(x: Int, item: String, count: Int = 1) {
        server.run("item replace block ${at(x)} container.${INPUT_SLOT} with $item $count")
    }

    fun runPastOneRun() = server.sprint(SPRINTED_TICKS)

    fun contents(x: Int): String = server.run("data get block ${at(x)} Items")

    fun isInState(x: Int, station: String, activity: String): Boolean =
        server.run("execute if block ${at(x)} agesandtheart:$station[activity=$activity]").startsWith("Test passed")

    test("a grinder with arc crystal and a grindstone beside it grinds a deretheni stone to nine dust") {
        build(GRINDER_X, "grinder", 1 to "agesandtheart:arc_crystal_block", -1 to "minecraft:grindstone")
        load(GRINDER_X, "agesandtheart:pitchstone")
        runPastOneRun()
        val held = contents(GRINDER_X)
        check("agesandtheart:pitchstone_dust" in held && "count: 9" in held) { "the grinder holds: $held" }
    }

    test("a grinder without its grindstone stalls, and says so in its block state") {
        build(STALLED_GRINDER_X, "grinder", 1 to "agesandtheart:arc_crystal_block")
        load(STALLED_GRINDER_X, "agesandtheart:scorched_temperstone")
        runPastOneRun()
        val held = contents(STALLED_GRINDER_X)
        check("minecraft:gunpowder" !in held) { "a grinder with no grindstone made gunpowder: $held" }
        check(isInState(STALLED_GRINDER_X, "grinder", "stalled")) { "the grinder is not showing as stalled" }
    }

    test("a pulper pulps a stripped log and drains a level of its cauldron") {
        build(
            PULPER_X,
            "pulper",
            1 to "agesandtheart:arc_crystal_block",
            -1 to "minecraft:water_cauldron[level=3]",
        )
        load(PULPER_X, "minecraft:stripped_oak_log")
        runPastOneRun()
        val held = contents(PULPER_X)
        check("agesandtheart:pulp" in held && "count: 2" in held) { "the pulper holds: $held" }
        val drained = server.run("execute if block $PULPER_X $STATION_Y -1 minecraft:water_cauldron[level=2]")
        check(drained.startsWith("Test passed")) { "the cauldron was not drained by one level: $drained" }
    }

    test("a grinder grinds coal and charcoal alike to one soot each") {
        for ((x, fuel) in listOf(COAL_GRINDER_X to "minecraft:coal", CHARCOAL_GRINDER_X to "minecraft:charcoal")) {
            build(x, "grinder", 1 to "agesandtheart:arc_crystal_block", -1 to "minecraft:grindstone")
            load(x, fuel)
        }
        runPastOneRun()
        for (x in listOf(COAL_GRINDER_X, CHARCOAL_GRINDER_X)) {
            val held = contents(x)
            check("agesandtheart:soot" in held && "count: 1" in held) { "the grinder at $x holds: $held" }
        }
    }

    test("a supercharged grinder works twice as fast, and its first run takes one charge for nine") {
        val supercharged = "agesandtheart:arc_crystal_block[charge=$FULL_CHARGE]"
        build(SUPERCHARGED_GRINDER_X, "grinder", 1 to supercharged, -1 to "minecraft:grindstone")
        build(PLAIN_GRINDER_X, "grinder", 1 to "agesandtheart:arc_crystal_block", -1 to "minecraft:grindstone")
        load(SUPERCHARGED_GRINDER_X, "agesandtheart:pitchstone", count = 2)
        load(PLAIN_GRINDER_X, "agesandtheart:pitchstone", count = 2)
        server.sprint(PAST_TWO_FAST_RUNS)
        val fast = contents(SUPERCHARGED_GRINDER_X)
        val plain = contents(PLAIN_GRINDER_X)
        check("count: ${2 * DUST_A_RUN}" in fast) { "the supercharged grinder did not finish two runs: $fast" }
        check("count: $DUST_A_RUN" in plain) { "the plain grinder did not finish exactly one run: $plain" }
        val spent = server.run("execute if block $SUPERCHARGED_GRINDER_X $STATION_Y 1 agesandtheart:arc_crystal_block[charge=${FULL_CHARGE - 1}]")
        check(spent.startsWith("Test passed")) { "the crystal did not give up exactly one charge: $spent" }
    }

    test("crystal wired to a grinder through bare copper supercharges it and pays for it; through weathered copper it does nothing") {
        val supercharged = "agesandtheart:arc_crystal_block[charge=$FULL_CHARGE]"
        build(WIRED_GRINDER_X, "grinder", 1 to "minecraft:copper_block", 2 to supercharged, -1 to "minecraft:grindstone")
        build(WEATHERED_GRINDER_X, "grinder", 1 to "minecraft:weathered_copper", 2 to supercharged, -1 to "minecraft:grindstone")
        load(WIRED_GRINDER_X, "agesandtheart:pitchstone", count = 2)
        load(WEATHERED_GRINDER_X, "agesandtheart:pitchstone", count = 2)
        server.sprint(PAST_TWO_FAST_RUNS)
        val wired = contents(WIRED_GRINDER_X)
        check("count: ${2 * DUST_A_RUN}" in wired) { "the grinder wired through copper did not finish two runs: $wired" }
        val spent = server.run("execute if block $WIRED_GRINDER_X $STATION_Y 2 agesandtheart:arc_crystal_block[charge=${FULL_CHARGE - 1}]")
        check(spent.startsWith("Test passed")) { "the wired crystal did not give up exactly one charge: $spent" }
        check(isInState(WEATHERED_GRINDER_X, "grinder", "stalled")) { "the grinder behind weathered copper is not stalled" }
    }

    test("crystal wired to a grinder through copper bars, or a copper chain along it, powers it") {
        val crystal = "agesandtheart:arc_crystal_block"
        build(BARRED_GRINDER_X, "grinder", 1 to "minecraft:copper_bars", 2 to crystal, -1 to "minecraft:grindstone")
        build(CHAINED_GRINDER_X, "grinder", 1 to "minecraft:copper_chain[axis=z]", 2 to crystal, -1 to "minecraft:grindstone")
        load(BARRED_GRINDER_X, "agesandtheart:pitchstone")
        load(CHAINED_GRINDER_X, "agesandtheart:pitchstone")
        runPastOneRun()
        val barred = contents(BARRED_GRINDER_X)
        val chained = contents(CHAINED_GRINDER_X)
        check("count: $DUST_A_RUN" in barred) { "the grinder wired through copper bars did not run: $barred" }
        check("count: $DUST_A_RUN" in chained) { "the grinder wired through a copper chain did not run: $chained" }
    }

    test("a cut copper slab carries crystal's power to a grinder, and a copper golem statue, touching only its floor, none") {
        val crystal = "agesandtheart:arc_crystal_block"
        build(SLABBED_GRINDER_X, "grinder", 1 to "minecraft:cut_copper_slab", 2 to crystal, -1 to "minecraft:grindstone")
        build(STATUED_GRINDER_X, "grinder", 1 to "minecraft:copper_golem_statue", 2 to crystal, -1 to "minecraft:grindstone")
        load(SLABBED_GRINDER_X, "agesandtheart:pitchstone")
        load(STATUED_GRINDER_X, "agesandtheart:pitchstone")
        runPastOneRun()
        val slabbed = contents(SLABBED_GRINDER_X)
        check("count: $DUST_A_RUN" in slabbed) { "the grinder wired through a slab did not run: $slabbed" }
        check(isInState(STATUED_GRINDER_X, "grinder", "stalled")) { "the grinder behind a golem statue is not stalled" }
    }

    test("a hopper feeds a station only what it can work, and a hopper under it takes the result") {
        build(HOPPERED_X, "grinder", 1 to "agesandtheart:arc_crystal_block", -1 to "minecraft:grindstone")
        val above = "$HOPPERED_X ${STATION_Y + 1} 0"
        val below = "$HOPPERED_X ${STATION_Y - 1} 0"
        server.run("setblock $above minecraft:hopper[facing=down]")
        server.run("setblock $below minecraft:hopper[facing=down]")
        server.run("item replace block $above container.0 with minecraft:dirt")
        server.run("item replace block $above container.1 with agesandtheart:pitchstone")
        runPastOneRun()
        val leftAbove = server.run("data get block $above Items")
        val collectedBelow = server.run("data get block $below Items")
        check("minecraft:dirt" in leftAbove) { "the dirt left the hopper, so the grinder took it: $leftAbove" }
        check("agesandtheart:pitchstone_dust" in collectedBelow) { "nothing reached the lower hopper: $collectedBelow" }
    }

    test("a run wears the grinder's grindstone by one, and its last run breaks it") {
        build(
            WEARING_GRINDER_X,
            "grinder",
            1 to "agesandtheart:arc_crystal_block",
            -1 to "minecraft:grindstone[wear=$PART_WORN]",
        )
        build(
            LAST_RUN_GRINDER_X,
            "grinder",
            1 to "agesandtheart:arc_crystal_block",
            -1 to "minecraft:grindstone[wear=$ONE_RUN_LEFT]",
        )
        load(WEARING_GRINDER_X, "agesandtheart:pitchstone")
        load(LAST_RUN_GRINDER_X, "agesandtheart:pitchstone")
        runPastOneRun()
        val worn = server.run("execute if block $WEARING_GRINDER_X $STATION_Y -1 minecraft:grindstone[wear=$ONE_RUN_LEFT]")
        check(worn.startsWith("Test passed")) { "the grindstone did not wear by one run: $worn" }
        val broken = server.run("execute if block $LAST_RUN_GRINDER_X $STATION_Y -1 minecraft:air")
        check(broken.startsWith("Test passed")) { "the grindstone outlasted its last run: $broken" }
    }

    test("a worn grindstone keeps its wear when broken, and an unworn one carries none") {
        server.run("forceload add $BROKEN_GRINDSTONE_X 0 $LOOT_CHEST_X 0")
        server.run("setblock $BROKEN_GRINDSTONE_X $STATION_Y 0 minecraft:grindstone[wear=$PART_WORN]")
        server.run("setblock $UNWORN_GRINDSTONE_X $STATION_Y 0 minecraft:grindstone")
        server.run("setblock ${at(LOOT_CHEST_X)} minecraft:chest")
        server.run("loot replace block ${at(LOOT_CHEST_X)} container.0 mine $BROKEN_GRINDSTONE_X $STATION_Y 0")
        server.run("loot replace block ${at(LOOT_CHEST_X)} container.1 mine $UNWORN_GRINDSTONE_X $STATION_Y 0")
        val worn = server.run("data get block ${at(LOOT_CHEST_X)} Items[0]")
        val unworn = server.run("data get block ${at(LOOT_CHEST_X)} Items[1]")
        check("wear: \"$PART_WORN\"" in worn) { "the worn grindstone dropped without its wear: $worn" }
        check("minecraft:grindstone" in unworn && "block_state" !in unworn) { "the unworn grindstone dropped as: $unworn" }
    }
}) {
    private companion object {
        const val STATION_Y = 200
        const val GRINDER_X = 2
        const val STALLED_GRINDER_X = 5
        const val PULPER_X = 8
        const val HOPPERED_X = 11
        const val COAL_GRINDER_X = 14
        const val CHARCOAL_GRINDER_X = 17
        const val WEARING_GRINDER_X = 20
        const val LAST_RUN_GRINDER_X = 23
        const val BROKEN_GRINDSTONE_X = 26
        const val UNWORN_GRINDSTONE_X = 28
        const val LOOT_CHEST_X = 30
        const val SUPERCHARGED_GRINDER_X = 33
        const val PLAIN_GRINDER_X = 36
        const val WIRED_GRINDER_X = 39
        const val WEATHERED_GRINDER_X = 42
        const val BARRED_GRINDER_X = 45
        const val SLABBED_GRINDER_X = 48
        const val STATUED_GRINDER_X = 51
        const val CHAINED_GRINDER_X = 54

        const val FULL_CHARGE = 9
        const val DUST_A_RUN = 9

        /** Two of a grinder's 200-tick runs at double pace, with the ten ticks it may take to notice the charge. */
        const val PAST_TWO_FAST_RUNS = 230

        /** Two short of a grindstone's 128 runs, and one short. */
        const val PART_WORN = 126
        const val ONE_RUN_LEFT = 127
        const val INPUT_SLOT = 0

        /** Past the pulper's 300-tick run, with room to spare. */
        const val SPRINTED_TICKS = 400
    }
}
