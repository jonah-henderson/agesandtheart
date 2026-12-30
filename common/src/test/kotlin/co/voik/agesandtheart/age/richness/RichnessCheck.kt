package co.voik.agesandtheart.age.richness

import co.voik.agesandtheart.MinecraftRegistries
import co.voik.agesandtheart.ShippedCorpus
import co.voik.agesandtheart.age.Instability
import co.voik.agesandtheart.age.Ladder
import co.voik.agesandtheart.age.Manifestation
import co.voik.agesandtheart.age.Showing
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.SpendingSetting
import co.voik.agesandtheart.age.cataclysm.ImpactPhase
import co.voik.agesandtheart.age.cataclysm.ImpactTimeline
import co.voik.agesandtheart.age.word.DerivedTags
import co.voik.agesandtheart.worldgen.feature.FeatureShape
import io.kotest.core.spec.style.FunSpec
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey

/** That riches are scored as the shipped table says, and buy what a server owner was promised. */
class RichnessCheck : FunSpec({

    MinecraftRegistries.ensureStoodUp()
    val table = RichnessTable.load(MinecraftRegistries.shippedData())

    val placed = object : Richness.Placed {
        private val features = MinecraftRegistries.worldgen.lookupOrThrow(Registries.PLACED_FEATURE)
        override fun blocksOf(feature: String): List<Identifier> =
            features.get(ResourceKey.create(Registries.PLACED_FEATURE, Identifier.parse(feature)))
                .map { DerivedTags.blocksPlacedBy(it.value(), MinecraftRegistries.worldgen) }.orElse(emptyList())
        override val grown = features.listElements().toList().mapNotNull { Richness.Grown.of(it, MinecraftRegistries.worldgen) }
    }

    fun pointsFor(sentence: String, scored: List<String> = emptyList(), seed: Long = 7L): Int {
        val composition = ShippedCorpus.resolved(seed, *sentence.split(" ").toTypedArray()).composition
        return Richness.pointsOf(composition, seed, table.uses, BlockWorths(table, BlockWorths.read(scored, table)), placed)
    }

    test("an ordinary Age has no riches") {
        for (seed in 1L..20L) check(pointsFor("age", seed = seed) == 0) { "an empty book scored ${pointsFor("age", seed = seed)} at $seed" }
    }

    test("land of a block scored one collapses the Age, however short the book and however little of the land it is") {
        for (book in listOf("iron_block landmass age", "diamond_block landmass age", "iron_block hills and stone canyon landmass age")) {
            check(pointsFor(book) >= Richness.COLLAPSES_AT) { "'$book' scored ${pointsFor(book)}" }
        }
        check(pointsFor("lapis_block landmass age") in 700..800) { "land of lapis scored ${pointsFor("lapis_block landmass age")}" }
    }

    test("an owner's score is over the pack's") {
        check(pointsFor("iron_block landmass age", listOf("iron = 0")) == 0) { "iron at nought still counted" }
        check(pointsFor("iron_block landmass age", listOf("minecraft:iron = 0")) == 0) { "minecraft:iron at nought still counted" }
        val scarce = pointsFor("coal_ore age", listOf("minecraft:coal_ore = 1000"))
        check(scarce >= Richness.COLLAPSES_AT) { "a block at a thousand, named, scored $scarce" }
    }

    test("more of what already grows, or bigger, counts, and a sea nobody wrote does not") {
        val diamonds = listOf("minecraft:diamond_ore = 1000", "minecraft:amethyst_block = 1000")
        for (book in listOf("colossal age", "teeming geodes age")) {
            check(pointsFor(book, diamonds) >= Richness.COLLAPSES_AT) { "'$book' scored ${pointsFor(book, diamonds)}" }
        }
        check(pointsFor("age", listOf("minecraft:water = 1000")) == 0) { "the world's own sea counted" }
    }

    test("a configured line is a name and a score, and nothing else is one") {
        check(BlockWorths.readLine("#c:ores/tin = 0.5") == ("#c:ores/tin" to 0.5))
        for (bad in listOf("iron", "iron = lots", "= 3", "iron = -1", "Not A Block = 1")) {
            check(BlockWorths.readLine(bad) == null) { "'$bad' was read as ${BlockWorths.readLine(bad)}" }
        }
    }

    test("a configured block is the same with its namespace or without, and a material goes by its name") {
        val lines = listOf("iron_block = 2", "minecraft:gold = 3", "#c:ores/tin = 4")
        val read = BlockWorths.read(lines, table)
        check(read == mapOf("minecraft:iron_block" to 2.0, "gold" to 3.0, "#c:ores/tin" to 4.0)) { "read as $read" }
    }

    test("short of collapse riches buy up to everything else, and at collapse the whole of it") {
        val ladders = Manifestation.entries.associateWith(Ladder::ordinaryFor)
        val whole = SpendingSetting(emptyMap(), Showing.entries.toSet())
        fun boughtAt(points: Int) = Spending.of(Instability(emptyList(), pages = 2, richness = points), 3L, ladders, whole)
        fun stepsAt(points: Int) = Manifestation.entries.sumOf(boughtAt(points)::bought)
        val others = Manifestation.entries.filter { it != Manifestation.COLLAPSE }
        val onSale = others.sumOf { manifestation -> ladders.getValue(manifestation).dials.values.sumOf { it.most } }
        check(stepsAt(100) == 0) { "a little ore bought ${stepsAt(100)} steps" }
        check(stepsAt(300) < stepsAt(600) && stepsAt(600) < stepsAt(900)) { "more riches bought no more" }
        // What one manifestation shuts out of another is all that is left unbought.
        check(stepsAt(999) > onSale * 0.75) { "${stepsAt(999)} of $onSale steps bought just short of collapse" }
        check(boughtAt(999).bought(Manifestation.COLLAPSE) == 0) { "an Age short of collapse collapsed" }
        check(boughtAt(1_000).reach(Manifestation.COLLAPSE) == 1.0) { "a collapse was not bought in full" }
    }

    test("a strike comes exactly as long after it begins as asked, however short") {
        for (ticks in listOf(0, 40, 600, 72_000)) {
            val strike = ImpactTimeline.PROTOTYPE.strikingAfter(ticks).startOf(ImpactPhase.TRAVEL)
            check(strike == ticks) { "asked for $ticks ticks, it strikes after $strike" }
        }
    }
})
