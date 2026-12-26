package co.voik.agesandtheart.worldgen.biome

import co.voik.agesandtheart.NEEDS_REGISTRIES
import com.mojang.datafixers.util.Pair
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.Holder
import net.minecraft.core.HolderGetter
import net.minecraft.core.HolderOwner
import net.minecraft.core.HolderSet
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.Climate
import java.util.Optional
import kotlin.math.abs

/**
 * What a weight does to the climate table — the half of a population's answer that turns into ground.
 *
 * **A weight is a multiple of what the Age would have grown anyway**, so the two directions are the whole
 * point: above [BiomePreference.ORDINARY] a biome answers for more of the climate cube, below it for less.
 * The second direction is why an entry is *resized where it stands*; adding a narrowed copy beside the
 * original would leave the original covering exactly what it did, and "fewer swamps" would read as no
 * change at all.
 */
@Tags(NEEDS_REGISTRIES)
class BiomeWeightCheck : FunSpec({

    test("a weight above ordinary gives a biome more of the climate cube") {
        val grown = applied(BiomePreference(FAVOURED, ABOVE_ORDINARY))
        check(reachOf(grown, FAVOURED) > reachOf(table(), FAVOURED)) {
            "a mention left the biome answering for ${reachOf(grown, FAVOURED)}, against ${reachOf(table(), FAVOURED)}"
        }
    }

    test("a weight below ordinary takes climate away") {
        val thinned = applied(BiomePreference(FAVOURED, HALF))
        check(reachOf(thinned, FAVOURED) < reachOf(table(), FAVOURED)) {
            "a half weight left the biome answering for ${reachOf(thinned, FAVOURED)}, " +
                "against ${reachOf(table(), FAVOURED)}"
        }
        // But it is still in the world. Being small is what makes a biome rare; being gone is `except`.
        check(entriesFor(thinned, FAVOURED).isNotEmpty()) { "a thinned biome vanished from the table" }
    }

    test("weighed by the strongest, the biomes asked for most keep their climate and none grows") {
        val three = table(FAVOURED, ALSO_FAVOURED, IGNORED)
        val weighed = applied(
            BiomePreference(FAVOURED, STRONGEST),
            BiomePreference(ALSO_FAVOURED, STRONGEST),
            from = three,
            weighsByTheStrongest = true,
        )
        for (biome in listOf(FAVOURED, ALSO_FAVOURED)) {
            check(reachOf(weighed, biome) == reachOf(three, biome)) {
                "$biome, asked for as strongly as any, answered for ${reachOf(weighed, biome)} against ${reachOf(three, biome)}"
            }
        }
    }

    test("weighed by the strongest, every other biome gives up its share in proportion") {
        val three = table(FAVOURED, ALSO_FAVOURED, IGNORED)
        val weighed = applied(
            BiomePreference(FAVOURED, STRONGEST),
            BiomePreference(ALSO_FAVOURED, ABOVE_ORDINARY),
            from = three,
            weighsByTheStrongest = true,
        )
        fun shareOf(biome: Identifier) = reachOf(weighed, biome).toDouble() / reachOf(three, biome)
        val weaker = shareOf(ALSO_FAVOURED)
        val unnamed = shareOf(IGNORED)
        check(abs(weaker - ABOVE_ORDINARY / STRONGEST) < SHARE_TOLERANCE) { "a weight of two against three kept $weaker of its climate" }
        check(abs(unnamed - BiomePreference.ORDINARY / STRONGEST) < SHARE_TOLERANCE) { "an unnamed biome against three kept $unnamed of its climate" }
    }

    test("a biome named takes the land nobody spoke of, but the water and a trace keep their own") {
        val world = Climate.ParameterList(
            entriesAt(FAVOURED, listOf(0.0f)) + entriesAt(IGNORED, List(MANY) { it * ENTRY_STRIDE / MANY }) +
                entriesAt(WATER, listOf(0.1f, 0.2f)),
        )
        val taken = takenBy(world, BiomePreference(FAVOURED, ABOVE_ORDINARY))
        check(entriesFor(taken, WATER).size == 2) { "the water gave up its biome" }
        val leftAsItWas = entriesFor(taken, IGNORED).size
        check(leftAsItWas <= MANY * TRACE_AT_MOST) { "$leftAsItWas of $MANY unnamed entries kept their biome" }
        check(entriesFor(taken, FAVOURED).size == 1 + MANY - leftAsItWas) { "the named biome did not take the rest" }
    }

    test("two biomes named split the land by climate") {
        val world = Climate.ParameterList(
            entriesAt(FAVOURED, listOf(COLD)) + entriesAt(ALSO_FAVOURED, listOf(WARM)) +
                entriesAt(IGNORED, List(MANY) { COLD + NEAR }) + entriesAt(ALSO_IGNORED, List(MANY) { WARM - NEAR }),
        )
        val taken = takenBy(world, BiomePreference(FAVOURED, ABOVE_ORDINARY), BiomePreference(ALSO_FAVOURED, ABOVE_ORDINARY))
        fun temperaturesOf(biome: Identifier) = entriesFor(taken, biome).map { Climate.unquantizeCoord(it.first.temperature().min()) }
        check(temperaturesOf(FAVOURED).all { it < 0.0f }) { "the cold biome took warm land" }
        check(temperaturesOf(ALSO_FAVOURED).all { it > 0.0f }) { "the warm biome took cold land" }
    }

    test("a description, or a biome named for less, takes no land") {
        val described = takenBy(table(), BiomePreference(FAVOURED, ABOVE_ORDINARY, onlyWhereItGrows = true))
        val namedForLess = takenBy(table(), BiomePreference(FAVOURED, HALF))
        for (taken in listOf(described, namedForLess)) {
            check(entriesFor(taken, IGNORED).size == ENTRIES_EACH) { "an unnamed biome lost land to a word that only weighs" }
        }
    }

    test("a biome nobody spoke about is left exactly as it was") {
        val grown = applied(BiomePreference(FAVOURED, ABOVE_ORDINARY))
        // The boxes, not the entries: a standalone holder is equal only to itself, and every table built
        // here builds its own.
        val untouched = entriesFor(grown, IGNORED).map { climateOf(it.first) }
        check(untouched == entriesFor(table(), IGNORED).map { climateOf(it.first) }) {
            "speaking about one biome moved another: $untouched"
        }
    }

    // Vanilla's search keeps the first of two equally near entries, starting from its last answer, so an
    // overlap answered by whatever had been looked up before it.
    test("where boxes overlap, the biome asked for answers, whatever was looked up before") {
        // The unnamed biome first, so a search that keeps the first equal it meets would answer it.
        val grown = applied(BiomePreference(FAVOURED, ABOVE_ORDINARY), from = table(IGNORED, FAVOURED))
        val inBoth = targetAt(0.0f)
        val answers = listOf(0.0f, 0.2f, -0.9f, 0.9f, 0.1f).map { elsewhere ->
            grown.findValue(targetAt(elsewhere))
            grown.findValue(inBoth).unwrapKey().orElse(null)?.identifier()
        }
        check(answers.all { it == FAVOURED }) { "a point inside both biomes' boxes answered $answers" }
    }

    test("except deletes a biome's entries") {
        val struck = applied(BiomePreference(FAVOURED, BiomePreference.STRUCK_OUT))
        check(entriesFor(struck, FAVOURED).isEmpty()) { "'except' left the biome in the table" }
        check(entriesFor(struck, IGNORED).isNotEmpty()) { "'except' took an unnamed biome with it" }
    }

    test("only keeps what was named and nothing else") {
        val singledOut = applied(BiomePreference(FAVOURED, BiomePreference.ORDINARY), keepsOnlyNamed = true)
        check(entriesFor(singledOut, IGNORED).isEmpty()) { "'only' left an unnamed biome standing" }
        check(entriesFor(singledOut, FAVOURED).isNotEmpty()) { "'only' struck out the biome it named" }
    }

    /** A world with nothing in it is not a world, so a narrowing that empties the table is refused. */
    test("a narrowing that would empty the table is refused whole") {
        val nothingLeft = applied(
            BiomePreference(FAVOURED, BiomePreference.STRUCK_OUT),
            BiomePreference(IGNORED, BiomePreference.STRUCK_OUT),
        )
        check(nothingLeft.values().size == table().values().size) {
            "an Age narrowed itself down to ${nothingLeft.values().size} entries"
        }
    }
})

