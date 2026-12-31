package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.ball.CrystaliserBlock
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarOnTrack

import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.LinkRefusal
import co.voik.agesandtheart.locomotion.track.TurntableRefusal
import co.voik.agesandtheart.locomotion.track.WideEdges
import co.voik.agesandtheart.platform.Services
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.Optional
import java.util.UUID
import java.util.function.Consumer

/**
 * Track with its rails at [gauge], one item spent for each span laid ([TrackSpent]). Used on an anchor it lays a span there from
 * the anchor last reached; used on any other block it places an anchor there, which costs nothing, and lays the span to that. Either way it carries on from where it
 * reached. Sneaking, it stops laying from that anchor and does nothing else; with nothing being laid, it starts from the
 * anchor used, or one placed. Aimed at a turntable's deck end with no track, it attaches an anchor there ([DeckEnds]).
 */
class TrackItem(val gauge: Gauge, properties: Properties) : Item(properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level as? ServerLevel ?: return InteractionResult.SUCCESS
        val player = context.player as? ServerPlayer ?: return InteractionResult.PASS
        val reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition)
        val deckEnd = DeckEnds.aimed(Aim.of(player), Tracks.of(level).network, reachedABlockAt, gauge)
        if (deckEnd != null) {
            TrackLaying.attached(player, context.hand, deckEnd, gauge, level)
            return InteractionResult.SUCCESS
        }
        val clicked = BlockHitResult(context.clickLocation, context.clickedFace, context.clickedPos, context.isInside)
        val snapped = snappedBeneathACrystaliser(clicked, gauge, level)
        // Snapping to an anchor, a deck end or a crystaliser comes before regauging a span the aim passes on the way.
        val snapsToSomething = isAnAnchor(level, context.clickedPos) || snapped !== clicked
        if (!snapsToSomething && regaugedTheSpanAimedAt(player, level, BlockReached(context.clickedPos, reachedABlockAt))) return InteractionResult.SUCCESS
        TrackLaying.used(player, context.hand, snapped, gauge, level)
        return InteractionResult.SUCCESS
    }

    override fun appendHoverText(
        stack: ItemStack,
        context: Item.TooltipContext,
        display: TooltipDisplay,
        lines: Consumer<Component>,
        flag: TooltipFlag,
    ) {
        super.appendHoverText(stack, context, display, lines, flag)
        lines.accept(message("tooltip", Component.keybind(NEXT_AXIS_KEY), Component.keybind(NEXT_NUDGE_KEY)).withStyle(ChatFormatting.GRAY))
        lines.accept(message("tooltip_mode", Component.keybind(LAYING_MODE_KEY)).withStyle(ChatFormatting.GRAY))
        lines.accept(message("tooltip_square", Component.keybind(SQUARE_KEY)).withStyle(ChatFormatting.GRAY))
        lines.accept(message("tooltip_hold", Component.keybind(HOLD_PREVIEW_KEY)).withStyle(ChatFormatting.GRAY))
    }

    /** Aimed at a turntable's free deck end, attaches track there; sneaking, stops laying. */
    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (!player.isSecondaryUseActive) {
            val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
            val deckEnd = DeckEnds.aimed(Aim.of(player), network, reachedABlockAt = null, gauge)
            if (deckEnd != null) {
                if (player is ServerPlayer && level is ServerLevel) TrackLaying.attached(player, hand, deckEnd, gauge, level)
                return InteractionResult.SUCCESS
            }
            if (gravitySpanToRegauge(Aim.of(player), network, level, reached = null) == null) return InteractionResult.PASS
            if (player is ServerPlayer && level is ServerLevel) regaugedTheSpanAimedAt(player, level, reached = null)
            return InteractionResult.SUCCESS
        }
        if (player is ServerPlayer && TrackLaying.stop(player)) player.sendOverlayMessage(message("stopped"))
        return InteractionResult.SUCCESS
    }

    /** Makes the gravity track of the other kind [player] aims at this item's kind, open or closed; false where they aim at none. */
    private fun regaugedTheSpanAimedAt(player: ServerPlayer, level: ServerLevel, reached: BlockReached?): Boolean {
        if (player.isSecondaryUseActive) return false
        val tracks = Tracks.of(level)
        val link = gravitySpanToRegauge(Aim.of(player), tracks.network, level, reached) ?: return false
        val before = tracks.network
        tracks.regauge(link, gauge, level)
        TrackSpent.settle(player, before, tracks.network)
        return true
    }

    /** The gravity track of the other kind than this item's that [aim] meets first, nearer than the block it [reached], if any. */
    private fun gravitySpanToRegauge(aim: Aim, network: TrackNetwork, level: Level, reached: BlockReached?): Link? {
        if (!gauge.isGravity) return null
        val link = AimedSpans.aimed(aim, network, level, reached)?.link ?: return null
        return link.takeIf { it.gauge.isGravity && it.gauge != gauge }
    }

    companion object {
        /** The names of the keys that turn the next anchor and move it, as `TrackKeys` maps them. */
        private const val NEXT_AXIS_KEY = "key.${Locomotion.MOD_ID}.next_axis"
        private const val NEXT_NUDGE_KEY = "key.${Locomotion.MOD_ID}.next_nudge"
        private const val LAYING_MODE_KEY = "key.${Locomotion.MOD_ID}.laying_mode"
        private const val SQUARE_KEY = "key.${Locomotion.MOD_ID}.square_to_the_world"
        private const val HOLD_PREVIEW_KEY = "key.${Locomotion.MOD_ID}.hold_preview"

        /** How far from a player the anchor of a preview they hold in place may be, in blocks. */
        const val HELD_WITHIN = 32.0

        fun message(what: String, vararg about: Any): MutableComponent = Component.translatable("track.${Locomotion.MOD_ID}.$what", *about)

        /**
         * Problems laying track that are shown and never said: the ghost or the snap points already show them, or the click that
         * would meet them does nothing.
         */
        private val SHOWN_NOT_SAID = setOf(
            "straight_not_ahead",
            LinkRefusal.NOT_AN_ANCHOR.key,
            LinkRefusal.TURNTABLE_DECK.key,
            LinkRefusal.TRANSFER_ON_GRAVITY_TRACK.key,
            LinkRefusal.GRAVITY_TRACK_BRANCHING.key,
            LinkRefusal.SWITCH_TAKES_ONLY_GRAVITY_TRACK.key,
            LinkRefusal.SPINNER_TAKES_TRACK_ABOUT_IT.key,
            LinkRefusal.SWITCH_TAKES_TRACK_AT_ITS_ENDS.key,
            TurntableRefusal.ON_GRAVITY_TRACK.key,
        )

        fun isSaid(problem: String): Boolean = problem !in SHOWN_NOT_SAID

        /** [player] told of [problem] laying track, where it is one that is said. */
        fun tellOf(player: Player, problem: String, vararg about: Any) {
            if (isSaid(problem)) player.sendOverlayMessage(message(problem, *about))
        }

        /** Whether there is an anchor at [at]: a dock is one too. */
        fun isAnAnchor(level: Level, at: BlockPos): Boolean = TrackAnchorBlock.holdsTrack(level.getBlockState(at))

        /** Placing an anchor where [hit] is: in the block hit where it may be replaced, else in the one before the face hit. */
        fun placementFor(player: Player, hand: InteractionHand, hit: BlockHitResult, stack: ItemStack = ItemStack(LocomotionContent.TRACK_ANCHOR)) =
            BlockPlaceContext(player, hand, stack, hit)

        /** How many blocks beneath a crystaliser the anchor of gravity track laid to it goes, so its ball drops straight onto the track. */
        private const val CRYSTALISER_ANCHOR_BENEATH = 3

        /**
         * [hit], or where it falls on a crystaliser while gravity track is held, as if the cell beneath it that track should
         * pass through were clicked instead.
         */
        fun snappedBeneathACrystaliser(hit: BlockHitResult, gauge: Gauge, level: Level): BlockHitResult {
            val isOnACrystaliser = hit.type == HitResult.Type.BLOCK && level.getBlockState(hit.blockPos).block is CrystaliserBlock
            if (!gauge.isGravity || !isOnACrystaliser) return hit
            val beneath = hit.blockPos.below(CRYSTALISER_ANCHOR_BENEATH)
            return BlockHitResult(Vec3.atCenterOf(beneath), Direction.UP, beneath, true)
        }

        /** The gauge of track [player] holds, in either hand. */
        fun gaugeHeldBy(player: Player): Gauge? =
            InteractionHand.entries.firstNotNullOfOrNull { (player.getItemInHand(it).item as? TrackItem)?.gauge }

        /**
         * How an anchor placed at [target] for track at [gauge] starts out, turned as [turn] says. One placed [isLone], with
         * nothing being laid to it, faces the way the player does, [yRot], unless they turned its yaw, and a wide one's track is moved
         * half a block to whichever side of the player's way [hit] fell, as its rails run along a block's edge, unless the
         * player has already moved it; one laid to is put on the edge its span runs along as [LayingPreview] does.
         */
        fun startingTurn(gauge: Gauge, yRot: Float, hit: BlockHitResult, target: BlockPos, turn: AnchorTurn, isLone: Boolean): AnchorTurn {
            val faced = if (isLone) turn.facing(yRot.toDouble(), LOOK_STRIDE_DEGREES) else turn
            val isMovedAlready = turn.east != null || turn.south != null
            if (!gauge.runsAlongAnEdge || isMovedAlready || !isLone) return faced
            val right = Direction.fromYRot(yRot.toDouble()).clockWise.unitVec3
            val isRightOfMiddle = hit.location.subtract(Vec3.atCenterOf(target)).dot(right) >= 0
            return WideEdges.movedAcross(faced, right, if (isRightOfMiddle) HALF_A_BLOCK else -HALF_A_BLOCK)
        }

        /** The car that has run on the track through [anchor] and how it rides it, if there is one, its body as [bodyOf] has it. */
        fun carThrough(lines: List<RailLine>, anchor: BlockPos, bodyOf: (RailLine) -> CarBody): CarOnTrack? =
            lines.firstNotNullOfOrNull { line ->
                line.knownMountings.firstOrNull { anchor in it.route }?.let { CarOnTrack(bodyOf(line), line.holdingFor(it.mounting), it.besideFacing) }
            }

        private const val HALF_A_BLOCK = 0.5

        /** The steps a lone anchor's facing snaps to. */
        private const val LOOK_STRIDE_DEGREES = 45.0
    }
}

