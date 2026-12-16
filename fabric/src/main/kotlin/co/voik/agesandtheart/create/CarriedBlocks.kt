package co.voik.agesandtheart.create

import co.voik.agesandtheart.book.BookFinderBlock
import co.voik.agesandtheart.book.BookFinderFrameBlock
import co.voik.agesandtheart.book.BookLiftFrameBlock
import co.voik.agesandtheart.book.BookLiftShelfBlock
import co.voik.agesandtheart.book.BookWheelBlock
import co.voik.agesandtheart.book.LecternBooks
import co.voik.agesandtheart.book.LecternOpening
import co.voik.agesandtheart.content.ContainmentUnitBlock
import co.voik.agesandtheart.desk.WritersDeskBlock
import co.voik.agesandtheart.optics.HalfSilvered
import co.voik.agesandtheart.optics.Optics
import co.voik.agesandtheart.optics.ReflectorBlock
import co.voik.agesandtheart.optics.ReflectorBlock.Mirror
import co.voik.agesandtheart.station.DryingRackBlock
import com.zurrtum.create.api.contraption.BlockMovementChecks
import com.zurrtum.create.api.contraption.BlockMovementChecks.CheckResult
import com.zurrtum.create.api.contraption.transformable.MovedBlockTransformerRegistries
import com.zurrtum.create.content.contraptions.StructureTransform
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.AmethystClusterBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntityTypes
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.level.block.state.properties.EnumProperty

/**
 * How our blocks are picked up and set down by Create's contraptions: what goes with what, and what becomes of one turned
 * on its side or landed. What has to be set down last is the tag `create:brittle`'s to say, and what a turn about the
 * upright does is each block's own.
 *
 * Loaded only with Create Fly installed.
 */
object CarriedBlocks {

    fun makeKnown() {
        BlockMovementChecks.registerAttachedCheck { state, level, pos, direction ->
            if (goesWith(state, level, pos, direction)) CheckResult.SUCCESS else CheckResult.PASS
        }
        turnsAs(Optics.REFLECTOR, Optics.VERTICAL_REFLECTOR, ReflectorBlock.MIRROR)
        turnsAs(Optics.SPLITTER, Optics.VERTICAL_SPLITTER, HalfSilvered.FACES)
        turnsAs(Optics.MERGER, Optics.VERTICAL_MERGER, HalfSilvered.FACES)
        MovedBlockTransformerRegistries.BLOCK_ENTITY_TRANSFORMERS.register(BlockEntityTypes.LECTERN) { lectern, _ ->
            // The look round an open book waits for is the old block's, and does not come with it.
            if (LecternOpening.isOpen(lectern.blockState)) {
                lectern.level?.scheduleTick(lectern.blockPos, lectern.blockState.block, LecternBooks.TICKS_BETWEEN_LOOKS_ROUND)
            }
        }
    }

    /**
     * Whether the block at [pos] goes wherever the one beside it toward [direction] goes: the rest of something bigger than
     * a block, which is never to be parted, or what it is fixed to.
     */
    private fun goesWith(state: BlockState, level: Level, pos: BlockPos, direction: Direction): Boolean {
        val beside = level.getBlockState(pos.relative(direction))
        return when (val block = state.block) {
            is BookWheelBlock -> {
                val cell = block.form.cell
                cell != null && block.form.cells?.beside(state.getValue(cell), state.getValue(BookWheelBlock.FACING), direction) != null
            }
            is DryingRackBlock -> {
                val isTheLowerHalf = state.getValue(DryingRackBlock.HALF) == DoubleBlockHalf.LOWER
                direction == if (isTheLowerHalf) Direction.UP else Direction.DOWN
            }
            is WritersDeskBlock -> beside.`is`(block) && direction.axis != state.getValue(WritersDeskBlock.FACING).axis
            is BookLiftFrameBlock -> isOfALift(beside) && direction.axis != state.getValue(BookLiftFrameBlock.FACING).axis
            is BookLiftShelfBlock -> isOfALift(beside) && direction.axis != state.getValue(BookLiftShelfBlock.FACING).axis
            is BookFinderBlock -> direction == state.getValue(BookFinderBlock.FACING).opposite
            is BookFinderFrameBlock -> direction == state.getValue(BookFinderFrameBlock.FACING).opposite
            is ContainmentUnitBlock -> direction == Direction.DOWN
            is AmethystClusterBlock -> isOurs(block) && direction == state.getValue(AmethystClusterBlock.FACING).opposite
            else -> false
        }
    }

    private fun isOfALift(state: BlockState): Boolean = state.block is BookLiftFrameBlock || state.block is BookLiftShelfBlock

    private fun isOurs(block: Block): Boolean = block.javaClass.packageName.startsWith("co.voik.agesandtheart")

    /**
     * A housed optic, whose [faces] lie in one plane, made the [level] or the [upright] block as it lands turned: one
     * tipped over is the other.
     */
    private fun turnsAs(level: Block, upright: Block, faces: EnumProperty<Mirror>) {
        fun turned(state: BlockState, transform: StructureTransform): BlockState {
            val carried = ReflectorBlock.carried(state, faces) { face -> transform.rotateFacing(transform.mirrorFacing(face)) }
            val isLevel = carried.getValue(faces).pivot == Direction.Axis.Y
            return (if (isLevel) level else upright).withPropertiesOf(carried)
        }
        for (block in listOf(level, upright)) MovedBlockTransformerRegistries.BLOCK_TRANSFORMERS.register(block, ::turned)
    }
}
