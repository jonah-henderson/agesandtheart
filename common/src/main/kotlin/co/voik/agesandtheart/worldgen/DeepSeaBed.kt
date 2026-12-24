package co.voik.agesandtheart.worldgen

import co.voik.agesandtheart.worldgen.field.Slab
import co.voik.agesandtheart.worldgen.field.TerrainField
import co.voik.agesandtheart.worldgen.field.Undulated

/** The floor of a deep sea under land that hangs in the void: rock at the bottom of the world, thick enough for a vent's chamber. */
object DeepSeaBed {

    fun under(salt: Long): TerrainField = Undulated(
        // From under the world, so that a bed moved up still reaches its floor.
        base = Slab(lowY = VerticalWindow.MIN_Y - ROLLS.toInt(), highY = MEAN_Y),
        seed = BED_SEED xor salt,
        firstOctave = -1,
        amplitudes = listOf(1.0, 0.5),
        scaleX = STRETCH,
        scaleZ = STRETCH,
        amount = ROLLS,
    )

    /** The lowest a sea bed lies with room under it for a vent's chamber over the bedrock. */
    const val LOWEST_Y = VerticalWindow.MIN_Y + 12

    private const val ROLLS = 4.0
    private const val MEAN_Y = LOWEST_Y + 5
    private const val STRETCH = 70.0
    private const val BED_SEED = 0x5EA_BEDL
}
