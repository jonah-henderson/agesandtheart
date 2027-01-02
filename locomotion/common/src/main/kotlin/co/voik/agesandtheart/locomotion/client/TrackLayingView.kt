package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.DeckEnd
import co.voik.agesandtheart.locomotion.DeckEnds
import co.voik.agesandtheart.locomotion.LayingMode
import co.voik.agesandtheart.locomotion.LayingModePayload
import co.voik.agesandtheart.locomotion.TrackWrench
import co.voik.agesandtheart.locomotion.LayingPayload
import co.voik.agesandtheart.locomotion.LayingPreview
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.PlaceHeldPreviewPayload
import co.voik.agesandtheart.locomotion.StraightCourses
import co.voik.agesandtheart.locomotion.SquaringPayload
import co.voik.agesandtheart.locomotion.SwitchSidePayload
import co.voik.agesandtheart.locomotion.TrackItem
import co.voik.agesandtheart.locomotion.TrackView
import co.voik.agesandtheart.locomotion.TurnAnchorPayload
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.body.BogeyTurns
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Axis
import co.voik.agesandtheart.locomotion.track.Span
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Leaving
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.WideEdges
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.roundToInt

/**
 * A span as it is drawn: its rails, the hold of the car that rides it if one does, and its joints; laid, in [texture] where a
 * look was set on it by hand. [oneWayToItsEnd] says which way a one-way span's marks point, along its pieces or back, and is
 * null on one run either way. [crackedTo] is how far it is mined, as one of vanilla's stages of cracks, while it is; and
 * [isOutlined] whether it is what the attack button would mine.
 */
class GhostSpan(
    val gauge: Gauge,
    val hold: Hold?,
    val pieces: List<TrackPiece>,
    val look: TrackLook,
    val texture: Identifier? = null,
    val oneWayToItsEnd: Boolean? = null,
    val crackedTo: Int? = null,
    val isOutlined: Boolean = false,
)

/** What laying where the player looks would do, as drawn: the spans, the anchor it would place, and the car's room where it is blocked. */
class Ghost(
    val from: BlockPos,
    val newAnchor: BlockPos?,
    val spans: List<GhostSpan>,
    val blockedCars: List<List<Vec3>>,
    val isWrong: Boolean,
    val alsoPlaced: List<BlockPos> = emptyList(),
)

/**
 * The anchor being turned as it is drawn: where it holds its track, where it is aimed, how far it is rolled, which axis the
 * keys turn, how many of that axis's steps a press takes, where it stands on it in steps, and what is said of it.
 */
class TurningMarker(
    val anchor: BlockPos,
    val at: Vec3,
    val aim: Vec3,
    val roll: Double,
    val axis: Axis,
    val stride: Int,
    val steps: Int,
    val lines: List<Component>,
)

/** The anchor the turning keys and the wheel would turn: one already placed, or the one the player would place next. */
sealed interface TurnTarget {
    val anchor: BlockPos

    data class Placed(override val anchor: BlockPos) : TurnTarget
    data class Next(override val anchor: BlockPos) : TurnTarget
}

/**
 * What a client laying track sees and does: the ghost of what its next click would lay, and the keys and wheel that turn an
 * anchor, one axis at a time. The server says where laying is from; the axis being turned is the client's own.
 */
object TrackLayingView {
    var layingFrom: BlockPos? = null
        private set

    /** The track the next click would lay takes, a span each, and of which gauge; null where it lays one, outside straight mode. */
    var spansNeeded: Pair<Gauge, Int>? = null
        private set

    private var nextTurn = AnchorTurn.NONE
    private var leaving = Leaving.FREE_SIDE

    var axis = Axis.YAW

    /** The axis each key last left worked, turning and moving, to come back to from the other. */
    private var lastTurningAxis = Axis.YAW
    private var lastMovingAxis = Axis.EAST
        private set

    /** How this client's clicks lay track, told to the server as it changes. */
    var mode = LayingMode.SMOOTH
        private set

    /** Which of [TURN_STEPS] a press turns by, and which of [MOVE_STEPS] moves by. */
    private var turnStep = 0
    private var moveStep = 0

    var ghost: Ghost? = null
        private set

    var turning: TurnTarget? = null
        private set

