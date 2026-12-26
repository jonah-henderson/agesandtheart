package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.MinecraftRegistries
import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus.resolved
import co.voik.agesandtheart.ShippedCorpus.vocabulary
import co.voik.agesandtheart.age.AgeComposition
import io.kotest.core.annotation.Tags
import co.voik.agesandtheart.worldgen.biome.BiomePreference
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import com.mojang.datafixers.util.Pair
import net.minecraft.core.Holder
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.Climate
import net.minecraft.util.random.WeightedList
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.level.biome.MobSpawnSettings
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList

/**
 * **Describing a thing, against naming it** (world model §3) — what an evocative word may bring into a
 * world, and what it may only ask for more or less of.
 *
 * A vague word reaches dozens of members through tags, and an evocative one's weight is held at a floor
 * rather than dropped (§3.3), so its *faintest* reaches used to arrive as claims of a fifth: read as
 * namings, those were introductions. A beautiful Age came out with an inferno burning at a fifth strength,
 * a ghast in every biome and an ender dragon overhead (Jonah, 2026-09-03).
 *
 * Two rules, and each aspect takes the one that suits what it holds:
 *
 * - Where the biome's own judgment decides what belongs — features, biomes, structures — a description
 *   only bends what is there. `teeming trees` means the trees this biome grows, not all seventy of them.
 * - Where introducing is sound — spawns, because vanilla re-checks every placement, and phenomena, because
 *   nothing is happening to bend — a description brings about only what it asks *more* of.
 *
 * And summoning is naming, whatever the aspect: the Age places the golems, the wither and the dragon
 * itself, and a boss is not an atmosphere.
 */