/** Where each player laying track is laying it from, and how they have turned the anchor they would place next. */
object TrackLaying {
    private data class Laying(
        val dimension: ResourceKey<Level>,
        val anchor: BlockPos?,
        val gauge: Gauge?,
        val turn: AnchorTurn,
        val leaving: Leaving = Leaving.FREE_SIDE,
    )

    private val laying = mutableMapOf<UUID, Laying>()

    /** How each player's clicks lay track, where they chose other than smoothly. */
    private val modes = mutableMapOf<UUID, LayingMode>()

    /** The players holding the key that squares the ends of what they lay to the world. */
    private val squaring = mutableSetOf<UUID>()

    fun setMode(player: ServerPlayer, mode: LayingMode) {
        modes[player.uuid] = mode
    }

    fun setSquaring(player: ServerPlayer, isHeld: Boolean) {
        if (isHeld) squaring += player.uuid else squaring -= player.uuid
    }

    private fun isSquaring(player: ServerPlayer): Boolean = player.uuid in squaring

    /** [player] using track in [hand] where [hit] is, looking [yRot] round. */
    fun used(player: ServerPlayer, hand: InteractionHand, hit: BlockHitResult, gauge: Gauge, level: ServerLevel, yRot: Float = player.yRot) {
        letGoOfAGoneAnchor(player, level)
        val known = laying[player.uuid]
        val from = known?.anchor?.takeIf { known.dimension == level.dimension() && known.gauge == gauge }
        val turnSet = known?.turn ?: AnchorTurn.NONE
        if (player.isSecondaryUseActive && known?.anchor != null) return stopWith(player, "stopped")
        val startsAfresh = from == null
        val clicked = hit.blockPos
        val mode = modes[player.uuid] ?: LayingMode.SMOOTH
        val network = Tracks.of(level).network
        val isAnUnsnappedAnchor = TrackItem.isAnAnchor(level, clicked) && clicked != from && !network.takesTrackAt(clicked, gauge)
        if (isAnUnsnappedAnchor) return
        if (from != null && mode.isStraight) {
            val target = if (TrackItem.isAnAnchor(level, clicked)) clicked else TrackItem.placementFor(player, hand, hit).takeIf { it.canPlace() }?.clickedPos
            if (target == null) return player.sendOverlayMessage(TrackItem.message("cannot_place"))
            if (target == from) return stopWith(player, "stopped")
            return layCourse(player, hand, from, target, gauge, mode, turnSet, known.leaving, level)
        }
        if (TrackItem.isAnAnchor(level, clicked)) {
            when {
                from == null -> {
                    if (isSquaring(player)) squareToTheWorld(clicked, gauge, level)
                    layFrom(player, clicked, gauge, level)
                }
                from == clicked -> stopWith(player, "stopped")
                else -> layTo(player, hand, from, clicked, gauge, level, turnSet, known.leaving, WideEdges.sideOf(from, clicked, hit.location))
            }
            return
        }
        val placement = TrackItem.placementFor(player, hand, hit)
        if (!placement.canPlace()) return player.sendOverlayMessage(TrackItem.message("cannot_place"))
        val target = placement.clickedPos
        val startingTurn = TrackItem.startingTurn(gauge, yRot, hit, target, turnSet, isLone = from == null)
        val side = from?.let { WideEdges.sideOf(it, target, hit.location) } ?: 1
        val preview = from?.let { previewOf(it, target, gauge, startingTurn, level, known.leaving, side, isSquaring(player)) }
        preview?.problem?.let { return TrackItem.tellOf(player, it) }
        val turn = preview?.edgeTurns?.get(target) ?: startingTurn
        if (preview != null && !TrackSpent.hasEnough(player, gauge, preview.spansLaid)) return player.sendOverlayMessage(TrackItem.message("no_track"))
        if (!placeAnchor(player, hand, hit, target, level)) return player.sendOverlayMessage(TrackItem.message("cannot_place"))
        Tracks.of(level).turn(target, turn, level)
        if (startsAfresh || from == null) layFrom(player, target, gauge, level) else layTo(player, hand, from, target, gauge, level, turn, known.leaving, side, isToNew = true)
    }