    /** The turntable's free deck end the player aims at, holding track, if any: where the next click attaches an anchor. */
    var aimedDeckEnd: DeckEnd? = null
        private set

    /** The network as it would be with the anchor the next click would place, for turning it before it is placed. */
    private var nextAnchorNetwork: TrackNetwork? = null

    private var previewed: Pair<PreviewKey, LayingPreview>? = null

    /** The last preview drawn, as drawn. */
    private var ghostMade: Pair<LayingPreview, Ghost>? = null

    /** The anchor being turned as it is drawn. */
    var marker: TurningMarker? = null
        private set

    /** Where the player looked when they held the preview in place, how far round they faced and the track they held. */
    private class Held(val hit: BlockHitResult, val yRot: Float, val gauge: Gauge)

    private var held: Held? = null

    /** Whether the use button is still down from placing a held preview, and does nothing more until let up. */
    private var isUseSpent = false

    /** Whether the server was last told the squaring key is held. */
    private var wasSquaring = false
    private var previewedAt = 0L
    private var scrollCarried = 0.0
    private var said: Component? = null
    private var saidAt = 0L

    /** When the laying mode was last named above the hotbar, where nothing else is said for a while; null where it has not been. */
    private var modeSaidAt: Long? = null

    private data class PreviewKey(
        val network: TrackNetwork,
        val from: BlockPos,
        val to: BlockPos,
        val gauge: Gauge,
        val turn: AnchorTurn,
        val leaving: Leaving,
        val mode: LayingMode,
        val side: Int,
        val squaresEnds: Boolean,
    )

    fun received(payload: LayingPayload) {
        layingFrom = payload.from.orElse(null)
        nextTurn = payload.nextTurn
        leaving = if (payload.leavesByTheOtherSide) Leaving.OTHER_SIDE else Leaving.FREE_SIDE
    }

    /** Where the anchor being laid from is gone, laying from nothing, as the server will on the next click. */
    private fun letGoOfAGoneAnchor(level: Level) {
        val from = layingFrom ?: return
        if (!level.isLoaded(from) || TrackItem.isAnAnchor(level, from)) return
        layingFrom = null
        nextTurn = AnchorTurn.NONE
        leaving = Leaving.FREE_SIDE
    }

    fun forget() {
        spansNeeded = null
        layingFrom = null
        nextTurn = AnchorTurn.NONE
        leaving = Leaving.FREE_SIDE
        ghost = null
        turning = null
        previewed = null
        ghostMade = null
        marker = null
        held = null
        isUseSpent = false
        nextAnchorNetwork = null
        aimedDeckEnd = null
        mode = LayingMode.SMOOTH
        modeSaidAt = null
        wasSquaring = false
        BogeyAimSeen.forget()
    }

    fun tick(minecraft: Minecraft) {
        val player = minecraft.player
        val level = minecraft.level
        if (player == null || level == null) return forget()
        val hand = InteractionHand.entries.firstOrNull { player.getItemInHand(it).item is TrackItem }
        val gauge = hand?.let { (player.getItemInHand(it).item as TrackItem).gauge }
        if (!minecraft.options.keyUse.isDown) isUseSpent = false
        if (held?.let { it.gauge != gauge || !it.hit.location.closerThan(player.eyePosition, TrackItem.HELD_WITHIN) } == true) held = null
        val seen = LinesSeen.networkIn(level)
        val deckEnd = if (gauge != null && held == null) DeckEnds.aimed(Aim.of(player), seen, reachedABlockAt(minecraft, player), gauge) else null
        aimedDeckEnd = deckEnd
        val target = deckEnd?.anchor ?: if (hand != null) targetOf(minecraft, player, hand, level) else null
        val network = if (deckEnd != null && gauge != null) DeckEnds.networkWith(seen, deckEnd, gauge) else seen
        letGoOfAGoneAnchor(level)
        val from = layingFrom
        val isLayingSomewhere = gauge != null && from != null && target != null && target != from
        val preview = if (isLayingSomewhere) previewOf(from, target, gauge, startingTurnAt(minecraft, player, gauge, target, level), level, network) else null
        val stub = if (gauge != null && target != null && preview == null && deckEnd == null) stubAt(minecraft, player, gauge, target, level) else null
        nextAnchorNetwork = preview?.network ?: stub?.network
        turning = when {
            target == null || deckEnd != null -> null
            TrackItem.isAnAnchor(level, target) -> TurnTarget.Placed(target)
            preview != null -> TurnTarget.Next(preview.to)
            stub != null -> TurnTarget.Next(target)
            else -> null
        }
        ghost = preview?.let { ghostOf(it, level) } ?: stub?.ghost
        spansNeeded = if (gauge != null && preview != null && (mode.isStraight || preview.spansLaid > 1)) gauge to preview.spansLaid else null
        BogeyAimSeen.tick(player)
        pressKeys(player, level)
        marker = markerOf(level)
        sayWhatIsSeen(minecraft, preview, level)
    }

