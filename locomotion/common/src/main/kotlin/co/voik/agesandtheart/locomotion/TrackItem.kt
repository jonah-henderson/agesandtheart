package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarOnTrack

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import co.voik.agesandtheart.platform.Services
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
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
import net.minecraft.world.phys.Vec3
import java.util.Optional
import java.util.UUID

/**
 * Track with its rails at [gauge]. Used on an anchor it lays a span there from the anchor last reached; used on any other block it
 * places an anchor there, from the player's own, and lays the span to that. Either way it carries on from where it
 * reached. Sneaking, it stops laying from that anchor and does nothing else; with nothing being laid, it starts from the
 * anchor used, or one placed.
 */
class TrackItem(val gauge: Gauge, properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level as? ServerLevel ?: return InteractionResult.SUCCESS
        val player = context.player as? ServerPlayer ?: return InteractionResult.PASS
        val hit = BlockHitResult(context.clickLocation, context.clickedFace, context.clickedPos, context.isInside)
        TrackLaying.used(player, context.hand, hit, gauge, level)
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

        /** The gauge of track [player] holds, in either hand. */
        fun gaugeHeldBy(player: Player): Gauge? =
            InteractionHand.entries.firstNotNullOfOrNull { (player.getItemInHand(it).item as? TrackItem)?.gauge }

        /**
         * How an anchor placed at [target] for track at [gauge] starts out, turned as [turn] says: a wide one's track moved
         * half a block to whichever side of the player's way [hit] fell, as its rails run along a block's edge, unless the
         * player has already moved it.
         */
        fun startingTurn(gauge: Gauge, player: Player, hit: BlockHitResult, target: BlockPos, turn: AnchorTurn): AnchorTurn {
            val isMovedAlready = turn.east != null || turn.south != null
            if (!gauge.runsAlongAnEdge || isMovedAlready) return turn
            val right = Direction.fromYRot(player.yRot.toDouble()).clockWise.unitVec3
            val isRightOfMiddle = hit.location.subtract(Vec3.atCenterOf(target)).dot(right) >= 0
            val moved = right.scale(if (isRightOfMiddle) HALF_A_BLOCK else -HALF_A_BLOCK).add(0.0, turn.offset.y, 0.0)
            return turn.movedTo(moved)
        }

        /** The car on the track through [anchor] and how it rides it, if there is one, its body as [bodyOf] has it. */
        fun carThrough(lines: List<RailLine>, anchor: BlockPos, bodyOf: (RailLine) -> CarBody): CarOnTrack? =
            lines.firstNotNullOfOrNull { line ->
                line.legs.firstOrNull { anchor in it.route }?.let { CarOnTrack(bodyOf(line), line.holdingFor(it.mounting), it.besideFacing) }
            }

        private const val HALF_A_BLOCK = 0.5
    }
}

/** Where each player laying track is laying it from, and how they have turned the anchor they would place next. */
object TrackLaying {
    private data class Laying(val dimension: ResourceKey<Level>, val anchor: BlockPos?, val gauge: Gauge?, val turn: AnchorTurn)

    private val laying = mutableMapOf<UUID, Laying>()

    fun used(player: ServerPlayer, hand: InteractionHand, hit: BlockHitResult, gauge: Gauge, level: ServerLevel) {
        val known = laying[player.uuid]
        val from = known?.anchor?.takeIf { known.dimension == level.dimension() && known.gauge == gauge }
        val turnSet = known?.turn ?: AnchorTurn.NONE
        if (player.isSecondaryUseActive && known?.anchor != null) return stopWith(player, "stopped")
        val startsAfresh = from == null
        val clicked = hit.blockPos
        if (TrackItem.isAnAnchor(level, clicked)) {
            when {
                from == null -> layFrom(player, clicked, gauge, level, "laying_from")
                from == clicked -> stopWith(player, "stopped")
                else -> layTo(player, from, clicked, gauge, level, turnSet)
            }
            return
        }
        val placement = TrackItem.placementFor(player, hand, hit)
        if (!placement.canPlace()) return player.sendOverlayMessage(TrackItem.message("cannot_place"))
        val target = placement.clickedPos
        val turn = TrackItem.startingTurn(gauge, player, hit, target, turnSet)
        if (from != null) {
            val problem = previewOf(from, target, gauge, turn, level).problem
            if (problem != null) return player.sendOverlayMessage(TrackItem.message(problem))
        }
        if (!placeAnchor(player, hand, hit, target, level)) return player.sendOverlayMessage(TrackItem.message("no_anchors"))
        Tracks.of(level).turn(target, turn, level)
        if (startsAfresh || from == null) layFrom(player, target, gauge, level, "laying_from") else layTo(player, from, target, gauge, level, turn)
    }

    private fun previewOf(from: BlockPos, to: BlockPos, gauge: Gauge, turn: AnchorTurn, level: ServerLevel): LayingPreview {
        val lines = RailLines.of(level)
        val car = TrackItem.carThrough(lines.all, from) { lines.bodyOf(it, level) }
        return LayingPreview.of(Tracks.of(level).network, from, to, gauge, turn, level, car)
    }

    private fun layTo(player: ServerPlayer, from: BlockPos, to: BlockPos, gauge: Gauge, level: ServerLevel, turn: AnchorTurn) {
        val tracks = Tracks.of(level)
        val problem = previewOf(from, to, gauge, turn, level).problem
        if (problem != null) return player.sendOverlayMessage(TrackItem.message(problem))
        val refusal = tracks.link(from, to, gauge, level)
        if (refusal != null) return player.sendOverlayMessage(TrackItem.message(refusal.key))
        layFrom(player, to, gauge, level, "laid")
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

    private fun layFrom(player: ServerPlayer, anchor: BlockPos, gauge: Gauge, level: ServerLevel, said: String) {
        tell(player, Laying(level.dimension(), anchor, gauge, AnchorTurn.NONE))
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
