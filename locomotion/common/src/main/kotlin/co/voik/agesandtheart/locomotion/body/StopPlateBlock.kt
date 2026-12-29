package co.voik.agesandtheart.locomotion.body

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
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
 * A plate laid on a car's floor, or on the platform by a dock, for the two to meet: a car comes to rest with its foremost plate,
 * the way it travels, level along the track with the platform's foremost, or with the dock where the platform has none.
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

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) PlatformPlates.of(level).learnOf(pos)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        if (level.getBlockState(pos).block !is StopPlateBlock) PlatformPlates.of(level).forget(pos)
    }

    companion object {
        private const val PLATE_HEIGHT = 1.0
        private val SHAPE: VoxelShape = box(0.0, 0.0, 0.0, 16.0, PLATE_HEIGHT, 16.0)
    }
}