    /**
     * Attaches a new anchor to the turntable's deck at [deckEnd], from [player]'s inventory as [placeAnchor] does, and lays
     * on from it, or to it from the anchor they were laying from. The deck's gauge is the only one attached to it.
     */
    fun attached(player: ServerPlayer, hand: InteractionHand, deckEnd: DeckEnd, gauge: Gauge, level: ServerLevel) {
        val tracks = Tracks.of(level)
        val refusal = when (deckEnd.kind) {
            DeckEndKind.DECK -> "turntable_gauge".takeIf { tracks.network.turntableAt(deckEnd.pivot)?.gauge != gauge }
            DeckEndKind.SPINNER_OUTER -> "spinner_gauge".takeIf { gauge != Gauge.GRAVITY }
            DeckEndKind.SPINNER_BELOW, DeckEndKind.SPINNER_ABOVE -> "spinner_entry_gauge".takeIf { !gauge.isGravity }
            DeckEndKind.SWITCH_END -> "switch_takes_only_gravity_track".takeIf { !gauge.isGravity }
        }
        if (refusal != null) return player.sendOverlayMessage(TrackItem.message(refusal))
        if (!level.getBlockState(deckEnd.anchor).canBeReplaced()) return player.sendOverlayMessage(TrackItem.message("cannot_place"))
        letGoOfAGoneAnchor(player, level)
        val known = laying[player.uuid]
        val from = known?.anchor?.takeIf { known.dimension == level.dimension() && known.gauge == gauge }
        val hit = BlockHitResult(deckEnd.at, Direction.UP, deckEnd.anchor, false)
        val spansNeeded = if (from == null) 1 else 2
        if (!TrackSpent.hasEnough(player, gauge, spansNeeded)) return player.sendOverlayMessage(TrackItem.message("no_track"))
        if (!placeAnchor(player, hand, hit, deckEnd.anchor, level)) return player.sendOverlayMessage(TrackItem.message("cannot_place"))
        val before = tracks.network
        if (deckEnd.kind == DeckEndKind.DECK) tracks.attachToDeck(deckEnd.pivot, deckEnd.heading, deckEnd.anchor, level)
        else tracks.attachAt(deckEnd, gauge, level)
        TrackSpent.settle(player, before, tracks.network)
        if (from == null) return layFrom(player, deckEnd.anchor, gauge, level)
        layTo(player, hand, from, deckEnd.anchor, gauge, level, AnchorTurn.NONE, known.leaving)
    }

