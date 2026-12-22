package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

/**
 * Used on a span of car track, makes it one-way the way the player faces along it; used again, the other way; and again,
 * either way. Cars never run a one-way span against its way. Gravity track and a turntable's spokes take none.
 */
class OneWaySignItem(properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.PASS
        return usedBy(player, context.level, reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition))
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult = usedBy(player, level, reachedABlockAt = null)

    private fun usedBy(player: Player, level: Level, reachedABlockAt: Double?): InteractionResult {
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val aim = Aim.of(player)
        val aimed = HandLooks.spanAimed(aim, network, reachedABlockAt) ?: return InteractionResult.PASS
        if (level !is ServerLevel || player !is ServerPlayer) return InteractionResult.SUCCESS
        val link = aimed.link
        val refusal = when {
            link.gauge.isGravity -> "one_way_on_gravity_track"
            network.isASpoke(link) -> "one_way_on_a_spoke"
            else -> null
        }
        if (refusal != null) {
            player.sendOverlayMessage(TrackItem.message(refusal))
            return InteractionResult.SUCCESS
        }
        val faced = anchorFacedAlong(link, network, aimed.at, aim.look)
        val unfaced = link.endAcrossFrom(faced).anchor
        val now = when (network.oneWayTowardOf(link)) {
            null -> faced
            faced -> unfaced
            else -> null
        }
        Tracks.of(level).setOneWay(link, now)
        player.sendOverlayMessage(TrackItem.message(if (now == null) "both_ways" else "one_way"))
        level.playSound(null, BlockPos.containing(aimed.at), SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 1.0f, 1.0f)
        return InteractionResult.SUCCESS
    }

    /** The anchor at the end of [link] that [look] faces toward along the span, where it is met at [at]. */
    private fun anchorFacedAlong(link: Link, network: TrackNetwork, at: Vec3, look: Vec3): BlockPos {
        val track = network.spanTrackOf(link)
        val count = (track.length / LOOKED_ALONG_EVERY).toInt().coerceAtLeast(1)
        val nearest = (0..count).map { track.length * it / count }.minBy { track.pointAt(it).distanceTo(at) }
        val runsToItsEnd = track.towardAt(nearest).dot(look) >= 0
        val end = track.pointAt(if (runsToItsEnd) track.length else 0.0)
        return listOf(link.from.anchor, link.to.anchor).minBy { network.pointOf(it).distanceTo(end) }
    }

    private companion object {
        const val LOOKED_ALONG_EVERY = 0.25
    }
}
