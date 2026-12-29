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
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * A plate laid on a car's floor, or on the platform by a dock, for the two to meet: a car comes to rest with its foremost plate,
 * the way it travels, level along the track with the platform's foremost, or with the dock where the platform has none. Plates
 * side by side look like one.
 */
class StopPlateBlock(properties: BlockBehaviour.Properties) : Block(properties) {
    init {
        registerDefaultState(JOINED.values.fold(stateDefinition.any()) { state, joined -> state.setValue(joined, false) })
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        JOINED.values.forEach { builder.add(it) }
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        joinedTo(defaultBlockState()) { side -> context.level.getBlockState(context.clickedPos.relative(side)) }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = turned(state, rotation::rotate)

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = turned(state, mirror::mirror)

    private fun turned(state: BlockState, turn: (Direction) -> Direction): BlockState =
        JOINED.entries.fold(state) { sofar, (side, joined) -> sofar.setValue(JOINED.getValue(turn(side)), state.getValue(joined)) }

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
    ): BlockState {
        if (!state.canSurvive(level, pos)) return Blocks.AIR.defaultBlockState()
        val joined = JOINED[directionToNeighbour] ?: return state
        return state.setValue(joined, neighbourState.block is StopPlateBlock)
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) PlatformPlates.of(level).learnOf(pos)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        if (level.getBlockState(pos).block !is StopPlateBlock) PlatformPlates.of(level).forget(pos)
    }

    companion object {
        private val JOINED: Map<Direction, BooleanProperty> = mapOf(
            Direction.NORTH to BlockStateProperties.NORTH,
            Direction.EAST to BlockStateProperties.EAST,
            Direction.SOUTH to BlockStateProperties.SOUTH,
            Direction.WEST to BlockStateProperties.WEST,
        )

        /** [plate] joined to each side that [beside] says another lies, and to no other. */
        private fun joinedTo(plate: BlockState, beside: (Direction) -> BlockState?): BlockState =
            JOINED.entries.fold(plate) { sofar, (side, joined) -> sofar.setValue(joined, beside(side)?.block is StopPlateBlock) }

        /** [blocks], a car's, with its stop plates joined to one another alone, and not to a platform's it stands by. */
        fun joinedWithin(blocks: Map<BlockPos, BlockState>): Map<BlockPos, BlockState> = blocks.mapValues { (cell, state) ->
            if (state.block is StopPlateBlock) joinedTo(state) { side -> blocks[cell.relative(side)] } else state
        }

        private const val PLATE_HEIGHT = 1.0
        private val SHAPE: VoxelShape = box(0.0, 0.0, 0.0, 16.0, PLATE_HEIGHT, 16.0)
    }
}
