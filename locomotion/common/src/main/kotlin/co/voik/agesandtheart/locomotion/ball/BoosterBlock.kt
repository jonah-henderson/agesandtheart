package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Booster
import co.voik.agesandtheart.locomotion.track.BoosterPower
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.RailSupports
import co.voik.agesandtheart.locomotion.track.SupportGrip
import co.voik.agesandtheart.locomotion.track.SupportPlace
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.redstone.Orientation
import net.minecraft.world.phys.AABB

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

/**
 * A booster, put only by using it where one of the ghosts shown stands, just beneath gravity track; facing the way the player
 * faces along the track, which is the way it pushes a ball from rest.
 */
class BoosterItem(private val booster: BoosterBlock, properties: Properties) : BlockItem(booster, properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.FAIL
        val reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition)
        return placed(context.level, player, context.hand, reachedABlockAt) ?: InteractionResult.FAIL
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult =
        placed(level, player, hand, reachedABlockAt = null) ?: InteractionResult.PASS

    private fun placed(level: Level, player: Player, hand: InteractionHand, reachedABlockAt: Double?): InteractionResult? {
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val aim = Aim.of(player)
        val aimed = BoosterPlacing.aimed(aim, network, level, reachedABlockAt) ?: return null
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val cell = aimed.place.cell
        val isPowered = level.hasNeighborSignal(cell)
        val state = booster.defaultBlockState().setValue(BoosterBlock.POWERED, isPowered)
        level.setBlock(cell, state, Block.UPDATE_ALL)
        val track = network.spanTrackOf(aimed.link)
        val facesTowardItsEnd = track.towardAt(aimed.place.along).dot(aim.look) >= 0
        val pushesToward = if (facesTowardItsEnd) aimed.link.to.anchor else aimed.link.from.anchor
        Tracks.of(level).addBooster(cell, Booster(aimed.link.spanned, pushesToward, BoosterPower(isPowered)), level)
        val sound = state.soundType
        level.playSound(null, cell, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch)
        player.getItemInHand(hand).consume(1, player)
        return InteractionResult.SUCCESS
    }
}

/** Where a booster can go near a player, just beneath gravity track, and which of those places they aim at; the same on both sides. */
object BoosterPlacing {
    private const val BEHIND_A_BLOCK = 0.1
    private const val MARKER_SHRUNK_BY = 0.02

    /** A cell a booster can go in beneath [link]. */
    class Free(val link: Link, val place: SupportPlace) {
        val marker: AABB get() = AABB(place.cell).deflate(MARKER_SHRUNK_BY)
    }

    /** Every cell within [aim]'s reach just beneath gravity track a booster can go in: free of blocks, supports and boosters. */
    fun freeNear(aim: Aim, network: TrackNetwork, level: Level): List<Free> {
        fun isWithinReach(link: Link): Boolean {
            val from = network.pointOf(link.from.anchor)
            val to = network.pointOf(link.to.anchor)
            val span = from.distanceTo(to)
            return from.distanceTo(aim.eye) < span + aim.reach + 1 || to.distanceTo(aim.eye) < span + aim.reach + 1
        }
        fun isNear(place: SupportPlace) = place.cell.distToCenterSqr(aim.eye) < (aim.reach + 1) * (aim.reach + 1)
        fun isFree(place: SupportPlace) =
            place.cell !in network.supports && place.cell !in network.boosters && level.getBlockState(place.cell).canBeReplaced()
        return network.links.filter { it.gauge.isGravity && isWithinReach(it) }.flatMap { link ->
            RailSupports.placesAlong(network.spanTrackOf(link), listOf(SupportGrip.BOTTOM)).filter { isNear(it) && isFree(it) }.map { Free(link, it) }
        }
    }

    fun aimed(aim: Aim, network: TrackNetwork, level: Level, reachedABlockAt: Double?): Free? = aimedAmong(freeNear(aim, network, level), aim, reachedABlockAt)

    /** The free place [aim] meets first, not behind a block it reached [reachedABlockAt] away. */
    fun aimedAmong(free: List<Free>, aim: Aim, reachedABlockAt: Double?): Free? {
        val nearerThan = reachedABlockAt?.plus(BEHIND_A_BLOCK) ?: aim.reach
        return free.mapNotNull { place -> place.marker.clip(aim.eye, aim.end).orElse(null)?.let { place to it.distanceTo(aim.eye) } }
            .filter { (_, distance) -> distance <= nearerThan }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    }
}
