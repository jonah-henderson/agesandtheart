package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/** That an Age opens under its own weather, rather than the overworld's fading away. */
@Tags(NEEDS_SERVER)
class OpeningWeatherOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    afterSpec { server.run("weather clear") }

    test("an Age opened while it rains in the overworld is dry") {
        server.run("weather rain")
        val written = server.run("age write $DRY_AGE 7 plains age")
        check("Created Age" in written) { "not written: $written" }
        val raining = server.run("execute in agesandtheart:$DRY_AGE if predicate $IS_RAINING")
        check(raining.startsWith("Test failed")) { "the Age opened raining: $raining" }
    }
}) {
    private companion object {
        const val DRY_AGE = "openeddry"
        const val IS_RAINING = """{type:"minecraft:weather_check",raining:true}"""
    }
}
