package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * That an Age on vanilla's rock, and one under vanilla's sky or air, opens: each wears a dimension type only a pack
 * loading can say is there (`RealmPartsCheck` says which).
 */
@Tags(NEEDS_SERVER)
class RealmPartsOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    test("an Age of each of vanilla's worlds, and of a part of one, opens and generates") {
        val written = mapOf(
            "realm_end" to "end age",
            "realm_nether_land" to "nether landmass age",
            "realm_end_land" to "sunless end landmass age",
            "realm_end_sky" to "end sky nether air age",
            "realm_opened_nether" to "overworld sky gentle nether age",
        )
        for ((age, row) in written) {
            server.run("age write $age $row")
            server.run("execute in agesandtheart:$age run forceload add 0 0")
            val said = server.untilPasses("execute in agesandtheart:$age if loaded 0 64 0")
            check(said.startsWith("Test passed")) { "'$row' never generated: $said" }
        }
        val worn = server.ask("list").getAsJsonArray("ages").map { it.asJsonObject }
            .associate { it.get("age").asString.substringAfter(':') to it.get("dimensionType").asString.substringAfter(':') }
        val expected = mapOf(
            "realm_end" to "the_end",
            "realm_nether_land" to "age_lightless_roofed_nether_band",
            "realm_end_land" to "age_lightless_end_band",
            "realm_end_sky" to "age_lightless",
            "realm_opened_nether" to "age",
        )
        for ((age, type) in expected) check(worn[age] == type) { "$age wears ${worn[age]} rather than $type" }
    }
})
