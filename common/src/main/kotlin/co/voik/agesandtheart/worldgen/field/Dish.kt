package co.voik.agesandtheart.worldgen.field

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.util.StringRepresentable
import kotlin.math.roundToInt

/**
 * One [part] of a round basin of water let into the ground, or hung in the air where there is none: the rock it is lined
 * and banked with, the space opened over it, and the water in it. Its water stands to [level] inclusive, [depth] deep in
 * the middle, and the ground is cut back at a walkable slope round it up to [clearsTo].
 */
data class Dish(
    val part: Part,
    val middleX: Int,
    val middleZ: Int,
    val radius: Double,
    val seed: Long,
    val level: Int,
    val depth: Int,
    val clearsTo: Int,
) : TerrainField {
    override val kind = FieldKind.DISH
    override val horizontalReach = Double.POSITIVE_INFINITY

    private val edge = UnevenDisc(radius, seed)
    private val furthest = (radius * WIDEST).toInt() + maxOf(clearsTo - level, LINING + BANK)

    override fun columnSpans(worldX: Int, worldZ: Int): Spans {
        val dx = worldX - middleX
        val dz = worldZ - middleZ
        if (dx !in -furthest..furthest || dz !in -furthest..furthest) return Spans.EMPTY
        val inside = edge.blocksInside(dx.toDouble(), dz.toDouble())
        val outside = (-inside).toInt()
        val out = edge.shareOut(dx.toDouble(), dz.toDouble())
        val floor = if (inside <= 0.0) level else level - (depth * (1.0 - out * out)).roundToInt()
        val opensAt = if (inside <= 0.0) level + 1 + outside else floor + 1
        return when (part) {
            Part.ROCK -> spanOf(floor - LINING, floor - (outside - BANK).coerceAtLeast(0))
            Part.SPACE -> spanOf(opensAt, clearsTo)
            Part.WATER -> spanOf(floor + 1, level)
        }
    }

    private fun spanOf(from: Int, to: Int): Spans = if (from > to) Spans.EMPTY else Spans.of(from, to)

    override fun resized(factor: Double, pivotY: Int): TerrainField {
        fun raised(y: Int) = pivotY + ((y - pivotY) * factor).roundToInt()
        return copy(
            middleX = (middleX * factor).roundToInt(), middleZ = (middleZ * factor).roundToInt(), radius = radius * factor,
            level = raised(level), depth = (depth * factor).roundToInt(), clearsTo = raised(clearsTo),
        )
    }

    enum class Part(private val key: String) : StringRepresentable {
        ROCK("rock"),
        SPACE("space"),
        WATER("water"),
        ;

        override fun getSerializedName(): String = key
    }

    companion object {
        /** How thick the rock under the water is, and how far out from its edge the bank stands level. */
        private const val LINING = 8
        private const val BANK = 3

        /** How much further out than its radius an [UnevenDisc]'s edge may wander, and a little over. */
        private const val WIDEST = 1.4

        val CODEC: MapCodec<Dish> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                StringRepresentable.fromEnum(Part::values).fieldOf("part").forGetter(Dish::part),
                Codec.INT.fieldOf("middle_x").forGetter(Dish::middleX),
                Codec.INT.fieldOf("middle_z").forGetter(Dish::middleZ),
                Codec.DOUBLE.fieldOf("radius").forGetter(Dish::radius),
                Codec.LONG.fieldOf("seed").forGetter(Dish::seed),
                Codec.INT.fieldOf("level").forGetter(Dish::level),
                Codec.INT.fieldOf("depth").forGetter(Dish::depth),
                Codec.INT.fieldOf("clears_to").forGetter(Dish::clearsTo),
            ).apply(instance, ::Dish)
        }
    }
}