    /** How far off the block the player looks at is, if they look at one. */
    private fun reachedABlockAt(minecraft: Minecraft, player: LocalPlayer): Double? {
        val hit = minecraft.hitResult as? BlockHitResult ?: return null
        return if (hit.type == HitResult.Type.BLOCK) hit.location.distanceTo(player.eyePosition) else null
    }

    /** The block the player looks at, or looked at as they held the preview, or the cell beneath a crystaliser where gravity track held would snap to it. */
    private fun lookedAt(minecraft: Minecraft, level: Level): BlockHitResult? {
        val hit = held?.hit ?: minecraft.hitResult as? BlockHitResult ?: return null
        val gauge = minecraft.player?.let(TrackItem::gaugeHeldBy) ?: return hit
        return TrackItem.snappedBeneathACrystaliser(hit, gauge, level)
    }

    /** The anchor the player looks at, or where one would be placed on the block they look at. */
    private fun targetOf(minecraft: Minecraft, player: LocalPlayer, hand: InteractionHand, level: Level): BlockPos? {
        val hit = lookedAt(minecraft, level) ?: return null
        if (hit.type != HitResult.Type.BLOCK) return null
        if (TrackItem.isAnAnchor(level, hit.blockPos)) {
            val gauge = TrackItem.gaugeHeldBy(player)
            val isSnapped = hit.blockPos == layingFrom || gauge == null || LinesSeen.networkIn(level).takesTrackAt(hit.blockPos, gauge)
            return hit.blockPos.takeIf { isSnapped }
        }
        val placement = TrackItem.placementFor(player, hand, hit)
        return if (placement.canPlace()) placement.clickedPos else null
    }

    /** An anchor with no spans as drawn: a little of its track, the way it points, and the network it is in. */
    private class Stub(val network: TrackNetwork, val ghost: Ghost)

    /**
     * The anchor with no spans at [target], placed or the one the next click would place with nothing being laid, drawn with a
     * little of its track leaving the side the next span would; null where there is no such anchor.
     */
    private fun stubAt(minecraft: Minecraft, player: LocalPlayer, gauge: Gauge, target: BlockPos, level: Level): Stub? {
        val seen = LinesSeen.networkIn(level)
        val isPlaced = TrackItem.isAnAnchor(level, target)
        val isNewAndLone = !isPlaced && layingFrom == null
        val network = when {
            isPlaced && target in seen.anchors -> seen
            isNewAndLone -> seen.withAnchor(target).withTurn(target, startingTurnAt(minecraft, player, gauge, target, level))
            else -> return null
        }
        if (network.linksAt(target).isNotEmpty()) return null
        val side = if (target == layingFrom && leaving == Leaving.OTHER_SIDE) Side.BACK else Side.FRONT
        val track = Track(network.stubOf(target, side, STUB_LENGTH))
        val span = GhostSpan(gauge, null, TrackDrawing.piecesOf(track, level), TrackLook.of(isGhost = true, isWrong = false))
        return Stub(network, Ghost(target, target.takeIf { isNewAndLone }, listOf(span), emptyList(), isWrong = false))
    }

    /** How the anchor the next click would place at [target] starts out: as turned, and a wide one moved to the side looked at. */
    private fun startingTurnAt(minecraft: Minecraft, player: LocalPlayer, gauge: Gauge, target: BlockPos, level: Level): AnchorTurn {
        val hit = lookedAt(minecraft, level)
        if (hit == null || TrackItem.isAnAnchor(level, target)) return nextTurn
        return TrackItem.startingTurn(gauge, held?.yRot ?: player.yRot, hit, target, nextTurn, isLone = layingFrom == null)
    }