    private fun previewOf(
        from: BlockPos,
        to: BlockPos,
        gauge: Gauge,
        turn: AnchorTurn,
        level: ServerLevel,
        leaving: Leaving,
        side: Int = 1,
        squaresEnds: Boolean = false,
        isToNew: Boolean = false,
    ): LayingPreview {
        val lines = RailLines.of(level)
        val car = TrackItem.carThrough(lines.all, from) { lines.bodyOf(it, level) }
        val network = Tracks.of(level).network
        return LayingPreview.of(network, from, to, gauge, turn, level, car, leaving, side = side, squaresEnds = squaresEnds, isToNew = isToNew || to !in network.anchors)
    }

    /**
     * The anchor at [anchor] squared to the world from the way it aims now, unless it is a turntable's pivot; one laid from
     * with track at [gauge] that runs along an edge keeps the offset that sets it there.
     */
    private fun squareToTheWorld(anchor: BlockPos, gauge: Gauge, level: ServerLevel) {
        val tracks = Tracks.of(level)
        val network = tracks.network
        if (network.isATurntable(anchor)) return
        val turn = network.turnOf(anchor)
        val square = turn.squaredToTheWorld(network.aimOf(anchor))
        tracks.turn(anchor, if (gauge.runsAlongAnEdge) square.copy(east = turn.east, up = turn.up, south = turn.south) else square, level)
    }

