package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.TrackStyle
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import java.util.UUID

/**
 * Track built as [style], laid by using it on one anchor and then the next. Each span laid carries on from the anchor it
 * reached; using it on that anchor again, or in the air while sneaking, stops.
 */
class TrackItem(val style: TrackStyle, properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level
        val isAnAnchor = level.getBlockState(context.clickedPos).`is`(LocomotionContent.TRACK_ANCHOR_BLOCK)
        if (!isAnAnchor) return InteractionResult.PASS
        val player = context.player as? ServerPlayer
        if (level is ServerLevel && player != null) TrackLaying.clicked(player, context.clickedPos, style, level)
        return InteractionResult.SUCCESS
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (!player.isSecondaryUseActive) return InteractionResult.PASS
        if (player is ServerPlayer && TrackLaying.stop(player)) player.sendOverlayMessage(message("stopped"))
        return InteractionResult.SUCCESS
    }

    companion object {
        fun message(what: String, vararg about: Any): Component = Component.translatable("track.${Locomotion.MOD_ID}.$what", *about)
    }
}

/** Where each player laying track is laying it from. */
object TrackLaying {
    private data class LayingFrom(val dimension: ResourceKey<Level>, val anchor: BlockPos, val style: TrackStyle)

    private val layingFrom = mutableMapOf<UUID, LayingFrom>()

    fun clicked(player: ServerPlayer, anchor: BlockPos, style: TrackStyle, level: ServerLevel) {
        val from = layingFrom[player.uuid]?.takeIf { it.dimension == level.dimension() && it.style == style }
        when {
            from == null -> {
                layingFrom[player.uuid] = LayingFrom(level.dimension(), anchor, style)
                player.sendOverlayMessage(TrackItem.message("laying_from"))
            }
            from.anchor == anchor -> {
                layingFrom.remove(player.uuid)
                player.sendOverlayMessage(TrackItem.message("stopped"))
            }
            else -> layTo(player, from, anchor, level)
        }
    }

    private fun layTo(player: ServerPlayer, from: LayingFrom, anchor: BlockPos, level: ServerLevel) {
        val refusal = Tracks.of(level).link(from.anchor, anchor, from.style, level)
        if (refusal != null) {
            player.sendOverlayMessage(TrackItem.message(refusal.key))
            return
        }
        layingFrom[player.uuid] = from.copy(anchor = anchor)
        player.sendOverlayMessage(TrackItem.message("laid"))
    }

    /** Stops [player] laying; false where they were not. */
    fun stop(player: ServerPlayer): Boolean = layingFrom.remove(player.uuid) != null

    fun forget() = layingFrom.clear()
}
