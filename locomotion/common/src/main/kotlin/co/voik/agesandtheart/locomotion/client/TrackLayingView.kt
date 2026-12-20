package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.client.sendToServer
import co.voik.agesandtheart.locomotion.LayingPayload
import co.voik.agesandtheart.locomotion.LayingPreview
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.TrackItem
import co.voik.agesandtheart.locomotion.TurnAnchorPayload
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.Axis
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.Optional
import kotlin.math.roundToInt

/** A span as it is drawn: its rails, the hold of the car that rides it if one does, and its joints. */
class GhostSpan(val gauge: Gauge, val hold: Hold?, val pieces: List<TrackPiece>, val look: TrackLook)

/** What laying where the player looks would do, as drawn: the spans, the anchor it would place, and the car's room where it is blocked. */
class Ghost(val from: BlockPos, val newAnchor: BlockPos?, val spans: List<GhostSpan>, val blockedCars: List<List<Vec3>>, val isWrong: Boolean)

/** The anchor being turned as it is drawn: where it holds its track, where it is aimed, how far it is rolled, and which axis the keys turn. */
class TurningMarker(val anchor: BlockPos, val at: Vec3, val aim: Vec3, val roll: Double, val axis: Axis)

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

    private var nextTurn = AnchorTurn.NONE

    var axis = Axis.YAW
        private set

    var ghost: Ghost? = null
        private set

    var turning: TurnTarget? = null
        private set

    private var previewed: Pair<PreviewKey, LayingPreview>? = null
    private var previewedAt = 0L
    private var scrollCarried = 0.0
    private var said: Component? = null
    private var saidAt = 0L

    private data class PreviewKey(val network: TrackNetwork, val from: BlockPos, val to: BlockPos, val gauge: Gauge, val turn: AnchorTurn)

    fun received(payload: LayingPayload) {
        layingFrom = payload.from.orElse(null)
        nextTurn = payload.nextTurn
    }

    fun forget() {
        layingFrom = null
        nextTurn = AnchorTurn.NONE
        ghost = null
        turning = null
        previewed = null
    }

    fun tick(minecraft: Minecraft) {
        val player = minecraft.player
        val level = minecraft.level
        if (player == null || level == null) return forget()
        val hand = InteractionHand.entries.firstOrNull { player.getItemInHand(it).item is TrackItem }
        val gauge = hand?.let { (player.getItemInHand(it).item as TrackItem).gauge }
        val target = if (hand != null) targetOf(minecraft, player, hand, level) else null
        val from = layingFrom
        val isLayingSomewhere = gauge != null && from != null && target != null && target != from
        val preview = if (isLayingSomewhere) previewOf(from, target, gauge, startingTurnAt(minecraft, player, gauge, target, level), level) else null
        turning = when {
            target == null -> null
            TrackItem.isAnAnchor(level, target) -> TurnTarget.Placed(target)
            preview != null -> TurnTarget.Next(target)
            else -> null
        }
        ghost = preview?.let { ghostOf(it, level) }
        pressKeys(player, level)
        sayWhatIsSeen(minecraft, preview, level)
    }

    /** The anchor the player looks at, or where one would be placed on the block they look at. */
    private fun targetOf(minecraft: Minecraft, player: LocalPlayer, hand: InteractionHand, level: Level): BlockPos? {
        val hit = minecraft.hitResult as? BlockHitResult ?: return null
        if (hit.type != HitResult.Type.BLOCK) return null
        if (TrackItem.isAnAnchor(level, hit.blockPos)) return hit.blockPos
        val placement = TrackItem.placementFor(player, hand, hit)
        return if (placement.canPlace()) placement.clickedPos else null
    }

    /** How the anchor the next click would place at [target] starts out: as turned, and a wide one moved to the side looked at. */
    private fun startingTurnAt(minecraft: Minecraft, player: LocalPlayer, gauge: Gauge, target: BlockPos, level: Level): AnchorTurn {
        val hit = minecraft.hitResult as? BlockHitResult
        if (hit == null || TrackItem.isAnAnchor(level, target)) return nextTurn
        return TrackItem.startingTurn(gauge, player, hit, target, nextTurn)
    }

    /** The preview, worked out again only when what it is of changes, or now and then for the blocks about it. */
    private fun previewOf(from: BlockPos, to: BlockPos, gauge: Gauge, turn: AnchorTurn, level: Level): LayingPreview {
        val key = PreviewKey(LinesSeen.networkIn(level), from, to, gauge, turn)
        val known = previewed
        val isFresh = known != null && known.first == key && level.gameTime - previewedAt in 0..<LOOKED_AGAIN_EVERY
        if (known != null && isFresh) return known.second
        val car = TrackItem.carThrough(LinesSeen.linesIn(level), from) { bodyOf(it, level) }
        val preview = LayingPreview.of(key.network, from, to, gauge, turn, level, car)
        previewed = key to preview
        previewedAt = level.gameTime
        return preview
    }

    /** The body the car on [line] is built of, as far as this client has been sent it. */
    private fun bodyOf(line: RailLine, level: Level): CarBody = CarBodyOf.line(level, line)

    private fun ghostOf(preview: LayingPreview, level: Level): Ghost {
        val isNewAnchor = !TrackItem.isAnAnchor(level, preview.to)
        val spans = preview.spans.map { span ->
            val isWrong = span.isWrong || (preview.refusal != null && span.link.touches(preview.to) && span.link.touches(preview.from))
            val hold = TrackItem.carThrough(LinesSeen.linesIn(level), preview.from) { bodyOf(it, level) }?.holding?.mounting?.hold
            GhostSpan(span.link.gauge, hold, TrackDrawing.piecesOf(span.track, level), TrackLook.of(isGhost = true, isWrong = isWrong))
        }
        val blockedCars = preview.spans.mapNotNull { span ->
            val pose = span.blockedAt ?: return@mapNotNull null
            span.blockedCar?.body?.corners?.map(pose::placeFromFloor)
        }
        return Ghost(preview.from, preview.to.takeIf { isNewAnchor }, spans, blockedCars, preview.problem != null)
    }

    private fun pressKeys(player: LocalPlayer, level: Level) {
        while (TrackKeys.NEXT_AXIS.consumeClick()) axis = if (player.isShiftKeyDown) axis.previous else axis.next
        while (TrackKeys.TURN_BACK.consumeClick()) turn(level, -1)
        while (TrackKeys.TURN_ON.consumeClick()) turn(level, 1)
        while (TrackKeys.RESET_AXIS.consumeClick()) turnTo(level) { it.reset(axis) }
        while (TrackKeys.RESET_ALL.consumeClick()) turnTo(level) { AnchorTurn.NONE }
    }

    /** The wheel, turned while sneaking with track in hand and an anchor to turn; true where it turned it, and so is spent. */
    @JvmStatic
    fun scrolled(amount: Double): Boolean {
        val minecraft = Minecraft.getInstance()
        val player = minecraft.player ?: return false
        val level = minecraft.level ?: return false
        val isTurning = minecraft.gui.screen() == null && player.isShiftKeyDown && turning != null
        if (!isTurning) return false
        scrollCarried += amount
        val steps = scrollCarried.toInt()
        scrollCarried -= steps
        if (steps != 0) turn(level, steps)
        return true
    }

    private fun turn(level: Level, presses: Int) =
        turnTo(level) { turn -> turn.turnedInStrides(axis, presses, strideOn(axis), aimOfTarget(level)) }

    /** How many of [axis]'s steps a press turns it: 45 degrees, 30 with shift, 15 with shift and control; a sixteenth where it moves the track. */
    private fun strideOn(axis: Axis): Int {
        if (axis.isOffset) return 1
        val minecraft = Minecraft.getInstance()
        val degrees = when {
            minecraft.hasShiftDown() && minecraft.hasControlDown() -> FINE_TURN
            minecraft.hasShiftDown() -> MIDDLE_TURN
            else -> COARSE_TURN
        }
        return (degrees / axis.stepDegrees).roundToInt().coerceAtLeast(1)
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
        is TurnTarget.Next -> previewed?.second?.network?.aimOf(target.anchor) ?: SOUTH
        null -> SOUTH
    }

    fun turningMarker(level: Level): TurningMarker? =
        turning?.let { TurningMarker(it.anchor, pointOfTarget(level), aimOfTarget(level), turnOfTarget(level).rollRadians, axis) }

    /** Where the anchor being turned holds its track now. */
    private fun pointOfTarget(level: Level): Vec3 = when (val target = turning) {
        is TurnTarget.Placed -> LinesSeen.networkIn(level).pointOf(target.anchor)
        is TurnTarget.Next -> previewed?.second?.network?.pointOf(target.anchor) ?: Vec3.atCenterOf(target.anchor)
        null -> Vec3.ZERO
    }

    private fun turnOfTarget(level: Level): AnchorTurn = when (val target = turning) {
        is TurnTarget.Placed -> LinesSeen.networkIn(level).turnOf(target.anchor)
        is TurnTarget.Next -> nextTurn
        null -> AnchorTurn.NONE
    }

    /** What is wrong with the span looked at, and how the anchor looked at is turned, said above the hotbar as it changes. */
    private fun sayWhatIsSeen(minecraft: Minecraft, preview: LayingPreview?, level: Level) {
        val problem = preview?.problem?.let { TrackItem.message(it) }
        val turningLine = turning?.let { turningLine(level) }
        val line = when {
            problem != null && turningLine != null -> TrackItem.message("problem_and_turning", problem, turningLine)
            else -> problem ?: turningLine
        }
        if (line == null) {
            said = null
            return
        }
        val isStale = level.gameTime - saidAt !in 0..<SAID_AGAIN_EVERY
        if (line == said && !isStale) return
        minecraft.player?.sendOverlayMessage(line)
        said = line
        saidAt = level.gameTime
    }

    /** How the anchor is turned, or where its track is moved to, whichever the axis being worked is one of. */
    private fun turningLine(level: Level): Component {
        val turn = turnOfTarget(level)
        val aim = aimOfTarget(level)
        fun reading(each: Axis): Component {
            val steps = turn.standingOn(each, aim)
            val isLeftToTheAnchor = turn.stepsOn(each) == null
            val shown = when {
                each.isOffset -> TrackItem.message("sixteenths", steps)
                isLeftToTheAnchor -> TrackItem.message("degrees_automatic", (steps * each.stepDegrees).roundToInt())
                else -> TrackItem.message("degrees", (steps * each.stepDegrees).roundToInt())
            }
            return if (each == axis) TrackItem.message("turning_this", shown) else shown
        }
        return if (axis.isOffset) {
            TrackItem.message("moving", axisName(axis), reading(Axis.EAST), reading(Axis.UP), reading(Axis.SOUTH))
        } else {
            TrackItem.message("turning", axisName(axis), reading(Axis.YAW), reading(Axis.PITCH), reading(Axis.ROLL))
        }
    }

    private fun axisName(each: Axis): Component = TrackItem.message("axis.${each.serializedName}")

    private val SOUTH = Vec3(0.0, 0.0, 1.0)

    /** How often the ghost looks again at the blocks about it, and the line above the hotbar is said again, in ticks. */
    private const val COARSE_TURN = 45.0
    private const val MIDDLE_TURN = 30.0
    private const val FINE_TURN = 15.0

    private const val LOOKED_AGAIN_EVERY = 10L
    private const val SAID_AGAIN_EVERY = 30L
}
