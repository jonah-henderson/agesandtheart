package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Booster
import co.voik.agesandtheart.locomotion.track.BoosterPower
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.RailSupports
import co.voik.agesandtheart.locomotion.track.SupportGrip
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.redstone.Orientation

/**
 * A booster, set in the world's grid just beneath gravity track and working the stretch of it over it: powered, it pushes a
 * ball on; unpowered, it brakes it, and holds one it has stopped.
 */
class BoosterBlock(properties: Properties) : Block(properties) {

    init {
        registerDefaultState(defaultBlockState().setValue(POWERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(POWERED)
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, orientation: Orientation?, movedByPiston: Boolean) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston)
        if (level !is ServerLevel) return
        val isPowered = level.hasNeighborSignal(pos)
        if (isPowered == state.getValue(POWERED)) return
        level.setBlock(pos, state.setValue(POWERED, isPowered), UPDATE_CLIENTS)
        Tracks.of(level).powerBooster(pos, isPowered, level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillABooster = level.getBlockState(pos).block is BoosterBlock
        if (!isStillABooster) Tracks.of(level).removeBooster(pos, level)
    }

    companion object {
        val POWERED = BlockStateProperties.POWERED
    }
}

/** A booster, facing the way the player faces along the track, which is the way it pushes a ball from rest. */
class BoosterItem(private val booster: BoosterBlock, properties: Properties) : BeneathTrackItem(booster, properties) {

    override fun placedAt(level: ServerLevel, cell: BlockPos, link: Link, aim: Aim, network: TrackNetwork): BlockState {
        val isPowered = level.hasNeighborSignal(cell)
        val track = network.spanTrackOf(link)
        val along = RailSupports.placeOf(track, link.gauge, cell, SupportGrip.BOTTOM)?.along ?: 0.0
        val facesTowardItsEnd = track.towardAt(along).dot(aim.look) >= 0
        val pushesToward = if (facesTowardItsEnd) link.to.anchor else link.from.anchor
        Tracks.of(level).addBooster(cell, Booster(link.spanned, pushesToward, BoosterPower(isPowered)), level)
        return booster.defaultBlockState().setValue(BoosterBlock.POWERED, isPowered)
    }
}
