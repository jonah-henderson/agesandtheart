package co.voik.agesandtheart.generation

import co.voik.agesandtheart.worldgen.Overlay
import co.voik.agesandtheart.worldgen.VerticalWindow
import co.voik.agesandtheart.worldgen.field.Dish
import co.voik.agesandtheart.worldgen.field.Lump
import co.voik.agesandtheart.worldgen.field.SeaFill
import co.voik.agesandtheart.worldgen.field.Settled
import co.voik.agesandtheart.worldgen.field.StandingFluid
import co.voik.agesandtheart.worldgen.field.TerrainField
import co.voik.agesandtheart.worldgen.field.Union
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The ground or the sea a book's `arrival` needs and its Age has none of near the origin: an island in the void for a
 * structure to stand on, rock round one built deep, or a small sea scooped out of the land. Whether it is needed, and
 * where, is worked out off the Age's own land the first time anything asks for [overlay].
 */
class ArrivalGround(private val needs: Needs, private val fluid: BlockState, private val window: VerticalWindow, private val seed: Long) {

    enum class Needs {
        SEA,

        /** Somewhere on the surface to stand. */
        LAND,

        /** Rock where structures are built at a fixed depth, whatever stands above. */
        DEEP_ROCK,
    }

    /** The Age's land as it is without any of this. */
    interface Land {
        /** The top block of the ground, or null over the void. */
        fun topAt(x: Int, z: Int): Int?
        fun isSeaAt(x: Int, z: Int): Boolean
    }

    /** The land it is laid over; until that is known nothing is. */
    @Volatile
    internal var land: Land? = null

    private class Laid(val rock: TerrainField = NOWHERE, val space: TerrainField = NOWHERE, val water: TerrainField = NOWHERE, val middle: BlockPos? = null)

    private val workedOut by lazy { land?.let(::laidOver) ?: NOTHING }
    private val laid: Laid get() = if (land == null) NOTHING else workedOut

    val overlay = Overlay(
        raises = Settled { laid.rock },
        hollows = Settled { laid.space },
        pours = listOf(StandingFluid(Settled { laid.water }, fluid)),
    )

    /** The middle of what was laid, at its surface, or null where the Age needed nothing. */
    val middle: BlockPos? get() = laid.middle

    /** The same where what was laid is a sea. */
    val seaAt: BlockPos? get() = middle.takeIf { needs == Needs.SEA }

    fun holdsSeaAt(x: Int, z: Int): Boolean = laid.water.columnSpans(x, z).ranges.isNotEmpty()

    /** An Age of our own rock, read off the fields it is built from. */
    fun isLaidOver(landform: TerrainField, sea: SeaFill) {
        land = object : Land {
            override fun topAt(x: Int, z: Int): Int? = landform.columnSpans(x, z).highestSolidY
            override fun isSeaAt(x: Int, z: Int): Boolean = sea.surfaceYAt(x, z)?.let { it > (topAt(x, z) ?: Int.MIN_VALUE) } ?: false
        }
    }

    private fun laidOver(land: Land): Laid = when (needs) {
        Needs.DEEP_ROCK -> Laid(rock = Lump(DEEP_ROCK_TOP, DEEP_ROCK_THICKNESS, DEEP_ROCK_RADIUS, DEEP_ROCK_TAPER, seed), middle = BlockPos(0, DEEP_ROCK_TOP, 0))
        Needs.LAND -> if (outward(LAND_REACH, LAND_STEP).any { isDryLand(land, it) }) NOTHING else Laid(rock = Lump(ISLAND_TOP, ISLAND_THICKNESS, ISLAND_RADIUS, ISLAND_TAPER, seed), middle = BlockPos(0, ISLAND_TOP, 0))
        Needs.SEA -> if (outward(LinkingIn.REACH, SEA_STEP).any { land.isSeaAt(it.x, it.z) }) NOTHING else basinIn(land)
    }

    /** Ground clear of the sea and of the floor of the world, which a sea in the void stands on. */
    private fun isDryLand(land: Land, at: BlockPos): Boolean {
        val top = land.topAt(at.x, at.z) ?: return false
        return top > window.minY + WORLD_FLOOR && !land.isSeaAt(at.x, at.z)
    }

