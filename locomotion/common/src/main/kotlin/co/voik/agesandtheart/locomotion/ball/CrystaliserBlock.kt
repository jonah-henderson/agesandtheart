package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.redstone.Orientation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

/**
 * Makes a crystal ball and drops it onto the gravity track beneath, at rest, when used or when a signal arrives: one at a time,
 * so none is made while the last still sits under it.
 */
class CrystaliserBlock(properties: Properties) : Block(properties) {

    init {
        registerDefaultState(defaultBlockState().setValue(TRIGGERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(TRIGGERED)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level is ServerLevel) {
            val refusal = makeABall(level, pos)
            if (refusal != null) player.sendOverlayMessage(message(refusal))
        }
        return InteractionResult.SUCCESS
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, orientation: Orientation?, movedByPiston: Boolean) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston)
        if (level !is ServerLevel) return
        val isPowered = level.hasNeighborSignal(pos)
        if (isPowered == state.getValue(TRIGGERED)) return
        level.setBlock(pos, state.setValue(TRIGGERED, isPowered), UPDATE_CLIENTS)
        if (isPowered) makeABall(level, pos)
    }

    /** Makes a ball on the track beneath [pos], or says why it cannot. */
    private fun makeABall(level: ServerLevel, pos: BlockPos): String? {
        val network = Tracks.of(level).network
        val wanted = Vec3.atBottomCenterOf(pos).subtract(0.0, Gauge.BALL_DIAMETER, 0.0)
        val at = trackNear(network, wanted) ?: return "no_track_beneath"
        val middle = BallRolling.middleOf(network, at)
        val isOneThereStill = level.getEntitiesOfClass(GravityBall::class.java, AABB.ofSize(middle, ROOM, ROOM, ROOM)).isNotEmpty()
        if (isOneThereStill) return "ball_beneath"
        val ball = LocomotionContent.GRAVITY_BALL.create(level, EntitySpawnReason.TRIGGERED) ?: return "ball_beneath"
        ball.setRolling(at)
        level.addFreshEntity(ball)
        level.playSound(null, middle.x, middle.y, middle.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.0f, 1.0f)
        return null
    }

    companion object {
        val TRIGGERED: BooleanProperty = BlockStateProperties.TRIGGERED

        /** How far from just under a crystaliser the track may run for a ball to be dropped onto it, in blocks. */
        private const val REACH = 2.0

        /** How closely track is searched for where it passes nearest. */
        private const val SEARCHED_EVERY = 0.25

        /** How much room about a new ball must be free of another. */
        private const val ROOM = Gauge.BALL_DIAMETER * 1.5

        fun message(what: String): Component = Component.translatable("crystaliser.${Locomotion.MOD_ID}.$what")

        /** The place on gravity track nearest [wanted], where any lies within reach of it. */
        fun trackNear(network: TrackNetwork, wanted: Vec3): BallAt? {
            fun isNearEnough(link: Link): Boolean {
                val reach = network.lengthOf(link) + REACH
                return network.pointOf(link.from.anchor).distanceTo(wanted) < reach
            }
            return network.links.filter { it.gauge.isGravity && isNearEnough(it) }.flatMap { link ->
                val track = BallRolling.trackOf(network, link)
                val count = (track.length / SEARCHED_EVERY).toInt().coerceAtLeast(1)
                (0..count).map { BallAt(link, track.length * it / count, 0.0) to track.pointAt(track.length * it / count).distanceTo(wanted) }
            }.filter { it.second < REACH }.minByOrNull { it.second }?.first
        }
    }
}
