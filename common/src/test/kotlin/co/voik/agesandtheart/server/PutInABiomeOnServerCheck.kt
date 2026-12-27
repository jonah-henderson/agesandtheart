package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * A thing put in a biome it does not belong to is there, and is found. Where one of vanilla's own tests of where a
 * structure belongs is missed, it is simply not built and a search for it runs out to its full reach on the server
 * thread; where a feature is listed twice in a biome, generation stops without a word.
 */
@Tags(NEEDS_SERVER)
class PutInABiomeOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    test("a village written into the jungle, and a monument into the plains, are found") {
        server.run("age write putvillage 11 only jungle biomes villages in jungle age")
        server.run("age write putmonument 13 only plains biomes ocean_monuments in plains age")
        val village = server.run("execute in agesandtheart:putvillage positioned 0 0 0 run locate structure #minecraft:village")
        check("The nearest" in village) { "no village in the jungle: $village" }
        val monument = server.run("execute in agesandtheart:putmonument positioned 0 0 0 run locate structure minecraft:monument")
        check("The nearest" in monument) { "no monument in the plains: $monument" }
    }

    test("every feature in every biome generates") {
        server.run("age write puteverything 16 features everywhere age")
        val loaded = server.run("execute in agesandtheart:puteverything run forceload add 0 0 15 15")
        check("Marked" in loaded) { "the ground was not generated: $loaded" }
    }
})
