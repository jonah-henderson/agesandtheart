package co.voik.agesandtheart.age.aspect

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.util.valueproviders.UniformInt
import co.voik.agesandtheart.NEEDS_REGISTRIES
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import net.minecraft.util.random.Weighted
import net.minecraft.util.random.WeightedList
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.level.biome.MobSpawnSettings

/**
 * What a sentence does to the creatures a biome offers.
 *
 * `Spawns.livingIn` is a pure function of the claims and the list vanilla resolved, which is the whole
 * reason it can be checked here at all — the seam itself is an override on the generator, and only a
 * running world could exercise that.
 */
@Tags(NEEDS_REGISTRIES)
class SpawnsCheck : FunSpec({

    test("an empty underground offers no monster under the rock, and the open ground and the other passes as ever") {
        val living = Spawns.livingIn(Options(mapOf(Spawns.NONE_BELOW.name to listOf("true"))))
        fun offered(category: MobCategory, skyIsOpen: Boolean) =
            living.at(null, category, Spawns.Situation(BlockPos.ZERO, skyIsOpen, ANY_LIGHT_WILL_DO), aMeadow()).unwrap()
        check(offered(MobCategory.MONSTER, skyIsOpen = false).isEmpty()) { "monsters were offered under the rock" }
        check(offered(MobCategory.MONSTER, skyIsOpen = true).isNotEmpty()) { "monsters were struck from the open ground too" }
        check(offered(MobCategory.CREATURE, skyIsOpen = false).isNotEmpty()) { "creatures were struck from under the rock" }
    }

    test("varied inhabitants are every creature there is, each as likely as the next, struck ones still struck") {
        val options = Options(mapOf(Spawns.VARIETY.name to listOf("1.0..1.0"), Spawns.LIVES.name to listOf("minecraft:wolf[except]")))
        val joining = listOf(EntityTypes.SPIDER, EntityTypes.FOX, EntityTypes.WOLF, EntityTypes.RABBIT, EntityTypes.GOAT, EntityTypes.LLAMA)
            .map { MobSpawnSettings.SpawnerData(it, UniformInt.of(1, 1)) }
        val varied = Spawns.livingIn(options, joiningFrom = { _, _ -> joining })
            .at(null, MobCategory.MONSTER, Spawns.Situation(BlockPos.ZERO, true, ANY_LIGHT_WILL_DO), aMeadow()).unwrap()
        fun weightOf(kind: String) = varied.firstOrNull { BuiltInRegistries.ENTITY_TYPE.getKey(it.value().type()).path == kind }?.weight()
        val weights = varied.map { it.weight() }.toSet()
        check(weights.size == 1) { "the creatures were not all as likely: $varied" }
        check(listOf("fox", "rabbit", "goat", "llama").all { weightOf(it) != null }) { "not every creature joined: $varied" }
        check(weightOf("wolf") == null) { "a struck creature joined: $varied" }
        check(varied.count { BuiltInRegistries.ENTITY_TYPE.getKey(it.value().type()).path == "spider" } == 1) { "a spider joined twice" }
        val empty = Spawns.livingIn(options, joiningFrom = { _, _ -> joining })
            .at(null, MobCategory.MONSTER, Spawns.Situation(BlockPos.ZERO, true, ANY_LIGHT_WILL_DO), WeightedList.of())
        check(empty.unwrap().isEmpty()) { "an empty list was filled" }
    }

    test("a creature in herds arrives as many together as its herd, and every other as it would have") {
        val options = Options(mapOf(Spawns.HERD.name to listOf("1.0..1.0[for=minecraft:zombie]")))
        val herded = Spawns.livingIn(options).at(null, MobCategory.MONSTER, Spawns.Situation(BlockPos.ZERO, false, ANY_LIGHT_WILL_DO), aMeadow())
        fun countOf(kind: String): IntRange {
            val count = herded.unwrap().first { BuiltInRegistries.ENTITY_TYPE.getKey(it.value().type()).path == kind }.value().count()
            return count.minInclusive()..count.maxInclusive()
        }
        check(countOf("zombie") == 8..10) { "a colossal herd of zombies came ${countOf("zombie")} at a time" }
        check(countOf("spider") == 4..4) { "a spider nobody herded came ${countOf("spider")} at a time" }
        check(Spawns.herdSize(-1.0) == 2..2 && Spawns.herdSize(0.0) == 4..6 && Spawns.herdSize(0.5) == 6..8) { "the herd sizes moved" }
    }

    test("silence leaves the biome's own creatures alone") {
        val offered = aMeadow()
        check(narrowedBy("", offered) === offered) { "an Age that said nothing rebuilt the list anyway" }
    }

    test("a structure's own list and its biome's are each narrowed, asked for by turns") {
        val living = Spawns.livingIn(Options(mapOf(Spawns.LIVES.name to listOf("minecraft:zombie[except]"))))
        val meadow = aMeadow()
        val structure = WeightedList.of(meadow.unwrap().filter { it.value().type() != EntityTypes.COW })
        fun left(offered: WeightedList<MobSpawnSettings.SpawnerData>) =
            kinds(living.at(null, MobCategory.MONSTER, Spawns.Situation(BlockPos.ZERO, true, ANY_LIGHT_WILL_DO), offered))
        repeat(2) {
            check(left(meadow) == listOf("cow", "sheep", "spider")) { "the biome's list came out as ${left(meadow)}" }
            check(left(structure) == listOf("sheep", "spider")) { "the structure's list came out as ${left(structure)}" }
        }
    }

    test("except strikes one out and leaves the rest") {
        val narrowed = narrowedBy("minecraft:zombie[except]")
        check(kinds(narrowed) == listOf("cow", "sheep", "spider")) { "'except zombie' left ${kinds(narrowed)}" }
    }

    /**
     * **A creature one word named and another struck out stays struck out** — removals apply last.
     *
     * `narrowed` dropped it and `added` put it straight back at the weight it was asked for, because one
     * walked what survives and the other walked what was *wanted* without asking what was struck. Adding a
     * creature the world never offered is what made the second walk possible at all, and it arrived without
     * the rule the first had always had.
     */
    test("a creature both named and excepted is left out") {
        val narrowed = narrowedBy("minecraft:zombie,minecraft:zombie[except]", category = MobCategory.MONSTER)
        check("zombie" !in kinds(narrowed)) { "'zombie except zombie' left ${kinds(narrowed)}" }
    }

    test("only keeps what was named and nothing else") {
        val narrowed = narrowedBy("minecraft:zombie[only]")
        check(kinds(narrowed) == listOf("zombie")) { "'only zombie' left ${kinds(narrowed)}" }
    }

    /** A rung is how *often*, which for a creature is the weight it is drawn at. */
    test("a rung weighs a creature more heavily") {
        val narrowed = narrowedBy("minecraft:cow[amount=4]")
        val cow = narrowed.unwrap().first { it.value().type() == EntityTypes.COW }
        val ordinary = aMeadow().unwrap().first { it.value().type() == EntityTypes.COW }
        check(cow.weight() == ordinary.weight() * FOUR_TIMES) {
            "asking for four times the cows gave weight ${cow.weight()} against ${ordinary.weight()}"
        }
        check(kinds(narrowed).size == kinds(aMeadow()).size) { "weighing one creature dropped another" }
    }

    /** And it never weighs one to nothing, since an entry at zero would simply never be drawn. */
    test("a faint rung still leaves a creature drawable") {
        val narrowed = narrowedBy("minecraft:cow[amount=0.01]")
        val cow = narrowed.unwrap().first { it.value().type() == EntityTypes.COW }
        check(cow.weight() >= 1) { "a scarce cow came out at weight ${cow.weight()}, which is never drawn" }
    }
})