    /** The preview, worked out again only when what it is of changes, or now and then for the blocks about it. */
    private fun previewOf(
        from: BlockPos,
        to: BlockPos,
        gauge: Gauge,
        turn: AnchorTurn,
        level: Level,
        network: TrackNetwork = LinesSeen.networkIn(level),
    ): LayingPreview {
        val lookedAt = lookedAt(Minecraft.getInstance(), level)?.location
        val side = lookedAt?.let { WideEdges.sideOf(from, to, it) } ?: 1
        val squaresEnds = TrackKeys.SQUARE_TO_THE_WORLD.isDown
        val key = PreviewKey(network, from, to, gauge, turn, leaving, mode, side, squaresEnds)
        val known = previewed
        val isFresh = known != null && known.first == key && level.gameTime - previewedAt in 0..<LOOKED_AGAIN_EVERY
        if (known != null && isFresh) return known.second
        val car = TrackItem.carThrough(LinesSeen.linesIn(level), from) { bodyOf(it, level) }
        val preview = if (mode.isStraight) {
            StraightCourses.of(key.network, from, to, gauge, mode, nextTurn, level, car, leaving).asPreview(from, to, key.network)
        } else {
            LayingPreview.of(key.network, from, to, gauge, turn, level, car, leaving, side = side, squaresEnds = squaresEnds)
        }
        previewed = key to preview
        previewedAt = level.gameTime
        return preview
    }

    /** The body the car on [line] is built of, as far as this client has been sent it. */
    private fun bodyOf(line: RailLine, level: Level): CarBody = CarBodyOf.line(level, line)

    private fun ghostOf(preview: LayingPreview, level: Level): Ghost {
        ghostMade?.let { (drawn, ghost) -> if (drawn === preview) return ghost }
        return makeGhost(preview, level).also { ghostMade = preview to it }
    }

    private fun makeGhost(preview: LayingPreview, level: Level): Ghost {
        val isNewAnchor = !TrackItem.isAnAnchor(level, preview.to)
        val hold = TrackItem.carThrough(LinesSeen.linesIn(level), preview.from) { bodyOf(it, level) }?.holding?.mounting?.hold
        val spans = preview.spans.map { span ->
            val isWrong = span.isWrong || preview.courseProblem != null || (preview.refusal != null && span.link.touches(preview.to) && span.link.touches(preview.from))
            GhostSpan(span.link.gauge, hold, TrackDrawing.piecesOf(span.track, level), TrackLook.of(isGhost = true, isWrong = isWrong))
        }
        val blockedCars = preview.spans.mapNotNull { span ->
            val pose = span.blockedAt ?: return@mapNotNull null
            span.blockedCar?.body?.corners?.map(pose::placeFromFloor)
        }
        val alsoPlaced = preview.alsoPlaced.filterNot { TrackItem.isAnAnchor(level, it) }
        return Ghost(preview.from, preview.to.takeIf { isNewAnchor }, spans, blockedCars, preview.problem != null, alsoPlaced)
    }

    private fun pressKeys(player: LocalPlayer, level: Level) {
        while (TrackKeys.NEXT_AXIS.consumeClick()) {
            when {
                BogeyTurns.holdsABogey(player) -> BogeyAimSeen.turn(player, level)
                else -> workAxis(isMoving = false)
            }
        }
        while (TrackKeys.NEXT_NUDGE.consumeClick()) workAxis(isMoving = true)
        while (TrackKeys.STEP_SIZE.consumeClick()) {
            if (axis.isOffset) moveStep = (moveStep + 1) % MOVE_STEPS.size else turnStep = (turnStep + 1) % TURN_STEPS.size
        }
        while (TrackKeys.TURN_BACK.consumeClick()) turn(level, -1)
        while (TrackKeys.TURN_ON.consumeClick()) turn(level, 1)
        while (TrackKeys.RESET_AXIS.consumeClick()) turnTo(level) { it.reset(axis) }
        while (TrackKeys.RESET_ALL.consumeClick()) turnTo(level) { AnchorTurn.NONE }
        while (TrackKeys.SWITCH_SIDE.consumeClick()) if (layingFrom != null) sendToServer(SwitchSidePayload)
        val isSquaring = TrackKeys.SQUARE_TO_THE_WORLD.isDown
        if (isSquaring != wasSquaring) {
            wasSquaring = isSquaring
            sendToServer(SquaringPayload(isSquaring))
        }
        while (TrackKeys.HOLD_PREVIEW.consumeClick()) holdOrLetGo(player)
        while (TrackKeys.TRACK_VIEW.consumeClick()) {
            TrackView.isToggledOn = !TrackView.isToggledOn
        }
        while (TrackKeys.LAYING_MODE.consumeClick()) if (TrackItem.gaugeHeldBy(player) != null) changeMode(player, level)
    }

