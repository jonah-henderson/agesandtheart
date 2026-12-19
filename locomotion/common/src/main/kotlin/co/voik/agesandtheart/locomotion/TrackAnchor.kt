package co.voik.agesandtheart.locomotion

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.EntityCollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Where track is held. Placed anywhere a block may be; its spans are kept in [Tracks], which hears of it being placed and
 * taken away however that happens. It is drawn by its renderer, as a clamp on its track, and only a player holding track or
 * an anchor sees its block or can pick it out to work it.
 */
open class TrackAnchorBlock(properties: Properties) : BaseEntityBlock(properties) {

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = TrackAnchorBlockEntity(pos, state)

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.INVISIBLE

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val player = (context as? EntityCollisionContext)?.entity as? Player
        return if (player != null && isLookingForAnchors(player)) SHAPE else Shapes.empty()
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) Tracks.of(level).addAnchor(pos, level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillAnAnchor = holdsTrack(level.getBlockState(pos))
        if (!isStillAnAnchor) Tracks.of(level).removeAnchor(pos, level)
    }

    companion object {
        private val SHAPE: VoxelShape = box(5.0, 5.0, 5.0, 11.0, 11.0, 11.0)

        /** Whether [state] holds track: an anchor, or a dock. */
        fun holdsTrack(state: BlockState): Boolean = state.block is TrackAnchorBlock

        /** Whether [player] holds what works anchors, and so is shown them: track, an anchor or a dock. */
        fun isLookingForAnchors(player: Player): Boolean = InteractionHand.entries.any { hand ->
            val item = player.getItemInHand(hand).item
            item is TrackItem || item is TransferItem || item == LocomotionContent.TRACK_ANCHOR || item == LocomotionContent.DOCK
        }
    }
}

/**
 * An anchor where a car stops and lets its riders out, on the side [FACING] says: toward whoever placed it, who stood on
 * the platform.
 */
class DockBlock(properties: Properties) : TrackAnchorBlock(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    companion object {
        val FACING: EnumProperty<Direction> = BlockStateProperties.HORIZONTAL_FACING

        /** The way riders get out of a car at [state], if it is a dock. */
        fun exitSideOf(state: BlockState): Direction? = if (state.block is DockBlock) state.getValue(FACING) else null
    }
}

/** Holds nothing: it is there so the spans an anchor begins are drawn with it. */
class TrackAnchorBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.TRACK_ANCHOR_ENTITY, pos, state)
