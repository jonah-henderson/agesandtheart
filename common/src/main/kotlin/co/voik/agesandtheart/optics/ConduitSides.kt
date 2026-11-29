package co.voik.agesandtheart.optics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.EnumProperty

/**
 * The one side of a receiver, emitter or dispersion lens a conduit joins: any face but its own facing one, opposite that
 * unless placed beside a conduit elsewhere, and turned toward a conduit beside it whenever none is on it, so the block
 * joins one network at most and joins one wherever it can.
 */
object ConduitSides {
    val CONDUIT: EnumProperty<Direction> = EnumProperty.create("conduit", Direction::class.java)

    /** The side of [state] a conduit joins, or null where it is set on [facing]. */
    fun of(state: BlockState, facing: Direction): Direction? = state.getValue(CONDUIT).takeIf { it != facing }

    /** The conduit side for a block placed at [pos] facing [facing]. */
    fun forPlacement(level: BlockGetter, pos: BlockPos, facing: Direction): Direction = around(level, pos, facing) ?: facing.opposite

    /** [state] with its conduit side turned toward a conduit beside it, where none is on the side it has. */
    fun settled(state: BlockState, level: BlockGetter, pos: BlockPos, facing: Direction): BlockState {
        val side = of(state, facing)
        if (side != null && isAConduit(level.getBlockState(pos.relative(side)))) return state
        return around(level, pos, facing)?.let { state.setValue(CONDUIT, it) } ?: state
    }

    /**
     * Settles a block's conduit side in the world. A block placed before it had a conduit side loads with the default
     * one, so each settles its own once on its first tick.
     */
    fun settleIn(level: Level, pos: BlockPos, state: BlockState, facing: Direction) {
        val settled = settled(state, level, pos, facing)
        if (settled != state) level.setBlock(pos, settled, Block.UPDATE_ALL)
    }

    private fun isAConduit(state: BlockState): Boolean = state.block is OpticalConduitBlock

    /** A side of [pos] but [facing] with a conduit on it, the one opposite [facing] where it has one, or null where none does. */
    private fun around(level: BlockGetter, pos: BlockPos, facing: Direction): Direction? {
        fun hasAConduit(side: Direction) = side != facing && isAConduit(level.getBlockState(pos.relative(side)))
        return if (hasAConduit(facing.opposite)) facing.opposite else Direction.entries.firstOrNull(::hasAConduit)
    }
}