    /** Holds what is previewed now where it is, or lets go of what is held. A turntable's deck end is not held, having no anchor to turn. */
    private fun holdOrLetGo(player: LocalPlayer) {
        if (held != null) return letGo(player)
        val gauge = TrackItem.gaugeHeldBy(player) ?: return
        val hit = Minecraft.getInstance().hitResult as? BlockHitResult ?: return
        if (turning == null) return
        held = Held(hit, player.yRot, gauge)
        player.sendOverlayMessage(TrackItem.message("preview_held"))
    }

    private fun letGo(player: LocalPlayer) {
        held = null
        player.sendOverlayMessage(TrackItem.message("preview_let_go"))
    }

    /** The use button pressed: a held preview is placed where it is, or sneaking, let go of. True where that is all it does. */
    @JvmStatic
    fun usePressed(): Boolean {
        if (isUseSpent) return true
        val held = held ?: return false
        val player = Minecraft.getInstance().player ?: return false
        if (TrackItem.gaugeHeldBy(player) != held.gauge) return false
        isUseSpent = true
        if (player.isSecondaryUseActive) {
            letGo(player)
            return true
        }
        this.held = null
        sendToServer(PlaceHeldPreviewPayload(held.hit.blockPos, held.hit.direction, held.hit.location, held.yRot))
        InteractionHand.entries.firstOrNull { player.getItemInHand(it).item is TrackItem }?.let { player.swing(it, player.getItemInHand(it).interactAnimation, false) }
        return true
    }

    /** Goes on to the next way of laying, and names it above the hotbar. */
    private fun changeMode(player: LocalPlayer, level: Level) {
        mode = mode.next
        sendToServer(LayingModePayload(mode))
        player.sendOverlayMessage(TrackItem.message("mode.${mode.serializedName}"))
        modeSaidAt = level.gameTime
    }

    /**
     * The next axis of those that move the track, where [isMoving], or else of those that turn the anchor; the one before
     * while the wheel's key is held. Coming from the other kind, the one of this kind last worked.
     */
    private fun workAxis(isMoving: Boolean) {
        val isGoingBack = TrackKeys.TURN_WITH_THE_WHEEL.isDown
        axis = when {
            axis.isOffset != isMoving -> if (isMoving) lastMovingAxis else lastTurningAxis
            isGoingBack -> axis.previousOfItsKind
            else -> axis.nextOfItsKind
        }
        if (axis.isOffset) lastMovingAxis = axis else lastTurningAxis = axis
    }

    /** The wheel, turned while the wheel's key is held with track in hand and an anchor to turn; true where it turned it, and so is spent. */
    @JvmStatic
    fun scrolled(amount: Double): Boolean {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return false
        val level = minecraft.level ?: return false
        val isTurning = minecraft.gui.screen() == null && TrackKeys.TURN_WITH_THE_WHEEL.isDown && turning != null
        if (!isTurning) return false
        scrollCarried += amount
        val steps = scrollCarried.toInt()
        scrollCarried -= steps
        if (steps != 0) turn(level, steps)
        return true
    }

    private fun turn(level: Level, presses: Int) = turnTo(level) { turn ->
        val aim = aimOfTarget(level)
        if (choosesTheCoursesEnd) turn.turnedAQuarter(aim) else turn.turnedInStrides(axis, presses, strideOn(axis), aim, rollOfTarget(level, turn))
    }

