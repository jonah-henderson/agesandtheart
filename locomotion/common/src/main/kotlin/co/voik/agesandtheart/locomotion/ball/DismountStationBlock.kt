package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.Tracks
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState

/** An anchor of gravity track where a ball rolling in is brought to rest, its arm sweeps the ball away, and its rider steps off. */
class DismountStationBlock(properties: Properties) : TrackAnchorBlock(properties) {

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) Tracks.of(level).addDismountStation(pos, level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillAStation = level.getBlockState(pos).block is DismountStationBlock
        if (!isStillAStation) Tracks.of(level).removeDismountStation(pos, level)
    }
}
