package co.voik.agesandtheart.worldgen.field

import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec

/**
 * A shape worked out the first time anything asks for it, for one that depends on the ground it is laid over: building
 * an Age then costs nothing for it. What works it out must read the ground without this in it.
 */
class Settled(private val workedOut: () -> TerrainField) : TerrainField {
    override val kind = FieldKind.SETTLED
    override val horizontalReach = Double.POSITIVE_INFINITY

    override fun columnSpans(worldX: Int, worldZ: Int): Spans = workedOut().columnSpans(worldX, worldZ)

    override fun resized(factor: Double, pivotY: Int): TerrainField {
        val resized by lazy { workedOut().resized(factor, pivotY) }
        return Settled { resized }
    }

    companion object {
        fun codec(self: Codec<TerrainField>): MapCodec<Settled> =
            self.fieldOf("shape").xmap({ shape -> Settled { shape } }, { it.workedOut() })
    }
}
