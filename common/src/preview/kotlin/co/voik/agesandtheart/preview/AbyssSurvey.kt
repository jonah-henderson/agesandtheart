package co.voik.agesandtheart.preview

import co.voik.agesandtheart.MinecraftRegistries
import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.aspect.Options
import co.voik.agesandtheart.age.aspect.Sea
import co.voik.agesandtheart.age.aspect.Terrain
import co.voik.agesandtheart.age.aspect.Underground
import co.voik.agesandtheart.age.reward.EarlyGameRareMaterials
import co.voik.agesandtheart.content.DeepWater
import co.voik.agesandtheart.generation.AgeGeneration
import co.voik.agesandtheart.worldgen.VerticalWindow
import co.voik.agesandtheart.worldgen.feature.DeepSeaVent
import co.voik.agesandtheart.worldgen.field.RegionMap
import co.voik.agesandtheart.worldgen.field.SeaFill
import co.voik.agesandtheart.worldgen.field.Subtract
import co.voik.agesandtheart.worldgen.field.TerrainTable
import kotlin.math.hypot

/**
 * What a deep sea makes of each landform of ours: how much stands dry, how much of the ground has abyss enough over it for
 * a vent, how much of that is the trenches' doing, and of the seeds the worst: how far from the origin the nearest place
 * for a vent lies, and how many vents to expect within [SEARCHED].
 *
 * `--args="[radius] [step] [seeds] [landform …]"`, e.g. `--args="800 37 3 gentle sheer"`; every landform where none is named.
 */
fun main(arguments: Array<String>) {
    val numbers = arguments.mapNotNull { it.toIntOrNull() }
    val radius = numbers.getOrNull(0) ?: DEFAULT_RADIUS
    val step = numbers.getOrNull(1) ?: DEFAULT_STEP
    val seeds = numbers.getOrNull(2) ?: DEFAULT_SEEDS
    val named = arguments.filter { it.toIntOrNull() == null }.toSet()
    val terrains = Terrain.entries.filterNot { it.isVanillas || it == Terrain.SPIRE_ISLANDS }.filter { named.isEmpty() || it.key in named }

    MinecraftRegistries.ensureStoodUp()
    // Said as each is done, since some landforms are far slower to ask than others.
    terrains.parallelStream().forEach { terrain ->
        val began = System.nanoTime()
        val said = surveyed(terrain, radius, step, seeds)
        println("%-14s %s  (%d s)".format(terrain.key, said, (System.nanoTime() - began) / NANOS_A_SECOND))
    }
}

private fun surveyed(terrain: Terrain, radius: Int, step: Int, seeds: Int): String {
    val perSeed = (0..<seeds).map { index -> columnsOf(terrain, FIRST_SALT + index * SALT_STEP, radius, step) }
    val all = perSeed.flatten()
    fun share(counts: (Column) -> Boolean) = all.count(counts) * PER_CENT / all.size
    val nearest = perSeed.map { columns -> columns.filter { it.holdsAVent }.minOfOrNull { it.away } }
    val vents = perSeed.map { columns ->
        columns.filter { it.away <= SEARCHED }.sumOf { DeepSeaVent.oddsOver(it.abyss) } * step * step / CHUNK_AREA / EarlyGameRareMaterials.VENT_RARITY
    }
    val furthest = if (nearest.any { it == null }) "none" else "%.0f".format(nearest.filterNotNull().max())
    val depths = all.filter { it.holdsAVent }.map { it.abyss }.sorted()
    return "dry %5.1f%%  abyss for a vent %5.1f%% (without trenches %5.1f%%), median %3d deep  nearest %5s  vents %5.1f".format(
        share { it.isDry }, share { it.holdsAVent }, share { it.holdsAVent && !it.isInATrench }, depths.getOrElse(depths.size / 2) { 0 }, furthest, vents.min(),
    )
}

private fun columnsOf(terrain: Terrain, salt: Long, radius: Int, step: Int): List<Column> {
    val raise = Sea.raiseOverOurRock(DEEP, salt)
    val sea = Terrain.seaSettingFor(listOf(terrain), { Options.NONE }, { salt }, deepRaise = raise)
    val land = terrain.ground(Underground.NONE, Options.NONE, Options.NONE, VerticalWindow.DEFAULT, salt, TerrainTable(salt), sea).shape
    val level = (terrain.waterlineAt(Options.NONE, salt, sea) ?: error("$terrain has no deep sea")) + raise
    val stands = SeaFill.Territories(RegionMap.whole(), listOf(level))
    val trenches = AgeGeneration.trenchesIn(land, AgeComposition(terrains = listOf(terrain)), stands, salt)
    val shape = if (trenches == null) land else Subtract(land, trenches)
    val line = DeepWater.lineBelow(level - 1)
    return (-radius..<radius step step).flatMap { x ->
        (-radius..<radius step step).map { z ->
            val rock = shape.columnSpans(x, z)
            val bed = rock.ranges.lastOrNull { it.first <= line }?.last ?: VerticalWindow.DEFAULT.minY
            Column(
                away = hypot(x.toDouble(), z.toDouble()),
                isDry = (rock.highestSolidY ?: Int.MIN_VALUE) >= level,
                abyss = (line - bed).coerceAtLeast(0),
                isInATrench = trenches != null && trenches.columnSpans(x, z).ranges.isNotEmpty(),
            )
        }
    }
}

private class Column(val away: Double, val isDry: Boolean, val abyss: Int, val isInATrench: Boolean) {
    val holdsAVent: Boolean get() = DeepSeaVent.oddsOver(abyss) > 0.0
}

private val DEEP = Options(mapOf(Sea.DEPTH.name to listOf("0.9..0.9")))

private const val DEFAULT_RADIUS = 800
private const val DEFAULT_STEP = 37
private const val DEFAULT_SEEDS = 3
private const val FIRST_SALT = 0x5EEDL
private const val SALT_STEP = 7919L
private const val PER_CENT = 100.0
private const val NANOS_A_SECOND = 1_000_000_000L
private const val CHUNK_AREA = 256.0

/** How far from the origin vents are counted: about two minutes by boat. */
private const val SEARCHED = 800.0
