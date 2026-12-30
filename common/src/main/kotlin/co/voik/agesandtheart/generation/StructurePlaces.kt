package co.voik.agesandtheart.generation

import co.voik.agesandtheart.age.aspect.Claim
import co.voik.agesandtheart.age.aspect.Options
import co.voik.agesandtheart.age.aspect.Skew
import co.voik.agesandtheart.age.aspect.Structures
import co.voik.agesandtheart.location
import co.voik.agesandtheart.worldgen.structure.StructureDensity
import net.minecraft.core.Holder
import net.minecraft.core.HolderSet
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.tags.TagKey
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.levelgen.structure.Structure
import net.minecraft.world.level.levelgen.structure.StructureSet
import net.minecraft.world.level.levelgen.structure.StructureSet.StructureSelectionEntry
import net.minecraft.world.level.levelgen.structure.placement.ConcentricRingsStructurePlacement
import java.util.IdentityHashMap
import java.util.function.Supplier

/**
 * Where an Age's structures stand when its book says: `villages in plains`, `no villages in plains`, `villages
 * everywhere`. **A biome a claim is confined to is that claim's alone for the sets it names**: they are laid there on
 * a grid of their own, as many as it asks for, and the Age's own grid of them leaves that biome out, so every other
 * biome keeps exactly what it had.
 *
 * A set put in a biome none of its structures belongs to builds the ones whose own biomes have the nearest climate
 * ([climateApart]), the plains' village in a jungle; where some belong, only those.
 *
 * Asked by the entry of a set rather than by its structure, since one structure then stands in two sets with different
 * homes, off a thread-local the Age's generator sets round its own structure starts.
 */