    /**
     * Lays a straight course from [from] toward [target], placing an anchor at each of its stops not one already, from
     * [player]'s inventory as [placeAnchor] does, and linking each to the one before; nothing at all where any of it is wrong
     * or they carry too few anchors.
     */
    private fun layCourse(
        player: ServerPlayer,
        hand: InteractionHand,
        from: BlockPos,
        target: BlockPos,
        gauge: Gauge,
        mode: LayingMode,
        turn: AnchorTurn,
        leaving: Leaving,
        level: ServerLevel,
    ) {
        val tracks = Tracks.of(level)
        val lines = RailLines.of(level)
        val car = TrackItem.carThrough(lines.all, from) { lines.bodyOf(it, level) }
        val course = StraightCourses.of(tracks.network, from, target, gauge, mode, turn, level, car, leaving)
        course.problem?.let { return player.sendOverlayMessage(TrackItem.message(it)) }
        if (!TrackSpent.hasEnough(player, gauge, course.spansLaid)) return player.sendOverlayMessage(TrackItem.message("no_track"))
        val placed = course.stops.filter { !TrackItem.isAnAnchor(level, it.at) }
        course.startTurn?.let { tracks.turn(from, it, level) }
        val before = tracks.network
        var reached = from
        try {
            for ((index, stop) in course.stops.withIndex()) {
                if (stop in placed) {
                    val hit = BlockHitResult(Vec3.atCenterOf(stop.at), Direction.UP, stop.at, false)
                    if (!placeAnchor(player, hand, hit, stop.at, level)) return player.sendOverlayMessage(TrackItem.message("cannot_place"))
                    tracks.turn(stop.at, stop.turn, level)
                }
                val leavingHere = if (index == 0) leaving else Leaving.FREE_SIDE
                val problem = laidOrWhyNot(player, hand, course.legs[index], gauge, leavingHere, level, course.onTheWay)
                if (problem != null) return TrackItem.tellOf(player, problem)
                reached = stop.at
            }
        } finally {
            TrackSpent.settle(player, before, tracks.network)
        }
        layFrom(player, reached, gauge, level)
    }

    /**
     * Lays what [preview] shows, placing the anchors it goes through on the way from [player]'s inventory as [placeAnchor] does;
     * why it could not, as a message's key, or null.
     */
    private fun laidOrWhyNot(
        player: ServerPlayer,
        hand: InteractionHand,
        preview: LayingPreview,
        gauge: Gauge,
        leaving: Leaving,
        level: ServerLevel,
        lettingGoOf: Set<BlockPos> = emptySet(),
    ): String? {
        val tracks = Tracks.of(level)
        var start = preview.from
        fun linkedOn(to: BlockPos): String? {
            val leavingHere = if (start == preview.from) leaving else Leaving.FREE_SIDE
            val isToNew = to == preview.to && preview.isToNew
            return tracks.link(start, to, gauge, level, leaving = leavingHere, lettingGoOf = lettingGoOf, isToNew = isToNew)?.key.also { start = to }
        }
        for (anchor in preview.inBetween) {
            val hit = BlockHitResult(Vec3.atCenterOf(anchor.at), Direction.UP, anchor.at, false)
            if (!placeAnchor(player, hand, hit, anchor.at, level)) return "cannot_place"
            tracks.turn(anchor.at, anchor.turn, level)
            tracks.holdAim(anchor.at, anchor.aim, level)
            linkedOn(anchor.at)?.let { return it }
        }
        return linkedOn(preview.to)
    }

