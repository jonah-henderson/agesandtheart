package co.voik.agesandtheart.book

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Rotation

/**
 * Places around a block as it has them itself: counted from where it stands, as if it faced north. Saved so, they stay
 * right for a block set down somewhere else or turned, as one carried by a contraption of Create's is.
 */
object AsFaced {
    fun placeFrom(block: BlockPos, facing: Direction, place: BlockPos): BlockPos = place.subtract(block).rotate(toNorth(facing))

    fun placeIn(block: BlockPos, facing: Direction, kept: BlockPos): BlockPos = block.offset(kept.rotate(fromNorth(facing)))

    fun directionFrom(facing: Direction, direction: Direction): Direction = toNorth(facing).rotate(direction)

    fun directionIn(facing: Direction, kept: Direction): Direction = fromNorth(facing).rotate(kept)

    private fun toNorth(facing: Direction): Rotation = Rotation.entries.first { it.rotate(facing) == Direction.NORTH }

    private fun fromNorth(facing: Direction): Rotation = Rotation.entries.first { it.rotate(Direction.NORTH) == facing }
}
