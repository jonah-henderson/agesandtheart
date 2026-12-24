package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.track.DoorSide
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvent
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.phys.Vec3

/**
 * A car's doors: its doors, trapdoors and fence gates, each on the side of the car it is in, as the car faces. A door or gate
 * is in a wall, the side its wall is toward from the car's middle; a trapdoor lies in the roof or the floor.
 */
object CarDoors {
    fun isADoor(state: BlockState): Boolean {
        val isOfAKindThatOpens = state.`is`(BlockTags.DOORS) || state.`is`(BlockTags.TRAPDOORS) || state.`is`(BlockTags.FENCE_GATES)
        return isOfAKindThatOpens && state.hasProperty(BlockStateProperties.OPEN)
    }

    /** Whether [state], a door, is one people go through: a door or a gate, and not a trapdoor, often left open for its looks. */
    fun isInADoorway(state: BlockState): Boolean = !state.`is`(BlockTags.TRAPDOORS)

    fun isOpen(state: BlockState): Boolean = state.getValue(BlockStateProperties.OPEN)

    /** Every door of [body], by its cell, on the side of the car it is in; a door's two halves each. */
    fun sidesOf(body: CarBody): Map<BlockPos, DoorSide> {
        val box = body.box
        val middle = Vec3((box.minX() + box.maxX() + 1) / 2.0, (box.minY() + box.maxY() + 1) / 2.0, (box.minZ() + box.maxZ() + 1) / 2.0)
        return body.blocks.filterValues(::isADoor).mapValues { (cell, state) -> sideOf(cell, state, middle) }
    }

    private fun sideOf(cell: BlockPos, state: BlockState, middle: Vec3): DoorSide {
        val centre = Vec3.atCenterOf(cell)
        if (!state.hasProperty(BlockStateProperties.HORIZONTAL_FACING) || state.`is`(BlockTags.TRAPDOORS)) {
            return if (centre.y >= middle.y) DoorSide.TOP else DoorSide.BOTTOM
        }
        return when (state.getValue(BlockStateProperties.HORIZONTAL_FACING).axis) {
            Direction.Axis.X -> if (centre.x < middle.x) DoorSide.LEFT else DoorSide.RIGHT
            else -> if (centre.z < middle.z) DoorSide.FRONT else DoorSide.BACK
        }
    }

    /** The cells of the door at [cell] in [blocks]: both halves of a door, and the one cell of anything else. */
    fun wholeDoorAt(cell: BlockPos, blocks: Map<BlockPos, BlockState>): List<BlockPos> {
        val state = blocks[cell] ?: return emptyList()
        if (!state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) return listOf(cell)
        val other = if (state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER) cell.above() else cell.below()
        return if (blocks[other]?.block == state.block) listOf(cell, other) else listOf(cell)
    }

    /** [state], a door, opened or shut. */
    fun turned(state: BlockState, open: Boolean): BlockState = state.setValue(BlockStateProperties.OPEN, open)

    /** Opens or shuts the door standing at [position], as a hand would, with its sound; a door's two halves together. */
    fun setInTheWorld(level: ServerLevel, position: BlockPos, open: Boolean) {
        val state = level.getBlockState(position)
        if (!isADoor(state) || isOpen(state) == open) return
        val block = state.block
        if (block is DoorBlock) {
            block.setOpen(null, level, state, position, open)
            return
        }
        level.setBlock(position, turned(state, open), Block.UPDATE_ALL)
        heard(level, Vec3.atCenterOf(position), state, open)
    }

    /** The sound of [state], a door, opening or shutting at [at]. */
    fun heard(level: ServerLevel, at: Vec3, state: BlockState, open: Boolean) {
        level.playSound(null, at.x, at.y, at.z, soundOf(state, open), SoundSource.BLOCKS, 1.0f, 1.0f)
    }

    private fun soundOf(state: BlockState, open: Boolean): SoundEvent = when (val block = state.block) {
        is DoorBlock -> if (open) block.type().doorOpen() else block.type().doorClose()
        is FenceGateBlock -> if (open) SoundEvents.FENCE_GATE_OPEN else SoundEvents.FENCE_GATE_CLOSE
        else -> when {
            state.`is`(Blocks.IRON_TRAPDOOR) -> if (open) SoundEvents.IRON_TRAPDOOR_OPEN else SoundEvents.IRON_TRAPDOOR_CLOSE
            else -> if (open) SoundEvents.WOODEN_TRAPDOOR_OPEN else SoundEvents.WOODEN_TRAPDOOR_CLOSE
        }
    }
}
