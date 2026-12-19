package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.TrackStyle
import co.voik.agesandtheart.platform.Services
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import java.util.Optional
import java.util.UUID

/**
 * Track built as [style]. Used on an anchor it lays a span there from the anchor last reached; used on any other block it
 * places an anchor there, from the player's own, and lays the span to that. Either way it carries on from where it
 * reached. Sneaking, it starts afresh from that anchor instead, laying nothing; and sneaking in the air, it stops.
 */
class TrackItem(val style: TrackStyle, properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level as? ServerLevel ?: return InteractionResult.SUCCESS
        val player = context.player as? ServerPlayer ?: return InteractionResult.PASS
        val hit = BlockHitResult(context.clickLocation, context.clickedFace, context.clickedPos, context.isInside)
        TrackLaying.used(player, context.hand, hit, style, level)
        return InteractionResult.SUCCESS
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (!player.isSecondaryUseActive) return InteractionResult.PASS
        if (player is ServerPlayer && TrackLaying.stop(player)) player.sendOverlayMessage(message("stopped"))
        return InteractionResult.SUCCESS
    }

    companion object {
        fun message(what: String, vararg about: Any): Component = Component.translatable("track.${Locomotion.MOD_ID}.$what", *about)

        /** Whether there is an anchor at [at]: a dock is one too. */
        fun isAnAnchor(level: Level, at: BlockPos): Boolean = TrackAnchorBlock.holdsTrack(level.getBlockState(at))

        /** Placing an anchor where [hit] is: in the block hit where it may be replaced, else in the one before the face hit. */
        fun placementFor(player: Player, hand: InteractionHand, hit: BlockHitResult, stack: ItemStack = ItemStack(LocomotionContent.TRACK_ANCHOR)) =
            BlockPlaceContext(player, hand, stack, hit)

        /** The style of track [player] holds, in either hand. */
        fun styleHeldBy(player: Player): TrackStyle? =
            InteractionHand.entries.firstNotNullOfOrNull { (player.getItemInHand(it).item as? TrackItem)?.style }
    }
}

/** Where each player laying track is laying it from, and how they have turned the anchor they would place next. */
object TrackLaying {
    private data class Laying(val dimension: ResourceKey<Level>, val anchor: BlockPos?, val style: TrackStyle?, val turn: AnchorTurn)

    private val laying = mutableMapOf<UUID, Laying>()

    fun used(player: ServerPlayer, hand: InteractionHand, hit: BlockHitResult, style: TrackStyle, level: ServerLevel) {
        val known = laying[player.uuid]
        val from = known?.anchor?.takeIf { known.dimension == level.dimension() && known.style == style }
        val turn = known?.turn ?: AnchorTurn.NONE
        val startsAfresh = player.isSecondaryUseActive || from == null
        val clicked = hit.blockPos
        if (TrackItem.isAnAnchor(level, clicked)) {
            when {
                from == null || startsAfresh -> layFrom(player, clicked, style, level, "laying_from")
                from == clicked -> stopWith(player, "stopped")
                else -> layTo(player, from, clicked, style, level, turn)
            }
            return
        }
        val placement = TrackItem.placementFor(player, hand, hit)
        if (!placement.canPlace()) return player.sendOverlayMessage(TrackItem.message("cannot_place"))
        val target = placement.clickedPos
        if (from != null && !startsAfresh) {
            val problem = LayingPreview.of(Tracks.of(level).network, from, target, style, turn, level).problem
            if (problem != null) return player.sendOverlayMessage(TrackItem.message(problem))
        }
        if (!placeAnchor(player, hand, hit, target, level)) return player.sendOverlayMessage(TrackItem.message("no_anchors"))
        Tracks.of(level).turn(target, turn, level)
        if (from == null || startsAfresh) layFrom(player, target, style, level, "laying_from") else layTo(player, from, target, style, level, turn)
    }

    private fun layTo(player: ServerPlayer, from: BlockPos, to: BlockPos, style: TrackStyle, level: ServerLevel, turn: AnchorTurn) {
        val tracks = Tracks.of(level)
        val problem = LayingPreview.of(tracks.network, from, to, style, turn, level).problem
        if (problem != null) return player.sendOverlayMessage(TrackItem.message(problem))
        val refusal = tracks.link(from, to, style, level)
        if (refusal != null) return player.sendOverlayMessage(TrackItem.message(refusal.key))
        layFrom(player, to, style, level, "laid")
    }

    /**
     * Places an anchor at [target] as the player would by hand, from their inventory unless they build freely; false where
     * they carry none or it could not be placed.
     */
    private fun placeAnchor(player: ServerPlayer, hand: InteractionHand, hit: BlockHitResult, target: BlockPos, level: ServerLevel): Boolean {
        val stack = if (player.hasInfiniteMaterials()) ItemStack(LocomotionContent.TRACK_ANCHOR) else anchorsCarriedBy(player) ?: return false
        (LocomotionContent.TRACK_ANCHOR as BlockItem).place(TrackItem.placementFor(player, hand, hit, stack))
        return TrackItem.isAnAnchor(level, target)
    }

    private fun anchorsCarriedBy(player: ServerPlayer): ItemStack? {
        val inventory = player.inventory
        return (0..<inventory.containerSize).map(inventory::getItem).firstOrNull { it.`is`(LocomotionContent.TRACK_ANCHOR) }
    }

    private fun layFrom(player: ServerPlayer, anchor: BlockPos, style: TrackStyle, level: ServerLevel, said: String) {
        tell(player, Laying(level.dimension(), anchor, style, AnchorTurn.NONE))
        player.sendOverlayMessage(TrackItem.message(said))
    }

    private fun stopWith(player: ServerPlayer, said: String) {
        stop(player)
        player.sendOverlayMessage(TrackItem.message(said))
    }

    /** How [player] has turned the anchor they would place next. */
    fun turnNext(player: ServerPlayer, turn: AnchorTurn) {
        val known = laying[player.uuid] ?: Laying(player.level().dimension(), null, null, AnchorTurn.NONE)
        laying[player.uuid] = known.copy(turn = turn)
    }

    /** Stops [player] laying; false where they were not. */
    fun stop(player: ServerPlayer): Boolean {
        val wasLaying = laying[player.uuid]?.anchor != null
        tell(player, Laying(player.level().dimension(), null, null, AnchorTurn.NONE))
        return wasLaying
    }

    private fun tell(player: ServerPlayer, now: Laying) {
        laying[player.uuid] = now
        Services.NETWORK.sendToPlayer(player, LayingPayload(Optional.ofNullable(now.anchor), now.turn))
    }

    fun forget() = laying.clear()
}
