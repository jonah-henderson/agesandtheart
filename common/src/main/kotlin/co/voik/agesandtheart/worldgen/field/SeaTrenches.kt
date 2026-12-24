package co.voik.agesandtheart.worldgen.field

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The trenches in the floor of a deep sea: the space they take out of [ground], to be [Subtract]ed from it. Each runs
 * along a contour of a slow noise, as [WanderingCanyons] do, and reaches [DEPTH] blocks into the abyss however high the sea
 * floor it is cut in.
 *
 * **Only the sea floor is cut.** A trench shoals as the ground rises toward the surface and is gone before the shore, so
 * none is ever seen from land. Where a territory is [roofed] by rock there is no sea floor, and it is a flooded cavern at
 * the same depth instead.
 */
data class SeaTrenches(
    val ground: TerrainField,
    /** Where the sea stands, on the map the rock is laid by. */
    val sea: SeaFill.Territories,
    /** How far under its surface the sea is abyss. */
    val abyssUnder: Int,
    /** Which territories are solid rock to the top of the world, by their place in [sea]. */
    val roofed: List<Boolean>,
    /** The lowest a trench is dug, which leaves room under it for a vent's chamber. */
    val lowestBedY: Int,
    val seed: Long,
) : TerrainField {
    override val kind = FieldKind.SEA_TRENCHES

    override val horizontalReach = Double.POSITIVE_INFINITY

    // The ground is only asked for inside a trench, which few columns are.
    override val samplesPerColumn = SAMPLES_TO_FIND_ONE + ground.samplesPerColumn / COLUMNS_TO_ONE_IN_A_TRENCH

    private val courseNoise = fieldNoise(seed, FIRST_OCTAVE, SMOOTH)
    private val widthNoise = fieldNoise(seed xor WIDTH_SALT, FIRST_OCTAVE, SMOOTH)
    private val bedNoise = fieldNoise(seed xor BED_SALT, FIRST_OCTAVE, SMOOTH)

    override fun columnSpans(worldX: Int, worldZ: Int): Spans {
        val level = sea.levelAt(worldX, worldZ)
        if (level == SeaFill.NO_SEA) return Spans.EMPTY
        val dug = howFarDugAt(worldX, worldZ)
        if (dug <= 0.0) return Spans.EMPTY
        val surface = level - 1
        val abyssLine = surface - abyssUnder
        val relief = (bedNoise.get(worldX / BED_STRETCH, 0.0, worldZ / BED_STRETCH).toDouble() * BED_RELIEF).roundToInt()
        val bed = (abyssLine - DEPTH + relief).coerceAtLeast(lowestBedY)
        if (isRoofedAt(worldX, worldZ)) return cavernBetween(bed, abyssLine, dug)
        val top = ground.columnSpans(worldX, worldZ).highestSolidY ?: return Spans.EMPTY
        val covered = (surface - top).toDouble()
        val awayFromTheShore = smoothstep((covered - NONE_UNDER) / (WHOLE_UNDER - NONE_UNDER))
        val floor = top - ((top - bed) * dug * awayFromTheShore).roundToInt()
        return if (floor >= top) Spans.EMPTY else Spans.of(floor + 1, surface)
    }

    /** A cavern reaching over the abyss line in every column it opens, so that all of it is abyss. */
    private fun cavernBetween(bed: Int, abyssLine: Int, dug: Double): Spans =
        Spans.of(abyssLine - ((abyssLine - bed - 1) * dug).roundToInt(), abyssLine + (CAVERN_OVER_THE_LINE * dug).roundToInt())

    private fun isRoofedAt(worldX: Int, worldZ: Int): Boolean =
        roofed.any { it } && roofed[sea.where.memberAt(worldX, worldZ).coerceIn(roofed.indices)]

    /** One on a trench's bed, falling to nothing at its rim and staying there outside it. */
    private fun howFarDugAt(worldX: Int, worldZ: Int): Double {
        fun sample(x: Double, z: Double) = courseNoise.get(x / SPACING, 0.0, z / SPACING).toDouble()
        val here = sample(worldX.toDouble(), worldZ.toDouble())
        val widest = HALF_WIDTH * (1.0 + WIDTH_VARIES)
        // A noise this far from zero is too far from its contour for any trench, however steep it is.
        if (abs(here) * SPACING > widest * STEEPEST_GRADIENT) return 0.0
        val eastward = (sample(worldX + GRADIENT_STEP, worldZ.toDouble()) - here) / GRADIENT_STEP
        val southward = (sample(worldX.toDouble(), worldZ + GRADIENT_STEP) - here) / GRADIENT_STEP
        val gradient = sqrt(eastward * eastward + southward * southward).coerceAtLeast(FLATTEST_GRADIENT / SPACING)
        val width = widthNoise.get(worldX / WIDTH_STRETCH, 0.0, worldZ / WIDTH_STRETCH).toDouble().coerceIn(-1.0, 1.0)
        val fromTheMiddle = abs(here) / gradient / (HALF_WIDTH * (1.0 + WIDTH_VARIES * width))
        return 1.0 - smoothstep((fromTheMiddle - LEVEL_BED) / (1.0 - LEVEL_BED))
    }

    /** The trenches keep their own size, which is a vent's, whatever the land's. */
    override fun resized(factor: Double, pivotY: Int) = copy(ground = ground.resized(factor, pivotY))

    private fun smoothstep(share: Double): Double {
        val clamped = share.coerceIn(0.0, 1.0)
        return clamped * clamped * (3.0 - 2.0 * clamped)
    }

    companion object {
        /** How far under the abyss line a trench's bed lies. */
        private const val DEPTH = 40
        private const val BED_RELIEF = 5.0
        private const val BED_STRETCH = 60.0

        /** Roughly how far apart the trenches run, half as wide as each is, and how much that varies along it. */
        private const val SPACING = 800.0
        private const val HALF_WIDTH = 22.0
        private const val WIDTH_VARIES = 0.35
        private const val WIDTH_STRETCH = 180.0

        /** The share of a trench's width that is its bed. */
        private const val LEVEL_BED = 0.35

        /** Water over ground too near the surface to be cut at all, and over ground far enough down to be cut whole. */
        private const val NONE_UNDER = 10.0
        private const val WHOLE_UNDER = 32.0

        private const val CAVERN_OVER_THE_LINE = 8

        private const val GRADIENT_STEP = 4.0

        /** As in [WanderingCanyons]: past the steepest nothing is skipped, and under the flattest nothing blows up into a basin. */
        private const val STEEPEST_GRADIENT = 6.0
        private const val FLATTEST_GRADIENT = 0.6

        private const val SAMPLES_TO_FIND_ONE = 2
        private const val COLUMNS_TO_ONE_IN_A_TRENCH = 10

        private const val FIRST_OCTAVE = 0
        private val SMOOTH = listOf(1.0)
        private const val WIDTH_SALT = 0x71D_74L
        private const val BED_SALT = 0x8ED_5EAL

        fun codec(self: Codec<TerrainField>): MapCodec<SeaTrenches> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                self.fieldOf("ground").forGetter(SeaTrenches::ground),
                SeaFill.Territories.CODEC.fieldOf("sea").forGetter(SeaTrenches::sea),
                Codec.INT.fieldOf("abyss_under").forGetter(SeaTrenches::abyssUnder),
                Codec.BOOL.listOf().fieldOf("roofed").forGetter(SeaTrenches::roofed),
                Codec.INT.fieldOf("lowest_bed_y").forGetter(SeaTrenches::lowestBedY),
                Codec.LONG.fieldOf("seed").forGetter(SeaTrenches::seed),
            ).apply(instance, ::SeaTrenches)
        }
    }
}
