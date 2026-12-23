package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

/**
 * A level's optics as they are remembered where nothing is loaded (`optics/OpticsMap`), read with `/age optics`: an unlit
 * line over four chunks runs the same once they have all unloaded, each block with what it held, and one chunk of it
 * changed on its own afterwards changes the line.
 */
@Tags(NEEDS_SERVER)
class OpticsMapOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    fun inWorld(command: String) = server.run("execute in minecraft:overworld run $command")

    fun isLoaded(x: Int, z: Int) = inWorld("execute if loaded $x $Y $z").startsWith("Test passed")

    fun set(x: Int, z: Int, block: String) = inWorld("setblock $x $Y $z $block")

    fun load(x: Int, z: Int) {
        inWorld("forceload add $x $z")
        server.waitUntil("$x $z loading") { isLoaded(x, z) }
    }

    fun told(x: Int, z: Int) = inWorld("age optics $x $Y $z")

    /** Waited for by what is then remembered, since a chunk is given up some time before it is unloaded, and never in a sprint. */
    fun unload(vararg places: Pair<Int, Int>, isRemembered: () -> Boolean) {
        for ((x, z) in places) inWorld("forceload remove $x $z")
        server.waitUntil("the line unloading") { places.none { (x, z) -> isLoaded(x, z) } && isRemembered() }
    }

    val emitter = X + 2 to Z
    val corner = X + 20 to Z
    val receiver = X + 20 to Z - 10

    /** In a chunk of its own, over the border from the emitter's, so it is waited for as they are. */
    val capacitor = X + 2 to Z - 1
    val line = arrayOf(emitter, corner, receiver, capacitor)

    test("an unlit line runs the same once unloaded, each block with what it held") {
        for ((x, z) in line) load(x, z)
        inWorld("fill $X $Y ${Z - 12} ${X + 22} $Y $Z minecraft:air")
        set(emitter.first, emitter.second, "agesandtheart:astrite_emitter[facing=east]{crystal:\"red\"}")
        set(X + 10, Z, "minecraft:blue_stained_glass")
        set(corner.first, corner.second, "agesandtheart:astrite_reflector[mirror=north_west]")
        set(receiver.first, receiver.second, "agesandtheart:astrite_receiver[facing=south]")
        set(capacitor.first, capacitor.second, "agesandtheart:astrite_capacitor[facing=east]{stored:1234}")
        server.sprint(SETTLING_TICKS)
        val end = "ends against: ${receiver.first} $Y ${receiver.second}"
        told(emitter.first, emitter.second) shouldContain end

        unload(*line) { line.none { (x, z) -> "remembered: nothing" in told(x, z) } }
        val unloaded = told(emitter.first, emitter.second)
        unloaded shouldContain "not loaded"
        unloaded shouldContain end
        unloaded shouldContain "crystal=RED"
        told(X + 10, Z) shouldContain "blue_stained_glass"
        told(capacitor.first, capacitor.second) shouldContain "stored=1234"
        isLoaded(emitter.first, emitter.second) shouldBe false
    }

    test("a chunk of it changed while the rest is unloaded changes the line") {
        load(corner.first, corner.second)
        set(X + 18, Z, "minecraft:dirt")
        unload(corner) { "stone" in told(X + 18, Z) }
        told(emitter.first, emitter.second) shouldContain "ends against: ${X + 18} $Y $Z"
    }
}) {
    private companion object {
        const val Y = 180

        /** The first corner of a chunk on each axis. */
        const val X = 3200
        const val Z = 3200
        const val SETTLING_TICKS = 30
    }
}
