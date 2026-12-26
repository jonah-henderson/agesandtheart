package co.voik.agesandtheart.worldgen.biome

import com.mojang.datafixers.util.Pair
import com.mojang.serialization.MapCodec
import net.minecraft.core.Holder
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeResolver
import net.minecraft.world.level.biome.BiomeSource
import net.minecraft.world.level.biome.Climate
import net.minecraft.world.level.biome.MultiNoiseBiomeSource
import java.util.stream.Stream

/**
 * Vanilla's climate-table biome source over [entries], which makes its search tree the first time a biome is looked
 * up. Every Age is opened when the server starts and most are not visited, and the tree is the dearest part of opening
 * one. Which biomes are possible is answered from the entries alone.
 */
class TableBiomeSource(private val entries: List<Pair<Climate.ParameterPoint, Holder<Biome>>>) : BiomeSource() {

    /** Vanilla's own source, tree and all. Chunk workers ask for it at once, so it is made under a lock. */
    val searchable: MultiNoiseBiomeSource by lazy { MultiNoiseBiomeSource.createFromList(Climate.ParameterList(entries)) }

    override fun collectPossibleBiomes(): Stream<Holder<Biome>> = entries.stream().map { it.second }

    /** Reaches for [searchable] at each lookup and not before: a level asks for a resolver as it is made. */
    override fun createResolver(climate: Climate.Sampler): BiomeResolver = BiomeResolver { quartX, quartY, quartZ ->
        searchable.getNoiseBiome(climate.sample(quartX, quartY, quartZ))
    }

    override fun createResolverForChunk(
        climate: Climate.Sampler,
        fromQuartX: Int,
        fromQuartY: Int,
        fromQuartZ: Int,
        quartSizeX: Int,
        quartSizeY: Int,
        quartSizeZ: Int,
    ): BiomeResolver =
        searchable.createResolverForChunk(climate, fromQuartX, fromQuartY, fromQuartZ, quartSizeX, quartSizeY, quartSizeZ)

    /** Never written as itself: [AgeBiomeSource.CODEC] writes [searchable] in its place. */
    override fun codec(): MapCodec<out BiomeSource> = error("A TableBiomeSource is written as the source it searches")
}