@Tags(NEEDS_REGISTRIES)
class DescribingCheck : FunSpec({

    fun composed(vararg pages: String): AgeComposition = resolved(SAMPLE_SEED, *pages).composition

    /**
     * What a book puts on a biome's spawn menu **that was not on it** — asked of `Spawns` itself, over a
     * menu with nothing on it, so everything that comes back is an introduction and nothing here restates
     * the rule it is checking.
     */
    fun stocks(vararg pages: String): Set<String> {
        val living = Spawns.livingIn(composed(*pages).optionsFor(Aspect.SPAWNS, 0), vocabulary.spawning)
        val nothingOffered = WeightedList.of<MobSpawnSettings.SpawnerData>(emptyList())
        // **Many places, lit and dark.** A creature declares which light it belongs in, and one that keeps
        // its distance is only ever tried on its own lattice — asked at a single spot under a single
        // brightness, this saw no villager and no monster at all.
        val places = (0..FAR_ENOUGH step A_FEW_CHUNKS).flatMap { away ->
            listOf(BRIGHT_AS_IT_GETS, PITCH_DARK).map { light ->
                Spawns.Situation(BlockPos(away, SOME_HEIGHT, away), skyIsOpen = true, brightness = light)
            }
        }
        return places
            .flatMap { place ->
                MobCategory.entries.flatMap { category -> living.at(null, category, place, nothingOffered).unwrap() }
            }
            .map { BuiltInRegistries.ENTITY_TYPE.getKey(it.value().type()).toString() }
            .toSet()
    }

    fun summons(vararg pages: String): Set<String> =
        Spawns.claimedCreatures(composed(*pages).optionsFor(Aspect.SPAWNS, 0)).map { it.first.toString() }.toSet()

    fun happens(vararg pages: String): Set<String> =
        Phenomena.claimsIn(composed(*pages).optionsFor(Aspect.PHENOMENA, 0)).map(Claim::value).toSet()

    test("a description does not stock a menu with what it asks less of") {
        val stocked = stocks("beautiful", "age")
        val hostile = stocked.filter { it in NOTHING_BEAUTIFUL_ABOUT_THEM }
        check(hostile.isEmpty()) { "a beautiful Age was given $hostile to spawn" }
    }

    test("a description never stocks a menu, and everywhere does") {
        // **More where it lives, never where it does not** (Jonah, 2026-10-16): `teeming monsters` was putting
        // zombie nautiluses and hadalfish on offer in every biome. No biome in the game offers a pillager, which
        // comes by patrols and outposts, so it can only ever arrive as an introduction — which a description no
        // longer makes.
        check("minecraft:pillager" !in stocks("villagers")) {
            "'villagers' put a pillager on the menu: ${stocks("villagers")}"
        }
        check("minecraft:zombie" !in stocks("undead")) { "'undead' stocked a zombie: ${stocks("undead")}" }
        check("minecraft:pillager" in stocks("villagers", "everywhere")) {
            "'villagers everywhere' put nobody on the menu: ${stocks("villagers", "everywhere")}"
        }
    }

    /**
     * **A landform grows nowhere**, so a description can never mean "more of it where it already is" — and
     * the terrain fields read their amount straight off the claim, with no biome in between to bend.
     *
     * `desolate` leans on `#barren`, `agesandtheart:volcano` carries it, and the found-book grammar writes
     * `desolate` into its *frozen* branch — so a snowy Age came out with volcanoes in it (Jonah,
     * 2026-09-17, the Age Tumar). Naming one outright still raises them.
     */
    test("a description raises no landform, however much of it it asks for") {
        fun raises(vararg pages: String) = Volcanoes.amountIn(composed(*pages))
        val desolate = raises("desolate", "age")
        check(desolate == null) { "a desolate Age raised volcanoes at $desolate" }
        val foreboding = raises("foreboding", "age")
        check(foreboding == null) { "a foreboding Age raised volcanoes at $foreboding" }
        // And the word that means them still does, or the fix has taken the feature away instead.
        check(raises("volcanic", "features") != null) { "naming volcanic features no longer raises one" }
    }

    test("summoning takes naming, whatever a query brushed") {
        val admiring = summons("beautiful", "age")
        check(admiring.isEmpty()) { "a beautiful Age summoned $admiring" }
        val dreading = summons("foreboding", "age")
        check(dreading.isEmpty()) { "a foreboding Age summoned $dreading" }
        check("minecraft:ender_dragon" in summons("teeming", "minecraft:ender_dragon")) {
            "naming the dragon outright no longer summons one"
        }
    }

    /** The two phenomena that are seen rather than done — see [co.voik.agesandtheart.age.aspect.Phenomenon]. */
    val SIGHTS = setOf("aurora", "rainbow")

    /** Laid bare, a lean on everything leans some of what it reaches, so whether the weather is among them is drawn. */
    test("a description brings about only the phenomenon it asks more of") {
        fun happensAcrossSeeds(vararg pages: String) = DRAWS.map { seed ->
            Phenomena.claimsIn(resolved(seed, *pages).composition.optionsFor(Aspect.PHENOMENA, 0)).map(Claim::value).toSet()
        }
        val admired = happensAcrossSeeds("beautiful", "age")
        check(admired.any { it.isNotEmpty() }) { "no beautiful Age had any weather at all" }
        check(admired.all { happened -> happened.all { it in SIGHTS } }) { "a beautiful Age was given a hazard: $admired" }
        // **By kind rather than by name.** Which hazards exist is a list that grows — a blizzard joined it
        // in 2026-09-05 and read as a failure here — where the rule that matters is that a dread word
        // reaches hazards and never sights.
        val dreaded = happensAcrossSeeds("foreboding", "age")
        check(dreaded.any { it.isNotEmpty() }) { "no foreboding Age had any weather at all" }
        check(dreaded.none { happened -> SIGHTS.any { it in happened } }) { "a foreboding Age was given something to look at: $dreaded" }
        check(happens("tempest") == setOf("tempest")) { "naming a tempest no longer brings one" }
    }

    /**
     * And the table proves it, which the flags alone cannot: a described preference for a biome the table
     * has never heard of must earn no entries, where a named one is summoned in and given a home.
     */
    test("a described biome from elsewhere is never summoned into the table") {
        val biomes = MinecraftRegistries.worldgen.lookupOrThrow(Registries.BIOME)
        val keyed = MultiNoiseBiomeSourceParameterList.knownPresets()
            .getValue(MultiNoiseBiomeSourceParameterList.Preset.OVERWORLD)
        val table = Climate.ParameterList<Holder<Biome>>(
            keyed.values().map { Pair(it.first, biomes.getOrThrow(it.second) as Holder<Biome>) },
        )
        val from = Identifier.parse("minecraft:crimson_forest")
        fun holds(list: Climate.ParameterList<Holder<Biome>>) =
            list.values().count { it.second.unwrapKey().orElse(null)?.identifier() == from }
        check(holds(table) == 0) { "the overworld already grows $from, so this is checking nothing" }

        fun grownWith(preference: BiomePreference) =
            holds(Climate.ParameterList(BiomePreference.entriesApplied(table.values(), listOf(preference), false, biomes, SAMPLE_SEED)))

        check(grownWith(BiomePreference(from, WANTED, onlyWhereItGrows = true)) == 0) {
            "a description summoned $from into a table that never had it"
        }
        check(grownWith(BiomePreference(from, WANTED)) > 0) {
            "naming $from no longer summons it into a table that lacks it"
        }
    }

    test("a description never introduces a biome, and a naming still does") {
        val preferences = Biomes.preferencesIn(composed("beautiful", "age").optionsFor(Aspect.BIOMES, 0))
        val introduced = preferences.filterNot { it.onlyWhereItGrows }.map { it.biome.toString() }.toSet()
        val admitted = setOf("minecraft:sunflower_plains", "minecraft:jungle", "agesandtheart:palm_beach")
        check(introduced == admitted) {
            "'beautiful' names exactly the three biomes it admits, and introduced $introduced"
        }
        check(preferences.count { it.onlyWhereItGrows } > 1) {
            "'beautiful' reached nothing by query at all, so this is checking nothing"
        }
    }
})

private const val SAMPLE_SEED = 0x5EEDL

/** Enough draws that a lean landing half the time reaches the weather in one of them. */
private val DRAWS = 1L..12L

/** Well clear of the ground, so nothing is refused for standing in rock. */
private const val SOME_HEIGHT = 100

/** Past the widest spacing anything in the corpus keeps, so every lattice is met. */
private const val FAR_ENOUGH = 1024
private const val A_FEW_CHUNKS = 64

private const val BRIGHT_AS_IT_GETS = 15
private const val PITCH_DARK = 0

/** More than the world would have given it, which is what a claim strong enough to introduce asks. */
private const val WANTED = 2.0

/** Creatures a beautiful Age used to be given, every one of them asked for at a fifth. */
private val NOTHING_BEAUTIFUL_ABOUT_THEM = setOf(
    "minecraft:ghast", "minecraft:blaze", "minecraft:ender_dragon", "minecraft:warden",
    "minecraft:creeper", "minecraft:wither",
)
