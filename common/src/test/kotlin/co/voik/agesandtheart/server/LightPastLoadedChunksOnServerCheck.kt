package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe

/**
 * Light through chunks nobody has loaded (`optics/LevelLight`): a capacitor's light relayed by four emitters to a receiver
 * 120 blocks off, of which only the receiver stays loaded. It stays lit, what it takes is the capacitor's once that loads
 * again, nothing drains while no part of the line is loaded, and a relay taken out puts it out.
 */
@Tags(NEEDS_SERVER)
class LightPastLoadedChunksOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    fun inWorld(command: String) = server.run("execute in minecraft:overworld run $command")

    fun passes(test: String) = inWorld("execute $test").startsWith("Test passed")

    fun isLoaded(x: Int) = passes("if loaded $x $Y $Z")

    fun set(x: Int, block: String) = inWorld("setblock $x $Y $Z $block")

    fun isLit() = passes("if block $RECEIVER $Y $Z agesandtheart:astrite_receiver[powered=true]")

    fun told(x: Int) = inWorld("age optics $x $Y $Z")

    fun load(from: Int, to: Int = from) {
        inWorld("forceload add $from $Z $to $Z")
        server.waitUntil("$from to $to loading") { isLoaded(from) && isLoaded(to) }
        server.sprint(SETTLING_TICKS)
    }

    fun unload(from: Int, to: Int = from) {
        inWorld("forceload remove $from $Z $to $Z")
        server.waitUntil("$from unloading") { !isLoaded(from) && "remembered: nothing" !in told(from) }
        server.sprint(SETTLING_TICKS)
    }

    /** The last whole number [said] gives. */
    fun numberIn(said: String): Int = Regex("\\d+").findAll(said).lastOrNull()?.value?.toInt() ?: error("no number in: $said")

    fun storedLoaded(): Int = numberIn(inWorld("data get block $CAPACITOR $Y $Z stored"))

    fun storedAway(): Int = numberIn(told(CAPACITOR).substringAfter("left with ", "").substringBefore(" since"))

    test("a receiver stays lit by a line unloaded but for itself, out of the store it draws on") {
        load(CAPACITOR, RECEIVER)
        inWorld("fill $CAPACITOR $Y $Z $RECEIVER $Y $Z minecraft:air")
        set(CAPACITOR, "agesandtheart:astrite_capacitor[facing=west]{stored:$FULL_STORE}")
        set(CAPACITOR + 1, "agesandtheart:astrite_conduit")
        for (emitter in EMITTERS) set(emitter, "agesandtheart:astrite_emitter[facing=east]")
        set(RECEIVER, "agesandtheart:astrite_receiver[facing=west]")
        server.sprint(SETTLING_TICKS)
        isLit() shouldBe true

        unload(CAPACITOR, RECEIVER - CHUNK)
        isLit() shouldBe true
        val before = storedAway()
        server.sprint(DRAINING_TICKS)
        isLit() shouldBe true
        isLoaded(CAPACITOR) shouldBe false
        before - storedAway() shouldBeInRange DRAINED
    }

    test("the store it drew on is the capacitor's when it loads again") {
        val left = storedAway()
        load(CAPACITOR)
        storedLoaded() shouldBeLessThan left + 1
        unload(CAPACITOR)
        isLit() shouldBe true
    }

    test("nothing drains while no part of it is loaded") {
        inWorld("forceload remove $RECEIVER $Z")
        server.waitUntil("the receiver unloading") { !isLoaded(RECEIVER) }
        server.sprint(SETTLING_TICKS)
        val before = storedAway()
        server.sprint(DRAINING_TICKS)
        storedAway() shouldBe before
        load(RECEIVER)
        isLit() shouldBe true
    }

    test("a relay taken out of it while the rest is unloaded puts it out") {
        load(EMITTERS[2])
        set(EMITTERS[2], "minecraft:air")
        unload(EMITTERS[2])
        isLit() shouldBe false
    }
}) {
    private companion object {
        const val Y = 180
        const val Z = 3600
        const val CHUNK = 16

        /** The first block of a chunk. */
        const val CAPACITOR = 3600
        val EMITTERS = listOf(2, 32, 62, 92).map { CAPACITOR + it }
        const val RECEIVER = CAPACITOR + 120
        const val FULL_STORE = 120_000
        const val SETTLING_TICKS = 40
        const val DRAINING_TICKS = 200

        /** A full light for as many ticks, with a few either way for those between asking. */
        val DRAINED = 100 * (DRAINING_TICKS - 5)..100 * (DRAINING_TICKS + 60)
    }
}
