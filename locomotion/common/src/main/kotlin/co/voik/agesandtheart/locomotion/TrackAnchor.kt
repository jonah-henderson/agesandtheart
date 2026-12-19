package co.voik.agesandtheart.locomotion

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Where track is held. Placed anywhere a block may be; its spans are kept in [Tracks], which hears of it being placed and
 * taken away however that happens.
 */
class TrackAnchorBlock(properties: Properties) : BaseEntityBlock(properties) {

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = TrackAnchorBlockEntity(pos, state)

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPE

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) Tracks.of(level).addAnchor(pos, level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillAnAnchor = level.getBlockState(pos).`is`(this)
        if (!isStillAnAnchor) Tracks.of(level).removeAnchor(pos, level)
    }

    private companion object {
        val SHAPE: VoxelShape = box(5.0, 5.0, 5.0, 11.0, 11.0, 11.0)
    }
}

/** Holds nothing: it is there so the spans an anchor begins are drawn with it. */
class TrackAnchorBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.TRACK_ANCHOR_ENTITY, pos, state)