private const val FOUR_TIMES = 4

/**
 * What a biome offers before anybody writes anything: two creatures and two monsters, weighted as vanilla
 * weights them. Shared with `SpawningCheck`.
 */
internal fun aMeadow(): WeightedList<MobSpawnSettings.SpawnerData> {
    return WeightedList.of(
        Weighted(MobSpawnSettings.SpawnerData(EntityTypes.COW, UniformInt.of(4, 4)), 8),
        Weighted(MobSpawnSettings.SpawnerData(EntityTypes.SHEEP, UniformInt.of(4, 4)), 12),
        Weighted(MobSpawnSettings.SpawnerData(EntityTypes.ZOMBIE, UniformInt.of(4, 4)), 95),
        Weighted(MobSpawnSettings.SpawnerData(EntityTypes.SPIDER, UniformInt.of(4, 4)), 100),
    )
}

/**
 * The list [claims] leaves, where a claim is spelled as a recipe holds it.
 *
 * Asked of the **creature** pass with the sky closed, which is what the meadow below holds and what keeps
 * these properties about narrowing: adding a creature the list lacks is a question about the pass and the
 * position, and `SpawningCheck` asks it.
 */
private fun narrowedBy(
    claims: String,
    offered: WeightedList<MobSpawnSettings.SpawnerData> = aMeadow(),
    category: MobCategory = MobCategory.CREATURE,
    skyIsOpen: Boolean = false,
): WeightedList<MobSpawnSettings.SpawnerData> {
    val options = Options(mapOf(Spawns.LIVES.name to claims.split(",").filter(String::isNotBlank)))
    // Null for the biome: nothing here scopes a claim to one with `in <biome>`.
    return Spawns.livingIn(options)
        .at(null, category, Spawns.Situation(BlockPos.ZERO, skyIsOpen, ANY_LIGHT_WILL_DO), offered)
}

private fun kinds(list: WeightedList<MobSpawnSettings.SpawnerData>): List<String> =
    list.unwrap().map { BuiltInRegistries.ENTITY_TYPE.getKey(it.value().type()).path }.sorted()

/** Nothing in this spec judges a creature by the light, so any answer serves. */
private const val ANY_LIGHT_WILL_DO = 0