    /** One place a basin might be let in, and how the land lies round its edge. */
    private inner class Spot(private val over: Land, val at: BlockPos) {
        private fun topsAt(share: Double) = List(LOOKED_AT_ROUND) { index ->
            val around = index * 2 * PI / LOOKED_AT_ROUND
            over.topAt(at.x + (cos(around) * BASIN_RADIUS * share).roundToInt(), at.z + (sin(around) * BASIN_RADIUS * share).roundToInt())
        }

        private val rim = topsAt(1.0)
        private val shore = rim.filterNotNull().sorted()
        val isWhollyOnLand: Boolean = shore.size == rim.size
        val unevenness: Int = if (shore.isEmpty()) 0 else shore.last() - shore.first()

        /** Level with the low side of the shore, so the water is held in by the ground nearly all round. */
        val level: Int = (shore.getOrNull(shore.size / LOW_SIDE) ?: ISLAND_TOP)
            .coerceIn(window.minY + BASIN_DEPTH + WORLD_FLOOR, window.highestBlockY - OPEN_OVER_THE_LAND)

        val highest: Int by lazy { (INSIDE.flatMap(::topsAt) + rim).filterNotNull().maxOrNull() ?: level }
    }

    /** A basin in the nearest level land to the origin, or the most level near it; hung over the origin where there is no land. */
    private fun basinIn(land: Land): Laid {
        val spots = outward(SPOTS_REACH, SPOT_STEP).map { Spot(land, it) }.filter(Spot::isWhollyOnLand)
        val spot = spots.firstOrNull { it.unevenness <= LEVEL_ENOUGH } ?: spots.minByOrNull(Spot::unevenness) ?: Spot(land, BlockPos.ZERO)
        val clearsTo = (spot.highest + OPEN_OVER_THE_LAND).coerceAtMost(window.highestBlockY)
        fun part(part: Dish.Part) = Dish(part, spot.at.x, spot.at.z, BASIN_RADIUS, seed, spot.level, BASIN_DEPTH, clearsTo)
        return Laid(part(Dish.Part.ROCK), part(Dish.Part.SPACE), part(Dish.Part.WATER), spot.at.atY(spot.level))
    }

    private fun outward(reach: Int, step: Int): Sequence<BlockPos> =
        BlockPos.spiralAround(BlockPos.ZERO, reach / step, Direction.EAST, Direction.SOUTH).asSequence().map { BlockPos(it.x * step, 0, it.z * step) }

    companion object {
        private val NOWHERE: TerrainField = Union(emptyList())
        private val NOTHING = Laid()

        /** How far across the sea scooped out is from its middle, which its biome is laid to as well. */
        const val BASIN_RADIUS = 110.0
        private const val BASIN_DEPTH = 18

        /** How far the sea is looked for, a step at a time, before one is made. */
        private const val SEA_STEP = 64

        private const val SPOTS_REACH = 256
        private const val SPOT_STEP = 64
        private const val LEVEL_ENOUGH = 12
        private const val LOOKED_AT_ROUND = 16
        private const val LOW_SIDE = 10
        private val INSIDE = listOf(0.0, 0.25, 0.5, 0.75)

        /** How far over the highest land seen the basin is opened, for what was not seen. */
        private const val OPEN_OVER_THE_LAND = 24

        private const val LAND_REACH = 1024
        private const val LAND_STEP = 32
        private const val WORLD_FLOOR = 8

        private const val ISLAND_TOP = 68
        private const val ISLAND_THICKNESS = 44
        private const val ISLAND_RADIUS = 88.0
        private const val ISLAND_TAPER = 0.7

        /** Round everything vanilla builds deep, an ancient city the widest. */
        private const val DEEP_ROCK_TOP = 20
        private const val DEEP_ROCK_THICKNESS = 80
        private const val DEEP_ROCK_RADIUS = 160.0
        private const val DEEP_ROCK_TAPER = 0.25
    }
}