private val FAVOURED = Identifier.withDefaultNamespace("cherry_grove")
private val IGNORED = Identifier.withDefaultNamespace("badlands")
private val ALSO_FAVOURED = Identifier.withDefaultNamespace("dark_forest")
private val ALSO_IGNORED = Identifier.withDefaultNamespace("plains")
private val WATER = Identifier.withDefaultNamespace("river")

/** How many unnamed entries a check of the land taken counts, enough that a trace of them is a share. */
private const val MANY = 200

/** The most of the unnamed land a trace may keep, well over [BiomePreference.TRACE_KEPT] for the draw's spread. */
private const val TRACE_AT_MOST = 0.12

/** A generator weighing by the strongest and letting a biome named take the land. */
private const val TAKING_GENERATOR = 31

private const val COLD = -0.8f
private const val WARM = 0.8f
private const val NEAR = 0.2f

/** Three times what the Age would have grown anyway: the most a word in this check asks for. */
private const val STRONGEST = 3.0

/** How far a share may stray from its proportion for a box's half-width being rounded to whole climate units. */
private const val SHARE_TOLERANCE = 0.01

/** Twice what the Age would have grown anyway — what naming a biome comes to (`claimForMember` in `age/resolution/Populations.kt`). */
private const val ABOVE_ORDINARY = 2.0

