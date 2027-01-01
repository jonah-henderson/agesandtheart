package co.voik.agesandtheart.age

import co.voik.agesandtheart.MinecraftRegistries
import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Atmosphere
import co.voik.agesandtheart.age.aspect.Parameter
import co.voik.agesandtheart.age.aspect.Sky
import co.voik.agesandtheart.age.aspect.SkyBodies
import co.voik.agesandtheart.age.aspect.Terrain
import co.voik.agesandtheart.age.aspect.WorldColours
import co.voik.agesandtheart.age.reading.ShippedBooks.resolved
import co.voik.agesandtheart.age.resolution.Resolution
import co.voik.agesandtheart.generation.AgeGeneration
import co.voik.agesandtheart.generation.Skies
import co.voik.ephemeris.sky.LevelLook
import co.voik.ephemeris.sky.SkySpec
import com.mojang.serialization.JsonOps
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import net.minecraft.world.level.dimension.BuiltinDimensionTypes
import net.minecraft.world.level.dimension.DimensionType.Skybox

/**
 * `overworld`, `nether` and `end`, said of the Age and of each part of it (Jonah): the template brings the whole world,
 * and a landmass, a sky and an air each bring themselves and nothing else.
 */
@Tags(NEEDS_REGISTRIES)
class RealmPartsCheck : FunSpec({

    fun recipeOf(resolution: Resolution) =
        AgeRecipe(AgeWorld.Composed(resolution.composition), A_SEED, template = resolution.template)

    fun written(row: String): AgeRecipe = recipeOf(resolved(row, A_SEED))

    fun lookOf(recipe: AgeRecipe): LevelLook = Skies.lookOf(recipe, WorldColours(MinecraftRegistries.worldgen))

    fun skyOf(row: String): SkySpec = lookOf(written(row)).sky

    fun SkySpec.suns() = bodies.count { it.phase == null }
    fun SkySpec.moons() = bodies.count { it.phase != null }

    test("a template's sky is its world's own") {
        val end = skyOf("end age")
        check(end.skybox == Skybox.END && end.bodies.isEmpty() && end.stars.count == 0) { "end age: ${end.described()} under ${end.skybox}" }
        val nether = skyOf("nether age")
        check(nether.skybox == Skybox.NONE && nether.bodies.isEmpty() && nether.stars.count == 0) { "nether age: ${nether.skybox}" }
        for (row in listOf("age", "overworld age")) check(skyOf(row).isOrdinary) { "$row: ${skyOf(row).described()}" }
    }

    test("a template keeps its world's sky over a landform of ours") {
        check(skyOf("gentle end age").skybox == Skybox.END)
        check(skyOf("gentle nether age").skybox == Skybox.NONE)
    }

    test("a landmass brings no sky, no air and no template") {
        for ((row, rock) in listOf("end landmass age" to Terrain.END, "nether landmass age" to Terrain.NETHER, "overworld landmass age" to Terrain.OVERWORLD)) {
            val recipe = written(row)
            val composition = recipe.composition!!
            check(composition.terrains == listOf(rock) && recipe.template == AgeTemplate.ORDINARY) { "$row: ${composition.terrains}" }
            check(Sky.worldOf(composition) == AgeTemplate.ORDINARY && Atmosphere.worldOf(composition) == AgeTemplate.ORDINARY) { row }
            check(skyOf(row).skybox == Skybox.OVERWORLD) { "$row has the sky ${skyOf(row).skybox}" }
        }
        check(skyOf("sunless end landmass age").skybox == Skybox.OVERWORLD) { "a sunless end landmass had the End's sky" }
    }

    test("a landmass wears a type of ours in its rock's band, and only its own template wears vanilla's") {
        val worn = mapOf(
            "end age" to BuiltinDimensionTypes.END.identifier(),
            "nether age" to BuiltinDimensionTypes.NETHER.identifier(),
            "nether landmass age" to Sky.AGE_LIGHTLESS_ROOFED_NETHER_BAND_DIMENSION_TYPE,
            "sunless end landmass age" to Sky.AGE_LIGHTLESS_END_BAND_DIMENSION_TYPE,
            "end landmass age" to Sky.AGE_DIMENSION_TYPE,
            "overworld age" to BuiltinDimensionTypes.OVERWORLD.identifier(),
        )
        for ((row, type) in worn) {
            val wears = AgeGeneration.dimensionType(written(row))
            check(wears == type) { "$row wears $wears rather than $type" }
        }
    }

    test("`end sky` and `nether sky` bring the sky alone, and take the sun and the moon with them") {
        for ((row, skybox) in listOf("end sky age" to Skybox.END, "nether sky age" to Skybox.NONE)) {
            val recipe = written(row)
            val sky = lookOf(recipe).sky
            check(sky.skybox == skybox && sky.bodies.isEmpty()) { "$row: ${sky.skybox} ${sky.described()}" }
            check(recipe.template == AgeTemplate.ORDINARY && Atmosphere.worldOf(recipe.composition!!) == AgeTemplate.ORDINARY) { "$row brought more than a sky" }
            check(Sky.isLightless(recipe.composition!!) && !Sky.isRoofed(recipe.composition!!)) { "$row is lit, or roofed" }
        }
    }

    test("a sun, a moon or the stars named beside the End's sky hang in front of it") {
        for (row in listOf("red sun end age", "red sun end sky age")) {
            val sky = skyOf(row)
            check(sky.skybox == Skybox.END && sky.suns() == 1 && sky.moons() == 0) { "$row: ${sky.skybox} ${sky.described()}" }
            check(!Sky.isLightless(written(row).composition!!)) { "$row is dark" }
        }
        check(skyOf("red moon end age").let { it.moons() == 1 && it.suns() == 0 })
        check(skyOf("red stars end age").stars.count > 0) { "named stars were not in the End's sky" }
    }

    test("a colour said of the sky takes the End's picture down") {
        val look = lookOf(written("red sky end age"))
        check(look.sky.skybox == Skybox.OVERWORLD && look.air.sky != null) { "red sky end age: ${look.sky.skybox}" }
    }

    test("another world's sky takes off the template's roof and lights the Age, its own keeps it") {
        val opened = written("overworld sky gentle nether age").composition!!
        check(!Sky.isRoofed(opened) && !Sky.isLightless(opened)) { "an overworld sky left the nether shut" }
        check(skyOf("overworld sky end age").let { it.skybox == Skybox.OVERWORLD && it.suns() == 1 && it.moons() == 1 })
        check(Sky.isRoofed(written("nether sky gentle nether age").composition!!)) { "the nether's own sky took its roof off" }
    }

    test("an air is taken alone, its fog vanilla's own") {
        val colours = WorldColours(MinecraftRegistries.worldgen)
        for ((row, world) in listOf("end air age" to AgeTemplate.DARK_VOID, "nether air age" to AgeTemplate.INFERNAL)) {
            val look = lookOf(written(row))
            check(look.sky.isOrdinary) { "$row changed the sky: ${look.sky.described()}" }
            check(look.airFrom == world.dimensionType && look.air.fog == colours.fogOf(world)) { "$row: ${look.airFrom} ${look.air.fog}" }
        }
        check(lookOf(written("overworld air nether age")).airFrom == BuiltinDimensionTypes.OVERWORLD)
        check(lookOf(written("gentle nether age")).air.fog == null) { "the nether's biomes lost their own fog" }
        check(lookOf(written("red air end age")).air.fog != colours.fogOf(AgeTemplate.DARK_VOID)) { "the End's fog covered a written one" }
    }

    test("`overworld age` stands on the overworld's own rock, whatever the seed") {
        for (seed in 0L..<20L) {
            check(resolved("overworld age", seed).composition.terrains == listOf(Terrain.OVERWORLD))
        }
    }

    test("an End Age written before the templates named their sky is read as having the End's") {
        val before = AgeRecipe(
            AgeWorld.Composed(
                AgeComposition(terrains = listOf(Terrain.END))
                    .withOptions(Aspect.SUN, SkyBodies.ABSENT.name, listOf(Parameter.TRUE))
                    .withOptions(Aspect.MOON, SkyBodies.ABSENT.name, listOf(Parameter.TRUE))
                    .withOptions(Aspect.SKY, Atmosphere.SKY.name, listOf("black"))
                    .withOptions(Aspect.AIR, Atmosphere.FOG.name, listOf("purple")),
            ),
            A_SEED,
            generatorVersion = FormerTemplateSkies.LAST_GENERATOR_OF_THE_PAINTED_END,
            template = AgeTemplate.DARK_VOID,
        )
        val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, before).getOrThrow()
        val opened = AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow()
        val look = lookOf(opened)
        check(look.sky.skybox == Skybox.END && look.sky.bodies.isEmpty() && look.sky.stars.count == 0) { "${look.sky.skybox} ${look.sky.described()}" }
        check(look.air.fog == WorldColours(MinecraftRegistries.worldgen).fogOf(AgeTemplate.DARK_VOID)) { "it kept the purple air: ${look.air.fog}" }
        check(AgeGeneration.dimensionType(opened) == BuiltinDimensionTypes.END.identifier()) { "it changed its dimension type" }
    }
})

private const val A_SEED = 7L
