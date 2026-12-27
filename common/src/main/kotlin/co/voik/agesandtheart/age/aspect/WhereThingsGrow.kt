package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.worldgen.feature.TreeKinds
import net.minecraft.core.HolderLookup
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.attribute.EnvironmentAttributes
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.MobSpawnSettings
import net.minecraft.world.level.block.Block

/**
 * Which creatures and features the pack already puts somewhere — what decides whether naming one scales it
 * where it lives or brings it in where it lives nowhere ([Claim.introduces]).
 *
 * Asked once per Age opened rather than remembered: a walk over the biomes and structures is cheap beside
 * building a generator, and a registry access outlives no server.
 */
object WhereThingsGrow {
    /** Every creature some biome offers in any spawn pass, or some structure offers inside itself. */
    fun creaturesListed(registries: HolderLookup.Provider): Set<Identifier> {
        val offeredByBiomes = registries.lookupOrThrow(Registries.BIOME).listElements().toList().flatMap { creaturesOffered(it.value()) }
        val offeredByStructures = registries.lookupOrThrow(Registries.STRUCTURE).listElements().toList()
            .flatMap { structure ->
                structure.value().spawnOverrides().values.flatMap { override ->
                    override.spawns().unwrap().map { it.value().type() }
                }
            }
        return (offeredByBiomes + offeredByStructures).map(BuiltInRegistries.ENTITY_TYPE::getKey).toSet()
    }

    /** Every creature the biome named [biome] offers in any spawn pass. */
    fun creaturesListedIn(registries: HolderLookup.Provider, biome: Identifier): Set<Identifier> =
        registries.lookupOrThrow(Registries.BIOME).get(ResourceKey.create(Registries.BIOME, biome))
            .map { creaturesOffered(it.value()).map(BuiltInRegistries.ENTITY_TYPE::getKey).toSet() }.orElse(emptySet())

    private fun creaturesOffered(biome: Biome): List<EntityType<*>> {
        // A biome's spawners are an environment attribute in 26.3, laid over nothing here.
        val settings = biome.attributes.applyModifier(EnvironmentAttributes.NATURAL_MOB_SPAWNS, MobSpawnSettings.EMPTY)
        return MobCategory.entries.flatMap { category -> settings.getMobsToSpawn(category).unwrap().map { it.value().type() } }
    }

    /** The logs of every tree [biome] grows, wherever they sit among what its features choose between. */
    fun treeLogsGrownIn(biome: Biome): Set<Block> =
        biome.generationSettings.features().flatMap { it.toList() }.flatMap(TreeKinds::logsOf).toSet()

    /** The logs of every tree some biome grows. */
    fun treeLogsGrown(registries: RegistryAccess): Set<Block> =
        registries.lookupOrThrow(Registries.BIOME).listElements().toList().flatMap { treeLogsGrownIn(it.value()) }.toSet()

    /** Every placed feature [biome] grows. */
    fun featuresGrownIn(biome: Biome): Set<Identifier> =
        biome.generationSettings.features().flatMap { it.toList() }.mapNotNull { it.unwrapKey().orElse(null)?.identifier() }.toSet()

    /** Every placed feature some biome grows. */
    fun featuresGrown(registries: RegistryAccess): Set<Identifier> =
        registries.lookupOrThrow(Registries.BIOME).listElements().toList()
            .flatMap { biome -> biome.value().generationSettings.features().flatMap { it.toList() } }
            .mapNotNull { it.unwrapKey().orElse(null)?.identifier() }
            .toSet()
}
