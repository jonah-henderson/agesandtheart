package co.voik.agesandtheart.worldgen.biome

import co.voik.agesandtheart.Constants
import com.mojang.datafixers.util.Pair
import net.minecraft.core.Holder
import net.minecraft.core.HolderGetter
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.Identifier
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.Climate
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import kotlin.math.abs

/**
 * What an Age was told to grow, applied to vanilla's climate-to-biome table (design §3.2, §8). Naming a biome
 * adds it if absent and, where named biomes take the land, hands it the land nobody spoke of; a description weighs.
 *
 * **Weighting happens in climate space rather than by carving out regions**, so a named biome still lands
 * where it belongs — cherry groves in mild bands, a summoned nether biome where the overworld climate most
 * resembles the nether. It also makes exclusion correct: **removing a biome is deleting its entries**,
 * after which vanilla's nearest-neighbour search fills the gap with what is climatically adjacent, so a
 * world without swamps gets more marsh-adjacent forest rather than a hole.
 */
data class BiomePreference(
    val biome: Identifier,
    val weight: Double,
    /**
     * Whether this may only reweigh a biome the table already has — a **description** rather than a naming
     * (`Claim.onlyWhereItGrows`).
     *
     * An evocative word reaches dozens of biomes through tags and means more or fewer of the ones this Age
     * grows. Read as namings, its weakest reaches were *introductions*: `beautiful` put basalt deltas and
     * the deep dark into an Age at a fifth strength, having asked for less of both (Jonah, 2026-09-03).
     */
    val onlyWhereItGrows: Boolean = false,
) {
    /**
     * How much of the world this biome should have **against what it would have had anyway** — so
     * [ORDINARY] leaves it alone, twice that gives it twice the climate to answer for, and half that
     * halves it. At or below zero it goes, removal sharing the field rather than carrying a flag, which
     * is what made `except` a parser change.
     */
    val removes: Boolean get() = weight <= 0.0

    companion object {
        /** As much of the world as this Age was going to give it regardless. */
        const val ORDINARY = 1.0

        /**
         * How little of the world a word may push a biome down to without striking it out. An evocative
         * word tilts and never removes (§3.3), so its floor is here rather than at zero.
         */
        const val LEAST_KEPT = 0.2

        /** What `except` is worth — see [removes], and why removal shares the field rather than a flag. */
        const val STRUCK_OUT = 0.0

        /**
         * [table] with every preference applied. Removals resolve first, so `except` beats a mention of the
         * same biome whatever order the writer said them in. [keepsOnlyNamed] is `only`: everything
         * unnamed goes, and a mention among the survivors still widens. [homes] are where the biomes of ours
         * that declare one belong ([BiomeHome]).
         *
         * [weighing] is which of these the generator does. **By the strongest**: every weight is taken against the
         * strongest asked for, so that biome keeps the climate it had and every other, the unnamed among them, gives
         * up its share. Taken as they stand, weights over [ORDINARY] widen boxes over one another, and each overlap
         * goes wholly to the strongest, the first by name among equals.
         *
         * **Names taking the land**: a biome named more than [ORDINARY] (a naming, not a description) takes it. Every
         * land entry nobody spoke of becomes whichever named biome is nearest it in temperature and humidity, so two
         * named biomes split the land by climate, and only a trace of the rest ([TRACE_KEPT]) stays as it was. What
         * is in [water] keeps its own, so seas, rivers and beaches stand.
         */
        fun applied(
            table: Climate.ParameterList<Holder<Biome>>,
            preferences: List<BiomePreference>,
            keepsOnlyNamed: Boolean,
            biomes: HolderGetter<Biome>,
            seed: Long,
            homes: Map<Identifier, BiomeHome> = emptyMap(),
            weighing: BiomeWeighing = BiomeWeighing.AS_FIRST_WRITTEN,
            water: Set<Identifier> = emptySet(),
        ): Climate.ParameterList<Holder<Biome>> {
            val entries = entriesApplied(table.values(), preferences, keepsOnlyNamed, biomes, seed, homes, weighing, water)
            return if (entries === table.values()) table else Climate.ParameterList(entries)
        }

        /**
         * The same over a table's entries alone, for what only counts them. A [Climate.ParameterList] grows a tree to be
         * searched as it is made, which over the overworld's thousands of entries costs more than all of this does.
         */
        fun entriesApplied(
            table: List<Pair<Climate.ParameterPoint, Holder<Biome>>>,
            preferences: List<BiomePreference>,
            keepsOnlyNamed: Boolean,
            biomes: HolderGetter<Biome>,
            seed: Long,
            homes: Map<Identifier, BiomeHome> = emptyMap(),
            weighing: BiomeWeighing = BiomeWeighing.AS_FIRST_WRITTEN,
            water: Set<Identifier> = emptySet(),
        ): List<Pair<Climate.ParameterPoint, Holder<Biome>>> {
            if (preferences.isEmpty() && !keepsOnlyNamed) return table
            val named = preferences.filterNot { it.removes }.map { it.biome }.toSet()
            val removed = preferences.filter { it.removes }.map { it.biome }.toSet()
            val strongest = if (weighing.byTheStrongest) strongestOf(preferences) else ORDINARY
            val weighed = preferences.map { if (it.removes) it else it.copy(weight = it.weight / strongest) }
            val weights = weighed.filterNot { it.removes }.associate { it.biome to it.weight }
            val unnamedWeight = ORDINARY / strongest
            val survives = { entry: Pair<Climate.ParameterPoint, Holder<Biome>> ->
                val id = idOf(entry.second)
                val struckOut = id in removed
                val leftOutOfAnOnly = keepsOnlyNamed && id !in named
                !struckOut && !leftOutOfAnOnly
            }
            // **Add first, restrict second — and that order is the whole of expressing "only this biome".**
            //
            // It used to be the other way round, and the bug it caused is worth keeping written down. `only`
            // filtered vanilla's table and *then* additions were anchored against whatever survived, so naming a
            // biome the table has no entry for — a datapack biome, a nether or End one — emptied it, tripped the
            // guard below, and threw the whole narrowing away. An Age asking for "only spire_barrens" silently got
            // vanilla's twenty-two biomes, complete with their decoration. That is precisely §3.3's silent drop,
            // and it hid behind a warning nobody reads.
            //
            // Anchoring additions against the **unfiltered** table instead makes one mechanism cover everything
            // (Jonah: *"eventually just subsets of biomes too, we need to be able to express all"*):
            //   - `only spire_barrens` → it is added, then everything else is dropped: one biome everywhere.
            //   - `only ocean beach`   → a subset, as before.
            //   - `spire_barrens`      → added to vanilla's table and mingled with it.
            //   - `except desert`      → struck out, as before.
            // The additions are what `entriesFor` earns a biome, including a synthetic climate point for one the
            // table has never heard of — which is exactly why it must see the full table to place it.
            // **Scaled where they stand, not added beside.** A wider box is a biome answering more of the
            // climate cube and a narrower one is it answering less, and only the second needs the entry
            // *replaced*: adding a shrunken copy beside the original leaves the original covering exactly
            // what it did, so "fewer swamps" would read as no change at all.
            val standing = table.map { entry ->
                val weight = weights[idOf(entry.second)] ?: unnamedWeight
                if (weight == ORDINARY) entry else Pair(entry.first.scaledBy(weight), entry.second)
            }
            val alreadyHere = table.mapNotNull { idOf(it.second) }.toSet()
            // **A description brings nothing in** — see [BiomePreference.onlyWhereItGrows]. It has already
            // done its work above, scaling wherever the biome stands; there is nothing here for it.
            val introduces = { preference: BiomePreference ->
                !preference.removes && !preference.onlyWhereItGrows && preference.biome !in alreadyHere
            }
            val added = weighed.filter(introduces)
                .flatMap { preference -> entriesFor(preference, table, biomes, seed, homes[preference.biome]) }
            val takers = preferences.filter { !it.removes && !it.onlyWhereItGrows && it.weight > ORDINARY }.map { it.biome }.toSet()
            val landTaken = if (weighing.namesTakeTheLand && takers.isNotEmpty()) {
                val spokenOf = preferences.map { it.biome }.toSet()
                takenByTheNamed(table, standing, added, takers, spokenOf + water, seed)
            } else {
                standing
            }
            val kept = (landTaken + added).filter(survives)
            if (kept.isEmpty()) {
                // Still reachable: every biome struck out by `except`, or an `only` naming nothing at all. A world
                // with nothing in it is not a world, so the narrowing is refused wholesale rather than leaving a
                // table that cannot answer a query.
                Constants.LOG.warn("An Age narrowed its biomes down to none; the narrowing is ignored")
                return table
            }
            return rankedWhereTheyOverlap(kept, weighed, alreadyHere)
        }

        /**
         * [standing] with every entry not in [leftAlone] handed to the nearest of [takers] in temperature and humidity,
         * [added] counted among their entries, save a [TRACE_KEPT] share drawn from [seed] that stays as it was. A
         * handed entry keeps the box it had in the [original] table, unshrunk by any weighing.
         */
        private fun takenByTheNamed(
            original: List<Pair<Climate.ParameterPoint, Holder<Biome>>>,
            standing: List<Pair<Climate.ParameterPoint, Holder<Biome>>>,
            added: List<Pair<Climate.ParameterPoint, Holder<Biome>>>,
            takers: Set<Identifier>,
            leftAlone: Set<Identifier>,
            seed: Long,
        ): List<Pair<Climate.ParameterPoint, Holder<Biome>>> {
            val takersEntries = (standing + added).filter { idOf(it.second) in takers }
            if (takersEntries.isEmpty()) return standing
            fun nearestTaker(box: Climate.ParameterPoint): Holder<Biome> =
                takersEntries.minBy { climateDistance(box, it.first) }.second
            val trace = XoroshiroRandomSource(seed xor TRACE_SALT)
            return standing.zip(original) { entry, originalEntry ->
                val originalBox = originalEntry.first
                val isLeftAlone = idOf(entry.second).let { it == null || it in leftAlone }
                val staysAsTrace = trace.nextDouble() < TRACE_KEPT
                if (isLeftAlone || staysAsTrace) entry else Pair(originalBox, nearestTaker(originalBox))
            }
        }

        /** How far apart two boxes' middles are in temperature and humidity, the climate a biome is chosen by. */
        private fun climateDistance(first: Climate.ParameterPoint, second: Climate.ParameterPoint): Double {
            fun middleOf(parameter: Climate.Parameter) = (parameter.min() + parameter.max()) / 2.0
            val warmer = middleOf(first.temperature()) - middleOf(second.temperature())
            val wetter = middleOf(first.humidity()) - middleOf(second.humidity())
            return warmer * warmer + wetter * wetter
        }

        /** How much of the land nobody spoke of keeps its own biome when named biomes take the rest. */
        const val TRACE_KEPT = 0.05

        private const val TRACE_SALT = 0x54_52_41_43_45L

        /** The strongest weight asked for, or [ORDINARY] where none is over it, so a table only ever loses climate. */
        private fun strongestOf(preferences: List<BiomePreference>): Double =
            preferences.filterNot { it.removes }.maxOfOrNull { it.weight }?.coerceAtLeast(ORDINARY) ?: ORDINARY

        /**
         * [entries] with an offset by how strongly each biome was asked for, so where a widened or introduced
         * box overlaps another, **the biome asked for answers, and always the same one**.
         *
         * A point inside two boxes is at distance nought from both, and vanilla's search keeps whichever it
         * met first, starting from the last answer it gave on that thread — so a column in an overlap read
         * as either biome depending on what had been looked up before it. The offset is added to every
         * distance, so a step of one quantized unit decides a tie and moves nothing else measurably.
         */
        private fun rankedWhereTheyOverlap(
            entries: List<Pair<Climate.ParameterPoint, Holder<Biome>>>,
            preferences: List<BiomePreference>,
            alreadyHere: Set<Identifier>,
        ): List<Pair<Climate.ParameterPoint, Holder<Biome>>> {
            fun claimsMoreClimate(preference: BiomePreference) =
                !preference.removes && (preference.weight > ORDINARY || preference.biome !in alreadyHere)
            val strongestFirst = preferences.filter(::claimsMoreClimate)
                .sortedWith(compareByDescending<BiomePreference> { it.weight }.thenBy { it.biome.toString() })
                .map { it.biome }
                .distinct()
            val rankOf = strongestFirst.withIndex().associate { (rank, biome) -> biome to rank.toLong() }
            val everyOtherRank = strongestFirst.size.toLong()
            return entries.map { entry ->
                val rank = rankOf[idOf(entry.second)] ?: everyOtherRank
                Pair(entry.first.offsetBy(rank * TIE_STEP), entry.second)
            }
        }

        private fun Climate.ParameterPoint.offsetBy(extra: Long) = Climate.ParameterPoint(
            temperature(), humidity(), continentalness(), erosion(), depth(), weirdness(), offset() + extra,
        )

        /**
         * The entries a biome the table has **never heard of** earns — everything already in it is scaled
         * where it stands instead. A biome of ours that declares a [home] is put there. Any other gets seeded
         * homes among climates this table already reaches ([homesFor]), so it lands somewhere arbitrary but
         * *stable*.
         *
         * The count is **normalised against how much of the table a native biome holds**: vanilla's
         * overworld list carries ~60 points for cherry grove and the nether list carries **one** for
         * crimson forest, so a flat multiplier leaves a summoned biome invisible or world-swallowing.
         */
        private fun entriesFor(
            preference: BiomePreference,
            table: List<Pair<Climate.ParameterPoint, Holder<Biome>>>,
            biomes: HolderGetter<Biome>,
            seed: Long,
            home: BiomeHome?,
        ): List<Pair<Climate.ParameterPoint, Holder<Biome>>> {
            val holder = biomes.get(ResourceKey.create(Registries.BIOME, preference.biome)).orElse(null)
                ?: run {
                    Constants.LOG.warn("An Age asked for biome '{}', which this pack does not have", preference.biome)
                    return emptyList()
                }
            // A biome that says where it belongs goes there, and none of what follows applies to it.
            if (home != null) return home.at(preference.weight).map { box -> Pair(box, holder) }
            // A biome from elsewhere is given a home in climate this world actually reaches, and its own
            // dimension's coordinates are deliberately not used.
            //
            // Two censuses were needed to see why. A nether biome's parameters describe *the Nether's*
            // climate field, and reusing them here assumes the two spaces are comparable — they are not, so
            // the point lands wherever those numbers happen to fall in ours, which is usually somewhere the
            // noise never visits. Worse, its home preset gives one point where a native biome has dozens, so
            // even a well-placed entry loses to seven thousand neighbours. Both censuses showed a summoned
            // biome changing the world not at all.
            //
            // So: anchor on entries already in the table, which are reachable by construction, and take
            // enough of them to compete. End biomes reach this path too and always did — they have no
            // climate anywhere, and it turns out neither does anything else, in any sense that helps.
            val homes = homesFor(preference.biome, table, seed)
            val halfWidth = quantized(BORROWED_HALF_WIDTH * preference.weight)
            return homes.map { point -> Pair(point.grownTo(halfWidth), holder) }
        }

        /**
         * Where to put a biome that has no climate anywhere — End biomes, and mod biomes placed by wrapping
         * the source rather than extending the parameter list.
         *
         * **Anchored on a climate the world actually reaches**, never drawn uniformly: the six parameters
         * are noise, so a world's values cluster on a small part of the cube and a uniform point lands
         * where the noise never goes — the biome then exists in the table and nowhere in the ground, which
         * a census caught for `end_highlands`.
         */
        private fun homesFor(
            biome: Identifier,
            table: List<Pair<Climate.ParameterPoint, Holder<Biome>>>,
            seed: Long,
        ): List<Climate.ParameterPoint> {
            // Surface entries only. The table is mostly *cave* biomes by count, and an anchor taken from
            // those carries their depth — a third census caught a summoned biome sitting at depth 1.0,
            // which no surface sample can ever reach, so it existed in the table and nowhere anybody walks.
            val atSurface = table.filter { it.first.depth().min() <= SURFACE_DEPTH }
            val homes = atSurface.ifEmpty { table }
            val random = XoroshiroRandomSource(seed xor (biome.hashCode().toLong() * BIOME_MIXER))
            // Several, clustered around one anchor rather than scattered: a biome should arrive as a *place*
            // somewhere in the world, not as confetti through every climate it happens to be nearest to.
            val anchor = random.nextInt(homes.size)
            return (0..<HOMES_FOR_A_BORROWED_BIOME).map { step ->
                homes[(anchor + step * HOME_STRIDE) % homes.size].first
            }
        }

        /** Every axis widened to the same half-width about its own middle, leaving depth alone. */
        private fun Climate.ParameterPoint.grownTo(halfWidth: Long) = Climate.ParameterPoint(
            temperature().grownTo(halfWidth),
            humidity().grownTo(halfWidth),
            continentalness().grownTo(halfWidth),
            erosion().grownTo(halfWidth),
            depth(),
            weirdness().grownTo(halfWidth),
            offset(),
        )

        private fun Climate.Parameter.grownTo(halfWidth: Long): Climate.Parameter {
            val middle = (min() + max()) / 2
            return Climate.Parameter(middle - halfWidth, middle + halfWidth)
        }

        private fun quantized(climateUnits: Double): Long = Climate.quantizeCoord(climateUnits.toFloat())

        /**
         * One climate box resized about its own middle — wider for a biome asked for, narrower for one
         * spoken against. `depth` is left alone, being the one parameter an Age answers for itself
         * ([ClimateDepth]): resizing it would let a surface biome claim the rock below, or a cave biome
         * the surface. `continentalness` is left alone for the same reason across the shore: widened, a
         * favoured land biome claims the coast and the open sea, and an island has no beach or ocean left.
         */
        private fun Climate.ParameterPoint.scaledBy(weight: Double) = Climate.ParameterPoint(
            temperature().scaledBy(weight),
            humidity().scaledBy(weight),
            continentalness(),
            erosion().scaledBy(weight),
            depth(),
            weirdness().scaledBy(weight),
            offset(),
        )

        /**
         * How wide a niche a biome borrowed from another dimension (or invented for one with no climate)
         * is given, in climate units either side of its centre, before its weight scales it.
         */
        private const val BORROWED_HALF_WIDTH = 0.10

        /**
         * How many climate points a biome from elsewhere is given. A native biome holds dozens, so one
         * entry is invisible however wide its box — `/age biomes` is the only honest way to set this.
         */
        private const val HOMES_FOR_A_BORROWED_BIOME = 96

        /** Spacing between borrowed homes in the table, so they are neighbours rather than one spot. */
        private const val HOME_STRIDE = 7

        /** Depth at or below which an entry is one you can stand on rather than one you have to dig to. */
        private val SURFACE_DEPTH = Climate.quantizeCoord(0.1f)

        private const val BIOME_MIXER = -0x61c8_8646_80b5_83ebL

        /** One quantized climate unit: the least offset that tells two entries apart. */
        private const val TIE_STEP = 1L

        private fun idOf(biome: Holder<Biome>): Identifier? = biome.unwrapKey().orElse(null)?.identifier()
    }
}

/**
 * One climate interval resized about its own middle. A box never closes to nothing, however faint the claim:
 * the table is searched by nearest neighbour, so a biome with a point in it is still somewhere's answer —
 * being *small* is what makes it rare, and being absent is what `except` is for.
 *
 * Shared with [BiomeHome], which resizes only some of a box's axes.
 */
internal fun Climate.Parameter.scaledBy(weight: Double): Climate.Parameter {
    val middle = (min() + max()) / 2
    val half = abs(max() - min()) / 2
    val resized = (half * weight).toLong().coerceAtLeast(NARROWEST_BOX)
    return Climate.Parameter(middle - resized, middle + resized)
}

/** Half-width in quantized climate units, below which a box is a point and cannot shrink further. */
private val NARROWEST_BOX = Climate.quantizeCoord(0.005f)
