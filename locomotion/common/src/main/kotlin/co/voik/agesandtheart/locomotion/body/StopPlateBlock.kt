package co.voik.agesandtheart.locomotion.body

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * A plate laid on a car's floor where its doorway should meet a platform: built into a car, its cell is what stands in a dock's
 * cell along the track when the car comes to rest there, from either way. A car has one at most.
 */
class StopPlateBlock(properties: BlockBehaviour.Properties) : Block(properties) {
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPE

    override fun canSurvive(state: BlockState, level: LevelReader, pos: BlockPos): Boolean = !level.isEmptyBlock(pos.below())

    override fun updateShape(
        state: BlockState,
        level: LevelReader,
        ticks: ScheduledTickAccess,
        pos: BlockPos,
        directionToNeighbour: Direction,
        neighbourPos: BlockPos,
        neighbourState: BlockState,
        random: RandomSource,
    ): BlockState = if (state.canSurvive(level, pos)) state else Blocks.AIR.defaultBlockState()

    companion object {
        private const val PLATE_HEIGHT = 1.0
        private val SHAPE: VoxelShape = box(0.0, 0.0, 0.0, 16.0, PLATE_HEIGHT, 16.0)
    }
}