class StructurePlaces private constructor(
    /** Every set the Age builds, those put somewhere after its own. */
    val sets: List<Holder<StructureSet>>,
    /** The only biomes each entry put somewhere may stand in. */
    private val homes: Map<StructureSelectionEntry, HolderSet<Biome>>,
    /** The biomes an entry of the Age's own sets is kept out of. */
    private val keptOutOf: Map<StructureSelectionEntry, Set<Holder<Biome>>>,
    /** The structures built at a height of their own that are stood on the ground where they are put on land. */
    private val stoodOnTheGround: Set<Structure>,
) {
    /** An entry each structure was put somewhere by, and every biome it was put in. */
    private val putAs: Map<Structure, StructureSelectionEntry> = homes.keys.associateBy { it.structure().value() }
    private val putIn: Map<Structure, Set<Holder<Biome>>> =
        homes.entries.groupBy({ it.key.structure().value() }, { it.value }).mapValues { (_, places) -> places.flatten().toSet() }

    /** What is being started on this thread: the entry tried last for each structure, which is the one that stands. */
    private class Starting(val places: StructurePlaces) {
        var trying: StructureSelectionEntry? = null
        val lastTried = IdentityHashMap<Structure, StructureSelectionEntry>()
    }

    /** Which of the structures a chunk started were put where they stand, read once it has started them. */
    class Started internal constructor(private val put: Set<Structure>, private val stoodOnTheGround: Set<Structure>) {
        /** Whether [structure] was put where it stands, and so is meant to be there, over water or not. */
        fun wasPut(structure: Structure): Boolean = structure in put

        fun standsOnTheGround(structure: Structure): Boolean = structure in put && structure in stoodOnTheGround

        companion object {
            val NOTHING_PUT = Started(emptySet(), emptySet())
        }
    }

    companion object {
        private val current = ThreadLocal<Starting?>()

        /** Built at a fixed height where vanilla puts them, and meant to be seen: a monument, a fortress, a bastion. */
        private val STOOD_ON_THE_GROUND: TagKey<StructureSet> =
            TagKey.create(Registries.STRUCTURE_SET, "stood_on_the_ground".location())

        /** Runs [starting] with this thread keeping structures to [places]. */
        fun starting(places: StructurePlaces?, starting: () -> Unit): Started {
            if (places == null) {
                starting()
                return Started.NOTHING_PUT
            }
            val was = current.get()
            val doing = Starting(places)
            current.set(doing)
            try {
                starting()
            } finally {
                current.set(was)
            }
            val put = doing.lastTried.filterValues { it in places.homes }.keys.toSet()
            return Started(put, places.stoodOnTheGround)
        }

        /** [entry] is being tried. Asked by `ChunkGeneratorMixin`. */
        @JvmStatic
        fun beginning(entry: StructureSelectionEntry) {
            val doing = current.get() ?: return
            doing.trying = entry
            doing.lastTried[entry.structure().value()] = entry
        }

        /** Every biome [structure] stands in under [generator], put there or at home. Asked by `StructureCheckMixin`. */
        @JvmStatic
        fun everywhereItStands(generator: ChunkGenerator, structure: Structure): HolderSet<Biome> {
            val put = (generator as? AgeChunkGenerator)?.structurePlaces?.putIn?.get(structure) ?: return structure.biomes()
            return HolderSet.direct((structure.biomes() + put).distinct())
        }

        /** Runs [finding], whether [structure] could stand in a place, as though it had been put there if it was put anywhere. */
        @JvmStatic
        fun <T> looking(generator: ChunkGenerator, structure: Structure, finding: Supplier<T>): T {
            val places = (generator as? AgeChunkGenerator)?.structurePlaces
            val entry = places?.putAs?.get(structure) ?: return finding.get()
            val was = current.get()
            current.set(Starting(places).apply { trying = entry })
            try {
                return finding.get()
            } finally {
                current.set(was)
            }
        }

        /** Whether what this thread is trying was put where it is by the book — asked by `OceanMonumentStructureMixin`. */
        @JvmStatic
        fun isPutHere(): Boolean = current.get()?.let { it.trying in it.places.homes } == true

        /** The biomes what is being tried may stand in, where it may otherwise stand in [ordinarily]. */
        fun biomesFor(ordinarily: HolderSet<Biome>): HolderSet<Biome> {
            val doing = current.get() ?: return ordinarily
            val entry = doing.trying ?: return ordinarily
            doing.places.homes[entry]?.let { return it }
            val left = doing.places.keptOutOf[entry] ?: return ordinarily
            return HolderSet.direct(ordinarily.filterNot(left::contains))
        }

        /**
         * Where [options] puts the structures of [built] and of any set it names, among the Age's own [biomes], or null
         * where it says nothing of place. [salt] draws where in its span a set's spacing falls. What [arrival] promises
         * is a set of its own, at home in every biome.
         */
        fun of(
            server: MinecraftServer,
            options: Options,
            built: List<Holder<StructureSet>>,
            biomes: Collection<Holder<Biome>>,
            salt: Long,
            arrival: ArrivalPlace? = null,
        ): StructurePlaces? {
            val claims = options.claimsOn(Structures.BUILT)
            val promised = arrival?.structures
            if (promised == null && claims.none { it.confinedTo != null || it.everywhere }) return null
            return Placing(server, options, built, biomes, salt).placed(claims, arrival)
        }

        /** How unlike two climates are, on vanilla's temperature: dry against wet and water against land each count for more than any warmth. */
        private fun climateApart(one: Holder<Biome>, other: Holder<Biome>): Double {
            val warmth = kotlin.math.abs(one.value().baseTemperature - other.value().baseTemperature).toDouble()
            val rain = if (one.value().hasPrecipitation() == other.value().hasPrecipitation()) 0.0 else DRY_AGAINST_WET
            val water = if (ClimateNeighbours.isWater(one) == ClimateNeighbours.isWater(other)) 0.0 else WATER_AGAINST_LAND
            return warmth + rain + water
        }

        private const val DRY_AGAINST_WET = 1.0
        private const val WATER_AGAINST_LAND = 4.0
    }

    /** One Age's places being worked out. */
    private class Placing(
        private val server: MinecraftServer,
        private val options: Options,
        private val built: List<Holder<StructureSet>>,
        biomes: Collection<Holder<Biome>>,
        private val salt: Long,
    ) {
        private val registered = server.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
        private val byName = biomes.mapNotNull { biome -> biome.unwrapKey().orElse(null)?.let { it.identifier() to biome } }.toMap()
        private val homes = IdentityHashMap<StructureSelectionEntry, HolderSet<Biome>>()
        private val keptOutOf = IdentityHashMap<StructureSelectionEntry, MutableSet<Holder<Biome>>>()

        fun placed(claims: List<Claim>, arrival: ArrivalPlace?): StructurePlaces {
            // A set rebuilt at another density keeps the registered one's list of structures.
            val names = registered.listElements().toList().associate { it.key().identifier() to it.value().structures() }
            val ownByName = built.mapNotNull { set -> names.entries.firstOrNull { it.value === set.value().structures() }?.let { it.key to set } }.toMap()
            val put = claims.mapNotNull { it.confinedTo }.distinct().flatMap { ground ->
                val biome = byName[ground] ?: return@flatMap emptyList()
                putIn(biome, Structures.BUILT.skewOf(claims.filter { it.confinedTo == ground }, ground), ownByName)
            }
            val everywhere = Structures.BUILT.skewOf(claims).wanted.filter { it.everywhere && it.confinedTo == null }.mapNotNull { it.id }.toSet()
            val widened = everywhere.mapNotNull { name -> ownByName[name]?.let { it to putEverywhere(it) } }.toMap()
            val sets = built.map { widened[it] ?: it }.filter(::standsSomewhere) + put + listOfNotNull(arrival?.let(::promisedBy))
            val seen = registered.listElements().toList().filter { it.`is`(STOOD_ON_THE_GROUND) }
                .flatMap { set -> set.value().structures().map { it.structure().value() } }.toSet()
            return StructurePlaces(sets, homes, keptOutOf, seen)
        }

        /** Whether any of [set] still has a biome of the Age to stand in, so that nothing is searched for where none can be. */
        private fun standsSomewhere(set: Holder<StructureSet>): Boolean = set.value().structures().any { entry ->
            val left = keptOutOf[entry].orEmpty()
            entry in homes || byName.values.any { it !in left && entry.structure().value().biomes().contains(it) }
        }

        /** The sets [asked] puts in [biome], having kept the Age's own of them out of it, and of every other where it asked for them `only`. */
        private fun putIn(biome: Holder<Biome>, asked: Skew, own: Map<Identifier, Holder<StructureSet>>): List<Holder<StructureSet>> {
            fun keepOut(name: Identifier) = own[name]?.value()?.structures()?.forEach { entry ->
                keptOutOf.getOrPut(entry) { mutableSetOf() } += biome
            }
            if (asked.startsFromNothing) own.keys.forEach(::keepOut)
            asked.struck.mapNotNull(Identifier::tryParse).forEach(::keepOut)
            val kindsHere = asked.kindsAmong(registered.listElements().toList().filter { belongs(it, biome) }.map { it.key().identifier() }.toSet())
            return asked.wanted.mapNotNull { claim ->
                val name = claim.id ?: return@mapNotNull null
                val set = registered.get(ResourceKey.create(Registries.STRUCTURE_SET, name)).orElse(null) ?: return@mapNotNull null
                val isBroughtIn = claim.introducedIfAbsent && claim.kind !in kindsHere
                val onlyBendsWhatIsHere = claim.onlyWhereItGrows && !isBroughtIn
                if (onlyBendsWhatIsHere && !(belongs(set, biome) && name in own)) return@mapNotNull null
                keepOut(name)
                put(name, set, claim.density, mapOf(biome to suiting(set, biome)))
            }
        }

        private fun belongs(set: Holder<StructureSet>, biome: Holder<Biome>): Boolean =
            set.value().structures().any { it.structure().value().biomes().contains(biome) }

        /** [set] standing in every biome of the Age but those it is kept out of. */
        private fun putEverywhere(set: Holder<StructureSet>): Holder<StructureSet> {
            val left = set.value().structures().firstOrNull()?.let(keptOutOf::get).orEmpty()
            return rebuilt(set, byName.values.filterNot(left::contains).associateWith { suiting(set, it) })
        }

        /** The one structure [arrival] promises, of whichever kind suits the biome it is stood in. */
        private fun promisedBy(arrival: ArrivalPlace): Holder<StructureSet>? {
            val set = arrival.structures ?: return null
            val entries = rebuilt(set, byName.values.associateWith { suiting(set, it) }).value().structures()
            return Holder.direct(StructureSet(entries, arrival.placement))
        }

        private fun put(
            name: Identifier,
            set: Holder<StructureSet>,
            density: Double,
            standing: Map<Holder<Biome>, List<StructureSelectionEntry>>,
        ): Holder<StructureSet> {
            val asMany = StructureDensity.applied(server, set, density)
            val spaced = options.steer(Structures.SPACING, salt, member = name.toString())?.let { StructureDensity.spaced(server, asMany, it) } ?: asMany
            return rebuilt(spaced, standing)
        }

        /** [set] with entries of its own, each at home in the biomes [standing] has it stand in. */
        private fun rebuilt(set: Holder<StructureSet>, standing: Map<Holder<Biome>, List<StructureSelectionEntry>>): Holder<StructureSet> {
            val entries = set.value().structures().mapNotNull { entry ->
                val at = standing.filterValues { suited -> suited.any { it === entry } }.keys.toList()
                if (at.isEmpty()) null
                else StructureSelectionEntry(entry.structure(), entry.weight()).also { homes[it] = HolderSet.direct(at) }
            }
            // Strongholds stand in rings, each moved to a biome it likes nearby, which is now where it was put.
            val placement = when (val own = set.value().placement()) {
                is ConcentricRingsStructurePlacement ->
                    ConcentricRingsStructurePlacement(own.distance(), own.spread(), own.count(), HolderSet.direct(standing.keys.toList()))
                else -> own
            }
            return Holder.direct(StructureSet(entries, placement))
        }

        /** Which of [set]'s structures suit [biome]: those that belong there, else those of the nearest climate. */
        private fun suiting(set: Holder<StructureSet>, biome: Holder<Biome>): List<StructureSelectionEntry> {
            val entries = set.value().structures()
            val atHome = entries.filter { it.structure().value().biomes().contains(biome) }
            if (atHome.isNotEmpty()) return atHome
            fun apart(entry: StructureSelectionEntry): Double =
                entry.structure().value().biomes().minOfOrNull { climateApart(it, biome) } ?: Double.MAX_VALUE
            val nearest = entries.minOfOrNull(::apart) ?: return emptyList()
            return entries.filter { apart(it) == nearest }
        }
    }
}
