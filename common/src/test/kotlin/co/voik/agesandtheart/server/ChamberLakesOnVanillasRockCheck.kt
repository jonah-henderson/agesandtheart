package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * That vanilla's water table, told an underground on vanilla's rock (`OverlaidWaterTable`), keeps the chamber's own lakes
 * whole through vanilla's carving and lays none of vanilla's water or lava in the chamber.
 */
@Tags(NEEDS_SERVER)
class ChamberLakesOnVanillasRockCheck : FunSpec({
    val server = DrivenServer.shared

    test("a cave through a chamber's lake on vanilla's rock leaves the lake whole") {
        server.run("age write vanillalakes $LAKE_SEED age chambered underground green algae")
        server.run("execute in agesandtheart:vanillalakes run forceload add -48 80 -38 88")
        val dry = LAKE.filterNot { y -> "passed" in server.run("execute in agesandtheart:vanillalakes if block -43 $y 84 minecraft:water") }
        check(dry.isEmpty()) { "the lake stood dry under (-43, 84) at y=$dry" }
    }

    test("vanilla's carving lays no water or lava in a chamber's open air") {
        server.run("age write vanillapools $POOLS_SEED age chambered underground")
        server.run("execute in agesandtheart:vanillapools run forceload add 96 -104 120 -80")
        val lava = "passed" in server.run("execute in agesandtheart:vanillapools if block 105 -24 -94 minecraft:lava")
        val water = "passed" in server.run("execute in agesandtheart:vanillapools if block 108 -11 -86 minecraft:water")
        check(!lava) { "a cave's lava hung in the chamber at (105, -24, -94)" }
        check(!water) { "a cave's water hung under the chamber's roof at (108, -11, -86)" }
    }
}) {
    private companion object {
        /** A cave runs through the chamber's lake under (-43, 84). */
        const val LAKE_SEED = -4846092010930367354L
        val LAKE = -41..-35

        /** Vanilla's caves cross the chamber near (108, -91), where the aquifer stands lava at y -24 and water under the roof. */
        const val POOLS_SEED = -8256953306032669750L
    }
}
