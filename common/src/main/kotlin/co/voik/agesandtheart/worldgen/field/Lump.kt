package co.voik.agesandtheart.worldgen.field

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * One island of rock round the origin, hung in the void: nearly level on top at [topY], [thickness] deep in the middle and
 * drawing in to its edge, the more bluntly the smaller [taper] is.
 */
data class Lump(val topY: Int, val thickness: Int, val radius: Double, val taper: Double, val seed: Long) : TerrainField {
    override val kind = FieldKind.LUMP
    override val horizontalReach = radius * WIDEST

    private val edge = UnevenDisc(radius, seed)
    private val roughness = fieldNoise(seed, ROUGH_OCTAVE, listOf(1.0, 0.5))

    override fun columnSpans(worldX: Int, worldZ: Int): Spans {
        val x = worldX.toDouble()
        val z = worldZ.toDouble()
        if (edge.blocksInside(x, z) <= 0.0) return Spans.EMPTY
        val out = edge.shareOut(x, z)
        val rough = roughness.get(x, 0.0, z).toDouble()
        val top = topY - (EDGE_DROPS * out.pow(4) + rough * TOP_ROUGHNESS).roundToInt()
        val bottom = topY - (thickness * (1.0 - out * out).pow(taper) + rough * UNDERSIDE_ROUGHNESS).roundToInt()
        return if (bottom > top) Spans.EMPTY else Spans.of(bottom, top)
    }

    override fun resized(factor: Double, pivotY: Int): TerrainField = copy(
        topY = pivotY + ((topY - pivotY) * factor).roundToInt(), thickness = (thickness * factor).roundToInt(), radius = radius * factor,
    )

    companion object {
        private const val WIDEST = 1.4
        private const val EDGE_DROPS = 5.0
        private const val TOP_ROUGHNESS = 1.0
        private const val UNDERSIDE_ROUGHNESS = 5.0
        private const val ROUGH_OCTAVE = -5

        val CODEC: MapCodec<Lump> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                Codec.INT.fieldOf("top").forGetter(Lump::topY),
                Codec.INT.fieldOf("thickness").forGetter(Lump::thickness),
                Codec.DOUBLE.fieldOf("radius").forGetter(Lump::radius),
                Codec.DOUBLE.fieldOf("taper").forGetter(Lump::taper),
                Codec.LONG.fieldOf("seed").forGetter(Lump::seed),
            ).apply(instance, ::Lump)
        }
    }
}
