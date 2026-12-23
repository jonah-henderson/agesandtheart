package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * An underground written under vanilla's overworld is built there: `none` takes vanilla's noise caves out, and the
 * great halls hollow the rock where its caves would have been. Sampled around one large cave of this seed's. And a rock
 * of two blocks is laid as both.
 */
@Tags(NEEDS_SERVER)
class VanillaUndergroundOnServerCheck : FunSpec({
    val server = DrivenServer.shared

    /** The open air in a band of rock around [CAVE_X], [CAVE_Z] in the Age composed with [underground]. */
    fun openAirUnder(underground: String): Int {
        val age = "vanillaunder$underground".replace("_", "")
        val composed = server.run("age compose $age 11 landmass=overworld sea=minecraft:water rock=solid underground=$underground")
        check("Created Age" in composed) { "the Age was not composed: $composed" }
        fun inAge(command: String) = server.run("execute in agesandtheart:$age run $command")
        inAge("forceload add $CAVE_X $CAVE_Z ${CAVE_X + ACROSS - 1} ${CAVE_Z + ACROSS - 1}")
        val corners = (0..<ACROSS step FILL).flatMap { x -> (0..<ACROSS step FILL).map { z -> CAVE_X + x to CAVE_Z + z } }
        return corners.sumOf { (x, z) ->
            BAND.chunked(FILL).sumOf { layers ->
                val filled = inAge(
                    "fill $x ${layers.first()} $z ${x + FILL - 1} ${layers.last()} ${z + FILL - 1} minecraft:glass replace minecraft:air",
                )
                FILLED.find(filled)?.groupValues?.get(1)?.toInt() ?: 0
            }
        }
    }

    test("no underground leaves vanilla's rock without its caves, and great halls hollow it") {
        val caves = openAirUnder("noise_caves")
        val none = openAirUnder("none")
        val halls = openAirUnder("great_halls")
        check(none * NONE_AT_MOST < caves) { "with no underground $none blocks were open, against $caves with vanilla's caves" }
        check(halls > caves * HALLS_AT_LEAST) { "the great halls opened $halls blocks, against vanilla's caves' $caves" }
    }

    test("a rock of two blocks on vanilla's overworld is both of them, not only the first") {
        val composed = server.run(
            "age compose vanillamingled 11 landmass=overworld landmass.stone=minecraft:andesite,minecraft:granite " +
                "sea=minecraft:water rock=solid underground=none",
        )
        check("Created Age" in composed) { "the Age was not composed: $composed" }
        fun countOf(block: String): Int {
            val said = server.run(
                "execute in agesandtheart:vanillamingled run fill $AWAY $BAND_BOTTOM $AWAY ${AWAY + CHUNK - 1} $BAND_TOP ${AWAY + CHUNK - 1} " +
                    "minecraft:glass replace minecraft:$block",
            )
            return FILLED.find(said)?.groupValues?.get(1)?.toInt() ?: 0
        }
        server.run("execute in agesandtheart:vanillamingled run forceload add $AWAY $AWAY")
        val andesite = countOf("andesite")
        val granite = countOf("granite")
        check(andesite > SOME_OF_IT && granite > SOME_OF_IT) { "andesite $andesite, granite $granite" }
    }
})

/**
 * A corner of the ground around a large cave of this seed's, and how far it reaches: chunks side by side, which generate
 * together, where the same number apart would each bring its neighbours with it.
 */
private const val CAVE_X = 3136
private const val CAVE_Z = 1024
private const val ACROSS = 64

/** The most blocks across that one `fill` takes, cubed. */
private const val FILL = 32

/** Away from the origin, where a structure stands in this seed. */
private const val AWAY = 1024
private const val CHUNK = 16

/** Deep under any ground, and under the halls' ceiling. */
private const val BAND_BOTTOM = -50
private const val BAND_TOP = 0
private val BAND = (BAND_BOTTOM..BAND_TOP).toList()

/**
 * What is left open with no underground is vanilla's structures and underground features, a geode or a lava lake: 9,700
 * blocks here, against 33,700 with vanilla's caves (2026-12-23). The halls open most of the band.
 */
private const val NONE_AT_MOST = 2
private const val HALLS_AT_LEAST = 4

/** A share of one chunk's band any mingled block takes, however the mingling falls. */
private const val SOME_OF_IT = 1000

private val FILLED = Regex("filled (\\d+)")
