package co.voik.agesandtheart.server

import co.voik.agesandtheart.RUNS_LONG_TAG
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * A village built of a book's own block generates, cats and all. Counting its blocks once spawned a cat of it into
 * chunks not yet made, which hung the generator and the server with it.
 */
@Tags(NEEDS_SERVER)
class VillageCatsOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    fun inAge(age: String, command: String) = server.run("execute in agesandtheart:$age run $command")

    /** How many of [block] stand in the 32-block columns around [x], [z], counted by filling them with glass. */
    fun countOf(age: String, block: String, x: Int, z: Int): Int =
        (COUNTED_FROM..<COUNTED_TO step LAYER).sumOf { bottom ->
            val said = inAge(age, "fill ${x - HALF} $bottom ${z - HALF} ${x + HALF - 1} ${bottom + LAYER - 1} ${z + HALF - 1} minecraft:glass replace $block")
            Regex("""filled (\d+)""").find(said)?.groupValues?.get(1)?.toInt() ?: 0
        }

    /** Where `locate` finds [what] in [age]: a column, its height left to the counting. */
    fun located(age: String, what: String): Pair<Int, Int> {
        val found = inAge(age, "locate $what")
        val (x, z) = Regex("""\[(-?\d+), [^,]+, (-?\d+)]""").find(found)?.destructured ?: error("found no $what: $found")
        return x.toInt() to z.toInt()
    }

    fun generatedAround(age: String, x: Int, z: Int) {
        // A forceload returns once its chunks are generated, decorated and with their structures in.
        inAge(age, "forceload add ${x - REACH} ${z - REACH} ${x + REACH} ${z + REACH}")
    }

    test("a village whose cats stand outside the chunk being decorated still generates").config(tags = setOf(RUNS_LONG_TAG)) {
        // This seed's village has a cat in a piece chunks from its start, which the count of its blocks once
        // spawned and so deadlocked the generator: nothing ever came back.
        server.run("age write bluevillages $CAT_SEED age blue_wool villages structures")
        generatedAround("bluevillages", 0, 0)
        val (x, z) = located("bluevillages", "structure #minecraft:village")
        generatedAround("bluevillages", x, z)
        check(countOf("bluevillages", "#minecraft:wool", x, z) > 0) { "the village at $x, $z had no wool in it" }
    }
})

/** The seed whose village spawned a cat chunks from its start (2026-10-18). */
private const val CAT_SEED = -6446760600093126732L
private const val HALF = 16
private const val REACH = 32
private const val COUNTED_FROM = 40
private const val COUNTED_TO = 168
private const val LAYER = 32
