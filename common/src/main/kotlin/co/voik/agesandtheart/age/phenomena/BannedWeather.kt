package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.age.WeatherBans
import co.voik.agesandtheart.generation.Ages
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.biome.Biome

/** An Age's [WeatherBans] as its server's weather asks after them. What is seen falling is Ephemeris' `RainLook`. */
object BannedWeather {

    /** [biomes], what a biome says falls, with nothing in place of snow where [level]'s book let none fall. */
    @JvmStatic
    fun fallingIn(level: Level, biomes: Biome.Precipitation): Biome.Precipitation {
        val isBannedSnow = biomes == Biome.Precipitation.SNOW && level is ServerLevel && !snowFallsIn(level)
        return if (isBannedSnow) Biome.Precipitation.NONE else biomes
    }

    @JvmStatic
    fun snowFallsIn(level: ServerLevel): Boolean = WeatherBans.letSnowFall(bannedIn(level))

    @JvmStatic
    fun waterFreezesIn(level: ServerLevel): Boolean = WeatherBans.letWaterFreeze(bannedIn(level))

    private fun bannedIn(level: ServerLevel): Set<String> = Ages.recipeOf(level)?.composition?.banned.orEmpty()
}
