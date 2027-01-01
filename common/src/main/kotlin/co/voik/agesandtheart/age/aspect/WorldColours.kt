package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.age.AgeTemplate
import co.voik.ephemeris.Rgba
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.Registries
import net.minecraft.world.attribute.EnvironmentAttribute
import net.minecraft.world.attribute.EnvironmentAttributes
import org.joml.Vector3fc

/**
 * The colours vanilla's three worlds are painted in, read from [registries] and never written down here: what a world's
 * dimension type says, or its [AgeTemplate.plainBiome] where the type leaves it to the biomes, or the game's own default
 * where neither says, which is the nether's sky.
 */
class WorldColours(private val registries: HolderLookup.Provider) {
    fun skyOf(world: AgeTemplate): Rgba = colourOf(world, EnvironmentAttributes.SKY_COLOR)

    fun fogOf(world: AgeTemplate): Rgba = colourOf(world, EnvironmentAttributes.FOG_COLOR)

    private fun colourOf(world: AgeTemplate, attribute: EnvironmentAttribute<Vector3fc>): Rgba {
        val ofTheWorld = registries.lookupOrThrow(Registries.DIMENSION_TYPE).getOrThrow(world.dimensionType).value().attributes()
        val ofAPlace = registries.lookupOrThrow(Registries.BIOME).getOrThrow(world.plainBiome).value().attributes
        val said = listOf(ofTheWorld, ofAPlace).firstOrNull { it.contains(attribute) }
        return Rgba.of(said?.applyModifier(attribute, attribute.defaultValue()) ?: attribute.defaultValue())
    }
}
