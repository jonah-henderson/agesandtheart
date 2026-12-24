package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import io.netty.buffer.ByteBuf
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.BlockParticleOption
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

/** Spans of track mined by aiming at them, without showing or breaking an anchor. */
object MinedSpans {
    private const val LOOKED_ALONG_EVERY = 0.5
    private const val PARTICLES_AT_EACH = 3
    private const val PARTICLES_SPREAD = 0.15

    /**
     * The span mining as [aim] aims would take, where the block aimed at is [hit], if any is; null where it would take none:
     * an anchor shown, and what is set beneath track, are mined themselves, and a turntable's spokes go only with the turntable.
     */
    fun aimedAt(aim: Aim, network: TrackNetwork, level: Level, hit: BlockHitResult?): LookTarget.OfASpan? {
        val cell = hit?.blockPos
        val isMinedItself = cell != null && (TrackItem.isAnAnchor(level, cell) || network.isTakenBeneathTrack(cell))
        if (isMinedItself) return null
        return HandLooks.spanAimed(aim, network, hit?.location?.distanceTo(aim.eye))?.takeUnless { network.isASpoke(it.link) }
    }

    /** The block [link] looks to be made of, for how it sounds and what flies off it. */
    fun materialOf(link: Link, network: TrackNetwork): BlockState {
        val plain = if (link.gauge.isGravity) Blocks.POLISHED_CINNABAR else Blocks.POLISHED_DEEPSLATE
        return (network.lookOf(link) ?: plain).defaultBlockState()
    }

    /**
     * Takes up [link], mined by [player] at [at]: its track item dropped there, and each plain anchor it leaves with no track
     * gone with it, as nothing would show it was there. A station, or any other anchor that is something of itself, stays.
     */
    fun mine(link: Link, at: Vec3, player: ServerPlayer, level: ServerLevel) {
        val tracks = Tracks.of(level)
        val material = materialOf(link, tracks.network)
        for (point in pointsAlong(link, tracks.network)) {
            val spread = PARTICLES_SPREAD
            level.sendParticles(BlockParticleOption(ParticleTypes.BLOCK, material), point.x, point.y, point.z, PARTICLES_AT_EACH, spread, spread, spread, 0.0)
        }
        val sound = material.soundType
        level.playSound(null, BlockPos.containing(at), sound.breakSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * BROKEN_PITCH)
        if (!player.preventsBlockDrops()) Block.popResource(level, BlockPos.containing(at), ItemStack(TrackSpent.itemOf(link.gauge)))
        tracks.removeSpan(link, level)
        for (anchor in link.spanned) if (isLeftBare(anchor, tracks.network, level)) level.removeBlock(anchor, false)
    }

    private fun isLeftBare(anchor: BlockPos, network: TrackNetwork, level: ServerLevel): Boolean {
        if (network.linksAt(anchor).isNotEmpty() || !level.isLoaded(anchor)) return false
        val isPlain = level.getBlockState(anchor).block === LocomotionContent.TRACK_ANCHOR_BLOCK
        val carriesABlock = (level.getBlockEntity(anchor) as? TrackAnchorBlockEntity)?.carried != null
        return isPlain && !carriesABlock
    }

    fun pointsAlong(link: Link, network: TrackNetwork): List<Vec3> {
        val track = network.spanTrackOf(link)
        val count = (track.length / LOOKED_ALONG_EVERY).toInt().coerceAtLeast(1)
        return (0..count).map { track.pointAt(track.length * it / count) }
    }

    private const val BROKEN_PITCH = 0.8f
}

/** A player having mined the span between the anchors [from] and [to]. */
data class MineSpanPayload(val from: BlockPos, val to: BlockPos) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<MineSpanPayload> = TYPE

    companion object {
        val TYPE: CustomPacketPayload.Type<MineSpanPayload> = CustomPacketPayload.Type(Locomotion.id("mine_span"))
        val STREAM_CODEC: StreamCodec<ByteBuf, MineSpanPayload> = StreamCodec.composite(
            BlockPos.STREAM_CODEC, MineSpanPayload::from,
            BlockPos.STREAM_CODEC, MineSpanPayload::to,
            ::MineSpanPayload,
        )

        /** How far past their reach a player's mining is still taken, for the movement between their seeing and the server's. */
        private const val REACH_ALLOWANCE = 1.5

        /** Only a span within reach of a player who may build there; the item drops where the span passes nearest where they look. */
        fun handle(player: ServerPlayer, payload: MineSpanPayload) {
            val level = player.level()
            val network = Tracks.of(level).network
            val link = network.linkSpanning(setOf(payload.from, payload.to)) ?: return
            val aim = Aim.of(player)
            val points = MinedSpans.pointsAlong(link, network).filter { it.distanceTo(aim.eye) <= aim.reach + REACH_ALLOWANCE }
            val at = points.maxByOrNull { it.subtract(aim.eye).normalize().dot(aim.look) } ?: return
            val mayMineIt = player.abilities.mayBuild && !player.isSpectator && level.mayInteract(player, BlockPos.containing(at))
            if (mayMineIt) MinedSpans.mine(link, at, player, level)
        }
    }
}
