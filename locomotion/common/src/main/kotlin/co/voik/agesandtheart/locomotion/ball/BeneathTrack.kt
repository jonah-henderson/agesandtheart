package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.body.Aim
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
import net.minecraft.world.phys.AABB

/** A block that snaps to gravity track: where along each span it may go, shown as ghosts while it is held. */
interface SnapsToGravityTrack {
    /** The cells along [link] it may go in, free or not. */
    fun placesAlong(network: TrackNetwork, link: Link): List<BlockPos>
}

/**
 * A block set in the world's grid just beneath gravity track, put only by using it where one of the ghosts shown while it is
 * held stands.
 */
abstract class BeneathTrackItem(block: Block, properties: Properties) : BlockItem(block, properties), SnapsToGravityTrack {

    override fun placesAlong(network: TrackNetwork, link: Link): List<BlockPos> =
        RailSupports.placesAlong(network.spanTrackOf(link), link.gauge, listOf(SupportGrip.BOTTOM)).map(SupportPlace::cell)

    /** Records the block about to go in [cell] beneath [link], put by [aim], and gives the state it goes in as. */
    abstract fun placedAt(level: ServerLevel, cell: BlockPos, link: Link, aim: Aim, network: TrackNetwork): BlockState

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
        val aimed = BeneathTrackPlacing.aimed(this, aim, network, level, reachedABlockAt) ?: return null
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val cell = aimed.cell
        val state = placedAt(level, cell, aimed.link, aim, network)
        level.setBlock(cell, state, Block.UPDATE_ALL)
        val sound = state.soundType
        level.playSound(null, cell, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch)
        player.getItemInHand(hand).consume(1, player)
        return InteractionResult.SUCCESS
    }
}

/** Where a block that snaps to gravity track can go near a player, and which of those places they aim at; the same on both sides. */
object BeneathTrackPlacing {
    private const val BEHIND_A_BLOCK = 0.1
    private const val MARKER_SHRUNK_BY = 0.02

    /** A cell a block can go in by [link]. */
    class Free(val link: Link, val cell: BlockPos) {
        val marker: AABB get() = AABB(cell).deflate(MARKER_SHRUNK_BY)
    }

    /** Every cell within [aim]'s reach that [snapping] may go in by gravity track: free of blocks and of all set beneath track. */
    fun freeNear(snapping: SnapsToGravityTrack, aim: Aim, network: TrackNetwork, level: Level): List<Free> {
        fun isWithinReach(link: Link): Boolean {
            val from = network.pointOf(link.from.anchor)
            val to = network.pointOf(link.to.anchor)
            val span = from.distanceTo(to)
            return from.distanceTo(aim.eye) < span + aim.reach + 1 || to.distanceTo(aim.eye) < span + aim.reach + 1
        }
        fun isNear(cell: BlockPos) = cell.distToCenterSqr(aim.eye) < (aim.reach + 1) * (aim.reach + 1)
        fun isFree(cell: BlockPos) = !network.isTakenBeneathTrack(cell) && level.getBlockState(cell).canBeReplaced()
        return network.links.filter { it.gauge.isGravity && isWithinReach(it) }.flatMap { link ->
            snapping.placesAlong(network, link).filter { isNear(it) && isFree(it) }.map { Free(link, it) }
        }.distinctBy(Free::cell)
    }

    fun aimed(snapping: SnapsToGravityTrack, aim: Aim, network: TrackNetwork, level: Level, reachedABlockAt: Double?): Free? =
        aimedAmong(freeNear(snapping, aim, network, level), aim, reachedABlockAt)

    /** The free place [aim] meets first, not behind a block it reached [reachedABlockAt] away. */
    fun aimedAmong(free: List<Free>, aim: Aim, reachedABlockAt: Double?): Free? {
        val nearerThan = reachedABlockAt?.plus(BEHIND_A_BLOCK) ?: aim.reach
        return free.mapNotNull { place -> place.marker.clip(aim.eye, aim.end).orElse(null)?.let { place to it.distanceTo(aim.eye) } }
            .filter { (_, distance) -> distance <= nearerThan }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    }
}
