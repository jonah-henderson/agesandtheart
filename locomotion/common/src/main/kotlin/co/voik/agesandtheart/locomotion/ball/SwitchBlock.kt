package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.Tracks
import net.minecraft.core.BlockPos
import net.minecraft.world.item.ItemStack
import net.minecraft.world.entity.LivingEntity
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.redstone.Orientation
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * An anchor where gravity track branches: one span in at its back and two out at its front, a ball coming in by the one
 * taking the branch the switch is set to, and one coming in by either branch going on by the one. It faces the way its placer
 * did, so which side is which never changes as track is laid to it. Thrown over by hand or by a redstone pulse. Its block can
 * always be picked out, though nothing collides with it.
 */
class SwitchBlock(properties: Properties) : TrackAnchorBlock(properties) {

    init {
        registerDefaultState(defaultBlockState().setValue(TRIGGERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(TRIGGERED)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = LEVER_SHAPE

    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = Shapes.empty()

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) Tracks.of(level).addSwitch(pos, level)
    }

    /** Faced the way [placer] faces, to the nearest eighth of a turn: its two branches leave that way, and its one span the other. */
    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        super.setPlacedBy(level, pos, state, placer, stack)
        if (level !is ServerLevel || placer == null) return
        val tracks = Tracks.of(level)
        tracks.turn(pos, tracks.network.turnOf(pos).facing(placer.yRot.toDouble(), FACING_STRIDE_DEGREES), level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillASwitch = level.getBlockState(pos).block is SwitchBlock
        if (!isStillASwitch) Tracks.of(level).removeSwitch(pos, level)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level is ServerLevel) Tracks.of(level).throwSwitch(pos, level)
        return InteractionResult.SUCCESS
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, orientation: Orientation?, movedByPiston: Boolean) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston)
        if (level !is ServerLevel) return
        val isPowered = level.hasNeighborSignal(pos)
        if (isPowered == state.getValue(TRIGGERED)) return
        level.setBlock(pos, state.setValue(TRIGGERED, isPowered), UPDATE_CLIENTS)
        if (isPowered) Tracks.of(level).throwSwitch(pos, level)
    }

    companion object {
        private val TRIGGERED = BlockStateProperties.TRIGGERED

        /** The steps a switch's facing is set in as it is placed. */
        const val FACING_STRIDE_DEGREES = 45.0
        private val LEVER_SHAPE: VoxelShape = box(4.0, 0.0, 4.0, 12.0, 10.0, 12.0)
    }
}
