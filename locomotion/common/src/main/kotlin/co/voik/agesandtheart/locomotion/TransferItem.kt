package co.voik.agesandtheart.locomotion

import net.minecraft.core.BlockPos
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
 * A transfer, laid from the end of one run of track to the end of another: used on the first anchor and then on the second.
 * Used on the same anchor again, or sneaking in the air, it lays nothing.
 */
class TransferItem(properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level as? ServerLevel ?: return InteractionResult.SUCCESS
        val player = context.player as? ServerPlayer ?: return InteractionResult.PASS
        TransferLaying.used(player, context.clickedPos, level)
        return InteractionResult.SUCCESS
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (!player.isSecondaryUseActive) return InteractionResult.PASS
        if (player is ServerPlayer && TransferLaying.stop(player)) player.sendOverlayMessage(TrackItem.message("transfer_stopped"))
        return InteractionResult.SUCCESS
    }
}

/** The anchor each player laying a transfer is laying it from. */
object TransferLaying {
    private data class From(val dimension: ResourceKey<Level>, val anchor: BlockPos)

    private val laying = mutableMapOf<UUID, From>()

    fun used(player: ServerPlayer, clicked: BlockPos, level: ServerLevel) {
        if (!TrackItem.isAnAnchor(level, clicked)) return player.sendOverlayMessage(TrackItem.message("not_an_anchor"))
        val from = laying[player.uuid]?.takeIf { it.dimension == level.dimension() }?.anchor
        if (from == null || from == clicked) {
            laying[player.uuid] = From(level.dimension(), clicked)
            return player.sendOverlayMessage(TrackItem.message("transfer_from"))
        }
        val refusal = Tracks.of(level).transfer(from, clicked, level)
        if (refusal != null) return player.sendOverlayMessage(TrackItem.message(refusal.key))
        laying.remove(player.uuid)
        player.sendOverlayMessage(TrackItem.message("transfer_laid"))
    }

    /** Stops [player] laying a transfer; false where they were not. */
    fun stop(player: ServerPlayer): Boolean = laying.remove(player.uuid) != null

    fun forget() = laying.clear()
}
