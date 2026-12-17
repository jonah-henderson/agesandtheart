package co.voik.agesandtheart.optics

import co.voik.agesandtheart.age.aspect.SunLight
import co.voik.agesandtheart.compat.CarriedBlocksView
import co.voik.agesandtheart.compat.CarriedStructure
import co.voik.agesandtheart.content.RimeColour
import co.voik.ephemeris.Rgba
import co.voik.ephemeris.sky.Appearance
import co.voik.ephemeris.sky.BodyReading
import co.voik.ephemeris.sky.Eclipse
import co.voik.ephemeris.sky.LevelLooks
import co.voik.ephemeris.sky.SkyReading
import co.voik.ephemeris.sky.SkySpec
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.LightLayer
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.phys.Vec3
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What a sunlight collector gathers from the sky over it (design §7.4).
 *
 * Each sun that is up gives a full light: more for a glaring sun and less for a dim one, softly more for a larger sun
 * and less for a smaller one, fading in and out near the horizon, and losing the share of it an eclipse covers. A black
 * sun gives none. Its light is the sun's colour, snapped to the nearest rime colour, so a pale sun's is white, and
 * several suns' mix as merged beams do. Rain halves the whole, and thunder quarters it.
 */
object GatheredSunlight {

    /** What a collector at [pos] gathers now, or null where it gathers nothing. */
    fun at(level: Level, pos: BlockPos): Light? {
        if (!seesTheSky(level, pos)) return null
        val sky = LevelLooks.anywhere(level)?.sky ?: SkySpec.VANILLA
        return under(sky, level.defaultClockTime, weatherAt(level, pos.above()))
    }

    /**
     * What the collector at [pos] among [structure]'s blocks gathers where it is now, or null where it gathers nothing: as
     * one standing there would, while it is near enough upright, has its room on board and nothing on board covers it.
     */
    fun carried(level: Level, structure: CarriedStructure, pos: BlockPos): Light? {
        val isUpright = structure.turnedToTheWorld(UP).y >= UPRIGHT_ENOUGH
        val isCovered = structure.blocks.any { (other, block) ->
            other.x == pos.x && other.z == pos.z && other.y > pos.y && !block.state().propagatesSkylightDown()
        }
        val canGather = isUpright && !isCovered && CollectorRoom.isClearAround(CarriedBlocksView(structure), pos)
        return if (canGather) at(level, BlockPos.containing(structure.toTheWorld(Vec3.atCenterOf(pos)))) else null
    }

    /** What the collector remembered as [collector] gathers now, where [level] is not loaded. */
    fun remembered(level: Level, collector: RememberedOptic): Light? {
        if (!collector.seesTheSky) return null
        val sky = LevelLooks.anywhere(level)?.sky ?: SkySpec.VANILLA
        return under(sky, level.defaultClockTime, weatherWhere(level, collector.isRainedOn))
    }

    /** Whether a collector at [pos] has open sky over it, by day or night. */
    fun seesTheSky(level: Level, pos: BlockPos): Boolean =
        maxOf(level.getBrightness(LightLayer.SKY, pos), level.getBrightness(LightLayer.SKY, pos.above())) >= SEES_THE_SKY

    /** Whether anything falls at [pos] when it rains. */
    fun isRainedOn(level: Level, pos: BlockPos): Boolean =
        level.getBiome(pos).value().getPrecipitationAt(pos, level.seaLevel) != Biome.Precipitation.NONE

    /** What a collector open to [sky] gathers at [dayTime] in [weather], or null where it gathers nothing. */
    fun under(sky: SkySpec, dayTime: Long, weather: Weather = Weather.CLEAR): Light? {
        val shining = SkyReading.of(sky, dayTime).suns.mapNotNull { sun -> shineOf(sky, sun, dayTime) }
        val intensity = (shining.sumOf { it.fullLights } * weather.letsThrough * Light.FULL).roundToInt()
        if (intensity <= 0) return null
        return Light(intensity.coerceAtMost(Light.MOST), Light.mixed(shining.map { it.colour }))
    }

    /** How much of the sky's light reaches the ground. */
    enum class Weather(val letsThrough: Double) {
        CLEAR(1.0),
        RAIN(0.5),
        THUNDER(0.25),
    }

    private class Shine(val fullLights: Double, val colour: RimeColour)

    private fun shineOf(sky: SkySpec, sun: BodyReading, dayTime: Long): Shine? {
        val risen = risenShare(sun.altitudeDegrees)
        if (risen <= 0.0) return null
        val sprite = sun.body.appearance as? Appearance.Sprite
        val tint = sprite?.tint ?: Rgba.WHITE
        if (SunLight.isBlack(tint)) return null
        val size = sprite?.let { sqrt((it.angularSize / SkySpec.VANILLA_SUN_SIZE).toDouble()) } ?: 1.0
        val brightness = (1.0 - sun.body.dimming) * (1.0 + sun.body.glare)
        val uncovered = 1.0 - (Eclipse.of(sky, sun.index, dayTime)?.coverage ?: 0.0f)
        val fullLights = risen * size * brightness * uncovered
        if (fullLights <= 0.0) return null
        return Shine(fullLights, Light.nearestRimeColour(tint.packed()))
    }

    /** How much of a sun's light reaches the ground at [altitudeDegrees]: none below the horizon, all above [RISEN_BY]. */
    private fun risenShare(altitudeDegrees: Float): Double {
        val risen = (altitudeDegrees / RISEN_BY).toDouble().coerceIn(0.0, 1.0)
        return risen * risen * (3.0 - 2.0 * risen)
    }

    private fun weatherAt(level: Level, pos: BlockPos): Weather = weatherWhere(level, level.isRaining && isRainedOn(level, pos))

    private fun weatherWhere(level: Level, isRainedOn: Boolean): Weather {
        if (!level.isRaining || !isRainedOn) return Weather.CLEAR
        return if (level.isThundering) Weather.THUNDER else Weather.RAIN
    }

    /** Sky light, of 15, at which a collector sees the sky: three blocks under an overhang still does. */
    private const val SEES_THE_SKY = 12

    private val UP = Vec3(0.0, 1.0, 0.0)

    /** How far up a carried collector's top must point to gather, of 1 straight up: it may lean a third of the way over. */
    private const val UPRIGHT_ENOUGH = 0.5

    /** Degrees above the horizon by which a sun gives all its light. */
    private const val RISEN_BY = 15.0f
}
