package co.voik.agesandtheart.server

import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import kotlin.math.hypot

/**
 * A arrival into an Age whose book said `arrival` arrives at what it named — on the sea's surface, in a village —
 * rather than where an Age that said nothing puts you. Read off `/age arrival`, which asks what a link asks.
 */
@Tags(NEEDS_SERVER)
class LinkingInOnServerCheck : FunSpec({

    val server = DrivenServer.shared

    fun arrivalIn(age: String, sentence: String): List<Int> {
        server.run("age write $age $SEED $sentence")
        return server.ask("arrival", age).getAsJsonArray("at").map { it.asInt }
    }

    test("an arrival in the sea arrives on its surface, and an arrival in a village somewhere else than the ordinary arrival") {
        val ordinary = arrivalIn(ORDINARY, "age overworld landmass clear sky")
        val (x, y, z) = arrivalIn(AT_SEA, "age overworld landmass arrival in sea clear sky")
        server.run("execute in agesandtheart:$AT_SEA run forceload add $x $z")
        val onWater = server.run("execute in agesandtheart:$AT_SEA run execute if block $x ${y - 1} $z minecraft:water")
        server.run("execute in agesandtheart:$AT_SEA run forceload remove all")
        check(onWater.startsWith("Test passed")) { "an arrival in the sea arrived at $x $y $z, not over water: $onWater" }
        val village = arrivalIn(BY_A_VILLAGE, "age overworld landmass arrival in villages clear sky")
        check(village != ordinary) { "an arrival in a village arrived where the ordinary link does, at $village" }
    }

    test("a mansion named by an arrival stands in an Age of flat meadows and no structures, and is arrived in or beside") {
        fun mansionFrom(age: String, where: String): Double {
            val (x, y, z) = arrivalIn(age, "flat landmass only meadow biomes no structures age arrival $where woodland_mansions")
            val located = server.run("execute in agesandtheart:$age positioned $x $y $z run locate structure minecraft:mansion")
            val at = Regex("""\[(-?\d+), ~, (-?\d+)]""").find(located) ?: error("no mansion stands in $age: $located")
            return hypot(at.groupValues[1].toDouble() - x, at.groupValues[2].toDouble() - z)
        }
        val inside = mansionFrom(IN_A_MANSION, "in")
        check(inside < OF_A_MANSION) { "an arrival in a mansion was $inside blocks from it" }
        val beside = mansionFrom(BY_A_MANSION, "near")
        check(beside > OF_A_MANSION) { "an arrival near a mansion was only $beside blocks from its corner" }
    }

    test("a sea is scooped out for an arrival in one, in dry land and in the void, and lies in an ocean biome") {
        for ((age, land) in listOf(IN_A_MADE_SEA to "gentle landmass empty sea", IN_A_SEA_IN_THE_VOID to "empty landmass empty sea")) {
            val (x, y, z) = arrivalIn(age, "$land age arrival in sea clear sky")
            server.run("execute in agesandtheart:$age run forceload add $x $z")
            val onWater = server.run("execute in agesandtheart:$age run execute if block $x ${y - 1} $z minecraft:water")
            val inOcean = server.run("execute in agesandtheart:$age run execute if biome $x $y $z minecraft:ocean")
            server.run("execute in agesandtheart:$age run forceload remove all")
            check(onWater.startsWith("Test passed") && inOcean.startsWith("Test passed")) { "'$land' arrived at $x $y $z: water $onWater, ocean $inOcean" }
        }
    }

    test("a village and an ancient city an arrival names stand on rock laid for them, over the void and under floating land") {
        val books = listOf(
            OVER_THE_VOID to "empty landmass age arrival in villages",
            UNDER_THE_ISLES to "floating landmass age arrival in ancient_cities",
        )
        for ((age, book) in books) {
            val (x, y, z) = arrivalIn(age, "$book clear sky")
            server.run("execute in agesandtheart:$age run forceload add $x $z")
            val kind = if (age == OVER_THE_VOID) "#minecraft:village" else "minecraft:ancient_city"
            val located = server.run("execute in agesandtheart:$age positioned $x $y $z run locate structure $kind")
            val solid = (y - ROCK_WITHIN..<y).any { at ->
                !server.run("execute in agesandtheart:$age run execute if block $x $at $z minecraft:air").startsWith("Test passed")
            }
            server.run("execute in agesandtheart:$age run forceload remove all")
            check(solid && Regex("""\[(-?\d+), ~, (-?\d+)]""") in located) { "$book: arrived at $x $y $z, located '$located', on rock: $solid" }
        }
    }

    test("an arrival in a landform the book's land is not of arrives by the origin, in its territory") {
        val (x, _, z) = arrivalIn(IN_A_BROUGHT_LANDFORM, "gentle landmass age arrival in cratered landmass clear sky")
        check(hypot(x.toDouble(), z.toDouble()) < BY_THE_ORIGIN) { "the landform brought was arrived in at $x $z" }
    }

    test("an arrival in a cave biome arrives in the open underground, on vanilla's rock and ours, and one in a surface biome on the surface") {
        val surface = arrivalIn(IN_A_JUNGLE, "age overworld landmass arrival in jungle clear sky")[1]
        check(surface >= SURFACE_AT_LEAST) { "an arrival in a jungle arrived at height $surface, under ground" }
        for ((age, landmass) in listOf(IN_A_CAVE to "overworld", IN_A_CAVE_OF_OURS to "gentle")) {
            val (x, y, z) = arrivalIn(age, "age $landmass landmass arrival in lush_caves clear sky")
            check(y < CAVE_DEPTH) { "an arrival in the lush caves under $landmass land arrived at $x $y $z, not under ground" }
            server.run("execute in agesandtheart:$age run forceload add $x $z")
            fun isAir(at: Int) = server.run("execute in agesandtheart:$age run execute if block $x $at $z minecraft:air").startsWith("Test passed")
            val standing = isAir(y) && isAir(y + 1) && !isAir(y - 1)
            server.run("execute in agesandtheart:$age run forceload remove all")
            check(standing) { "an arrival in the lush caves under $landmass land arrived at $x $y $z, with no room to stand there" }
        }
    }
})

private const val SEED = 4786177076396069349L
private const val ORDINARY = "linkplain"
private const val AT_SEA = "linkatsea"
private const val BY_A_VILLAGE = "linkbyvillage"
private const val IN_A_CAVE = "linkinacave"
private const val IN_A_CAVE_OF_OURS = "linkinacaveofours"
private const val IN_A_JUNGLE = "linkinajungle"
private const val IN_A_MANSION = "linkinamansion"
private const val BY_A_MANSION = "linkbyamansion"
private const val IN_A_MADE_SEA = "linkinamadesea"
private const val IN_A_SEA_IN_THE_VOID = "linkinavoidsea"
private const val OVER_THE_VOID = "linkoverthevoid"
private const val UNDER_THE_ISLES = "linkundertheisles"
private const val IN_A_BROUGHT_LANDFORM = "linkinalandform"

/** How far under an arrival there is something to stand on. */
private const val ROCK_WITHIN = 4
private const val BY_THE_ORIGIN = 64.0

/** How far from the block a mansion is located by its first room reaches. */
private const val OF_A_MANSION = 24.0

/** Below the lowest an ordinary surface goes, and above it. */
private const val CAVE_DEPTH = 50
private const val SURFACE_AT_LEAST = 60