/** Half of what the Age would have grown anyway — a biome spoken against rather than struck out. */
private const val HALF = 0.5

private const val ENTRIES_EACH = 3

/** How far apart the sample boxes sit on each axis, so two entries are not the same box twice. */
private const val ENTRY_STRIDE = 0.1f

private const val SAMPLE_HALF_WIDTH = 0.05f

private const val A_SEED = 7L

private fun applied(
    vararg preferences: BiomePreference,
    keepsOnlyNamed: Boolean = false,
    from: Climate.ParameterList<Holder<Biome>> = table(),
    weighsByTheStrongest: Boolean = false,
): Climate.ParameterList<Holder<Biome>> {
    val weighing = BiomeWeighing(byTheStrongest = weighsByTheStrongest, namesTakeTheLand = false)
    return Climate.ParameterList(
        BiomePreference.entriesApplied(from.values(), preferences.toList(), keepsOnlyNamed, NO_BIOMES, A_SEED, weighing = weighing),
    )
}

/** [preferences] applied to [world] with named biomes taking the land, the river standing for the water. */
private fun takenBy(world: Climate.ParameterList<Holder<Biome>>, vararg preferences: BiomePreference): Climate.ParameterList<Holder<Biome>> =
    Climate.ParameterList(
        BiomePreference.entriesApplied(
            world.values(), preferences.toList(), false, NO_BIOMES, A_SEED,
            weighing = BiomeWeighing.ofGenerator(TAKING_GENERATOR), water = setOf(WATER),
        ),
    )

/** One entry of [biome] at each temperature in [temperatures], its other climate the same as every other's. */
private fun entriesAt(biome: Identifier, temperatures: List<Float>): List<Pair<Climate.ParameterPoint, Holder<Biome>>> =
    temperatures.map { temperature ->
        val warmth = Climate.Parameter.span(temperature - SAMPLE_HALF_WIDTH, temperature + SAMPLE_HALF_WIDTH)
        val rest = Climate.Parameter.span(-SAMPLE_HALF_WIDTH, SAMPLE_HALF_WIDTH)
        Pair(Climate.ParameterPoint(warmth, rest, rest, rest, rest, rest, 0L), standaloneHolder(biome))
    }

/**
 * A table of two biomes, three boxes each — enough to tell "resized" from "gone" and from "untouched". The
 * two share their boxes, so every point in one is in the other.
 */
private fun table(vararg biomes: Identifier = arrayOf(FAVOURED, IGNORED)): Climate.ParameterList<Holder<Biome>> =
    Climate.ParameterList(
        biomes.toList().flatMap { biome ->
            (0..<ENTRIES_EACH).map { entry -> Pair(boxAt(entry * ENTRY_STRIDE), standaloneHolder(biome)) }
        },
    )

private fun boxAt(middle: Float): Climate.ParameterPoint {
    val box = Climate.Parameter.span(middle - SAMPLE_HALF_WIDTH, middle + SAMPLE_HALF_WIDTH)
    return Climate.ParameterPoint(box, box, box, box, box, box, 0L)
}

/** A box's six climate parameters, without the offset that only breaks ties. */
private fun climateOf(point: Climate.ParameterPoint) = with(point) {
    listOf(temperature(), humidity(), continentalness(), erosion(), depth(), weirdness())
}

private fun targetAt(value: Float): Climate.TargetPoint {
    val quantized = Climate.quantizeCoord(value)
    return Climate.TargetPoint(quantized, quantized, quantized, quantized, quantized, quantized)
}

private fun entriesFor(table: Climate.ParameterList<Holder<Biome>>, biome: Identifier) =
    table.values().filter { it.second.unwrapKey().orElse(null)?.identifier() == biome }

/** How much of the climate cube a biome answers for — the sum of its boxes' widths on one axis. */
private fun reachOf(table: Climate.ParameterList<Holder<Biome>>, biome: Identifier): Long =
    entriesFor(table, biome).sumOf { it.first.temperature().max() - it.first.temperature().min() }

/**
 * A holder that knows its key and nothing else. Biomes are datapack content, so there is no registry to
 * take a reference from offline — and [BiomePreference.entriesApplied] only ever asks a holder its id.
 */
private fun standaloneHolder(biome: Identifier): Holder<Biome> =
    Holder.Reference.createStandAlone(BIOME_OWNER, ResourceKey.create(Registries.BIOME, biome))

private val BIOME_OWNER = object : HolderOwner<Biome> {}

/** Nothing to look up: every biome these checks name is already in the table. */
private val NO_BIOMES = object : HolderGetter<Biome> {
    override fun get(key: ResourceKey<Biome>): Optional<Holder.Reference<Biome>> = Optional.empty()

    override fun get(tag: TagKey<Biome>): Optional<HolderSet.Named<Biome>> = Optional.empty()
}