    /**
     * Lays track from [from] to [to], wide track on the edge of the blocks to [side] of it where neither end says which;
     * [isToNew] where the anchor at [to] was placed by the same click.
     */
    private fun layTo(
        player: ServerPlayer,
        hand: InteractionHand,
        from: BlockPos,
        to: BlockPos,
        gauge: Gauge,
        level: ServerLevel,
        turn: AnchorTurn,
        leaving: Leaving,
        side: Int = 1,
        isToNew: Boolean = false,
    ) {
        val tracks = Tracks.of(level)
        val squares = isSquaring(player)
        val preview = previewOf(from, to, gauge, turn, level, leaving, side, squares, isToNew)
        preview.problem?.let { return TrackItem.tellOf(player, it) }
        if (!TrackSpent.hasEnough(player, gauge, preview.spansLaid)) return player.sendOverlayMessage(TrackItem.message("no_track"))
        for ((anchor, edgeTurn) in preview.edgeTurns) tracks.turn(anchor, edgeTurn, level)
        val before = tracks.network
        val problem = laidOrWhyNot(player, hand, preview, gauge, leaving, level)
        TrackSpent.settle(player, before, tracks.network)
        if (problem != null) return TrackItem.tellOf(player, problem)
        if (tracks.network.endsLayingAt(to)) stop(player) else layFrom(player, to, gauge, level)
    }

    /** Places an anchor at [target] as the player would by hand, at no cost; false where it could not be placed. */
    private fun placeAnchor(player: ServerPlayer, hand: InteractionHand, hit: BlockHitResult, target: BlockPos, level: ServerLevel): Boolean {
        (LocomotionContent.TRACK_ANCHOR as BlockItem).place(TrackItem.placementFor(player, hand, hit, ItemStack(LocomotionContent.TRACK_ANCHOR)))
        return TrackItem.isAnAnchor(level, target)
    }

    private fun layFrom(player: ServerPlayer, anchor: BlockPos, gauge: Gauge, level: ServerLevel) {
        tell(player, Laying(level.dimension(), anchor, gauge, AnchorTurn.NONE))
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

    /** [player]'s next span leaving the other side of the anchor they lay from, where they are laying. */
    fun switchSide(player: ServerPlayer) {
        val known = laying[player.uuid]?.takeIf { it.anchor != null } ?: return
        val leaving = if (known.leaving == Leaving.FREE_SIDE) Leaving.OTHER_SIDE else Leaving.FREE_SIDE
        tell(player, known.copy(leaving = leaving))
    }

    /** Where the anchor [player] was laying from is gone, leaves them laying from nothing, as though they had never begun. */
    private fun letGoOfAGoneAnchor(player: ServerPlayer, level: ServerLevel) {
        val known = laying[player.uuid] ?: return
        val anchor = known.anchor ?: return
        val isGone = known.dimension == level.dimension() && !TrackItem.isAnAnchor(level, anchor)
        if (isGone) tell(player, Laying(level.dimension(), null, null, AnchorTurn.NONE))
    }

    /** Stops [player] laying; false where they were not. */
    fun stop(player: ServerPlayer): Boolean {
        val wasLaying = laying[player.uuid]?.anchor != null
        tell(player, Laying(player.level().dimension(), null, null, AnchorTurn.NONE))
        return wasLaying
    }

    private fun tell(player: ServerPlayer, now: Laying) {
        laying[player.uuid] = now
        Services.NETWORK.sendToPlayer(player, LayingPayload(Optional.ofNullable(now.anchor), now.turn, now.leaving == Leaving.OTHER_SIDE))
    }

    fun forget() {
        laying.clear()
        modes.clear()
        squaring.clear()
    }
}