    /** Whether turning the anchor chooses which of the two ways a straight course may end, and no more. */
    private val choosesTheCoursesEnd: Boolean
        get() = mode.isStraight && axis == Axis.YAW && layingFrom != null && turning is TurnTarget.Next

    /** How many of [axis]'s steps a press takes: the step chosen for turning, or for moving the track. */
    private fun strideOn(axis: Axis): Int {
        if (axis.isOffset) return MOVE_STEPS[moveStep]
        if (choosesTheCoursesEnd) return (QUARTER_TURN / axis.stepDegrees).roundToInt()
        return (TURN_STEPS[turnStep] / axis.stepDegrees).roundToInt().coerceAtLeast(1)
    }

    private fun turnTo(level: Level, change: (AnchorTurn) -> AnchorTurn) {
        when (val target = turning ?: return) {
            is TurnTarget.Placed -> {
                val turned = change(LinesSeen.networkIn(level).turnOf(target.anchor))
                sendToServer(TurnAnchorPayload(Optional.of(target.anchor), turned))
            }
            is TurnTarget.Next -> {
                nextTurn = change(nextTurn)
                sendToServer(TurnAnchorPayload(Optional.empty(), nextTurn))
            }
        }
        said = null
    }

    /** Where the anchor being turned is aimed now. */
    private fun aimOfTarget(level: Level): Vec3 = when (val target = turning) {
        is TurnTarget.Placed -> LinesSeen.networkIn(level).aimOf(target.anchor)
        is TurnTarget.Next -> nextAnchorNetwork?.aimOf(target.anchor) ?: SOUTH
        null -> SOUTH
    }

    /** How far the anchor being turned is rolled as it stands, in radians, turned as [turn]. */
    private fun rollOfTarget(level: Level, turn: AnchorTurn): Double {
        if (turn.roll != null) return turn.rollRadians
        return when (val target = turning) {
            is TurnTarget.Placed -> LinesSeen.networkIn(level).rollStandingAt(target.anchor)
            is TurnTarget.Next -> nextAnchorNetwork?.rollStandingAt(target.anchor) ?: 0.0
            null -> 0.0
        }
    }

    private fun markerOf(level: Level): TurningMarker? {
        val target = turning ?: return null
        val turn = turnOfTarget(level)
        val aim = aimOfTarget(level)
        val roll = rollOfTarget(level, turn)
        val steps = turn.standingOn(axis, aim, roll)
        val movedLine = if (axis.isOffset) listOf(readingOf(turn, steps)) else emptyList()
        val lines = bearingLines(level, target, turn, aim) + movedLine + listOfNotNull(stepLine().takeUnless { choosesTheCoursesEnd })
        return TurningMarker(target.anchor, pointOfTarget(level), aim, roll, axis, strideOn(axis), steps, lines)
    }

    /**
     * The anchor's pitch, roll and yaw, each in its axis's colour, the one worked in bold: as it stands, and beside it, darker,
     * how far that is from the anchor being laid from. Both are taken facing the way the track runs from that anchor to this, but
     * for one not placed yet, which faces on along the track however it is turned.
     */
    private fun bearingLines(level: Level, target: TurnTarget, turn: AnchorTurn, aim: Vec3): List<Component> {
        val network = (if (target is TurnTarget.Next) nextAnchorNetwork else null) ?: LinesSeen.networkIn(level)
        val from = layingFrom?.takeIf { it != target.anchor && it in network.anchors }
        val travel = from?.let { pointOfTarget(level).subtract(network.pointOf(it)) }
        fun bearingTheWayItRuns(aim: Vec3, rollRadians: Double): Bearing {
            val facesBack = travel != null && aim.dot(travel) < 0
            return if (facesBack) Bearing.of(aim.reverse(), -rollRadians) else Bearing.of(aim, rollRadians)
        }
        val own = if (target is TurnTarget.Next) Bearing.of(aim, rollOfTarget(level, turn)) else bearingTheWayItRuns(aim, rollOfTarget(level, turn))
        val last = from?.let { bearingTheWayItRuns(network.aimOf(it), network.rollStandingAt(it)) }
        return listOf(
            bearingLine(Axis.PITCH, own.pitch, last?.let { own.pitch - it.pitch }),
            bearingLine(Axis.ROLL, own.roll, last?.let { Math.toDegrees(Span.shorterWayRound(Math.toRadians(own.roll - it.roll))) }),
            bearingLine(Axis.YAW, own.yaw, last?.let { Bearing.turnBetween(it.yaw, own.yaw) }),
        )
    }

