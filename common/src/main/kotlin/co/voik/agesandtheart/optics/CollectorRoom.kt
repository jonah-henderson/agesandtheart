package co.voik.agesandtheart.optics

import net.minecraft.core.BlockPos
import net.minecraft.world.level.BlockGetter

/**
 * The room a sunlight collector's dish needs to unfold and follow a sun: every block it could sweep through, rounded
 * out to whole blocks, which is the three by three columns about it on the two layers above it. Its neck holds the
 * dish high enough that nothing beside it on its own layer is reached, so a conduit may stand against it
 * (`scripts/optics/collector_models.py` checks the model keeps to this). It is placed only where all of that is air and
 * no other collector's room overlaps it, and its dish stays folded while anything stands in it.
 */
object CollectorRoom {
    private const val ACROSS = 1
    private const val UP = 2

    /** Every block the dish may sweep through, about the collector's own. */
    private val SWEPT: List<BlockPos> = offsets(-ACROSS..ACROSS, 1..UP)

    /** Where another collector's room would overlap this one's. */
    private val OVERLAPPING: List<BlockPos> = offsets(-2 * ACROSS..2 * ACROSS, -UP..UP)

    private fun offsets(across: IntRange, up: IntRange): List<BlockPos> =
        across.flatMap { x -> up.flatMap { y -> across.map { z -> BlockPos(x, y, z) } } }
            .filter { it != BlockPos.ZERO }

    /** Whether a collector at [pos] has room to be placed: all it may sweep through clear, and no collector near. */
    fun hasRoomToPlaceAt(level: BlockGetter, pos: BlockPos): Boolean {
        fun isACollector(offset: BlockPos) = level.getBlockState(pos.offset(offset)).block is SunlightCollectorBlock
        return isClearAround(level, pos) && OVERLAPPING.none(::isACollector)
    }

    /** Whether nothing stands where a collector at [pos] may sweep its dish. */
    fun isClearAround(level: BlockGetter, pos: BlockPos): Boolean =
        SWEPT.all { offset -> level.getBlockState(pos.offset(offset)).isAir }
}