    private fun bearingLine(lineAxis: Axis, degrees: Double, fromTheLast: Double?): Component {
        val colours = CompassColours.of(lineAxis)
        val label = TrackItem.message("axis.${lineAxis.serializedName}")
        val standing = Component.literal("${degrees.roundToInt()}°")
        val line = if (fromTheLast == null) {
            TrackItem.message("compass.bearing", label, standing)
        } else {
            val turned = fromTheLast.roundToInt()
            val signed = if (turned > 0) "+$turned" else "$turned"
            TrackItem.message("compass.bearing_from_the_last", label, standing, Component.literal("$signed°").withColor(colours.darker))
        }
        val coloured = line.copy().withColor(colours.bright)
        return if (lineAxis == axis) coloured.withStyle(ChatFormatting.BOLD) else coloured
    }

    /** The axis worked and where it stands: its degrees, said to be the anchor's own where never turned, or how far its track is moved. */
    private fun readingOf(turn: AnchorTurn, steps: Int): Component {
        val value = when {
            axis.isOffset -> TrackItem.message("sixteenths", steps)
            turn.stepsOn(axis) == null -> TrackItem.message("degrees_automatic", (steps * axis.stepDegrees).roundToInt())
            else -> TrackItem.message("degrees", (steps * axis.stepDegrees).roundToInt())
        }
        return TrackItem.message("compass.reading", TrackItem.message("axis.${axis.serializedName}"), value)
    }

    /** The step a press takes, and the key that changes it. */
    private fun stepLine(): Component {
        val step = if (axis.isOffset) TrackItem.message("sixteenths", MOVE_STEPS[moveStep]) else TrackItem.message("degrees", TURN_STEPS[turnStep].roundToInt())
        return TrackItem.message("compass.step", step, TrackKeys.STEP_SIZE.translatedKeyMessage)
    }

    /** Where the anchor being turned holds its track now. */
    private fun pointOfTarget(level: Level): Vec3 = when (val target = turning) {
        is TurnTarget.Placed -> LinesSeen.networkIn(level).pointOf(target.anchor)
        is TurnTarget.Next -> nextAnchorNetwork?.pointOf(target.anchor) ?: Vec3.atCenterOf(target.anchor)
        null -> Vec3.ZERO
    }

    private fun turnOfTarget(level: Level): AnchorTurn = when (val target = turning) {
        is TurnTarget.Placed -> LinesSeen.networkIn(level).turnOf(target.anchor)
        is TurnTarget.Next -> nextTurn
        null -> AnchorTurn.NONE
    }

    /** What is wrong with the span looked at, said above the hotbar as it changes; how the anchor is turned is drawn on it. */
    private fun sayWhatIsSeen(minecraft: Minecraft, preview: LayingPreview?, level: Level) {
        val line = preview?.problem?.let { TrackItem.message(it) }
        if (line == null) {
            said = null
            return
        }
        val isNamingTheMode = modeSaidAt?.let { level.gameTime - it in 0..<SAID_AGAIN_EVERY } == true
        if (isNamingTheMode) return
        val isStale = level.gameTime - saidAt !in 0..<SAID_AGAIN_EVERY
        if (line == said && !isStale) return
        minecraft.player?.sendOverlayMessage(line)
        said = line
        saidAt = level.gameTime
    }

    private val SOUTH = Vec3(0.0, 0.0, 1.0)

    /** How far the track drawn on an anchor with no spans reaches, to show the way it points. */
    private const val STUB_LENGTH = 1.5

    /** How often the ghost looks again at the blocks about it, and the line above the hotbar is said again, in ticks. */
    /** The steps a press may turn an anchor by, in degrees, and move its track by, in sixteenths, each in the order the step key goes through them. */
    private val TURN_STEPS = listOf(45.0, 30.0, 15.0)
    private val MOVE_STEPS = listOf(1, 4, 16)
    private const val QUARTER_TURN = 90.0

    private const val LOOKED_AGAIN_EVERY = 10L
    private const val SAID_AGAIN_EVERY = 30L
}
