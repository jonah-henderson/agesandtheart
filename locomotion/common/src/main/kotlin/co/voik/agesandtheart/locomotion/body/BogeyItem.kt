package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.DetectedCars
import co.voik.agesandtheart.locomotion.SettableAnchorBlock
import co.voik.agesandtheart.locomotion.DockPlan
import co.voik.agesandtheart.locomotion.DockPlans
import co.voik.agesandtheart.locomotion.MakingACar
import co.voik.agesandtheart.locomotion.Docks
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailLines
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.TrackWrench
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundSource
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
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.function.Consumer
import kotlin.math.abs

/**
 * The one bogey, put where it holds a car as the block of the gauge there: aimed at a ghost of a bogey a dock's car wants, where
 * the ghost shows; aimed at car track running square to the world, on it there, its car on the side [BogeyPlacing.onTrack] says,
 * a dock about it with no bogey on its line yet remembering its scenery as it stands then, but where a car is there already; used on a block while sneaking,
 * against that block, its wheels away from it, on the track there if any runs through; put against a car standing at a dock, on
 * it there, its wheels out from the car, of the gauge the car still wants on track running that way or else its dock's. Put
 * anywhere else it is [lookedLike], only what it looks like, which the track wrench changes.
 */
class BogeyItem(lookedLike: BogeyBlock, properties: Properties) : BlockItem(lookedLike, properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return super.useOn(context)
        val level = context.level
        val reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition)
        val placedOnTrack = if (BogeyPlacing.isPutAgainst(player, level, context.clickedPos)) {
            BogeyPlacing.against(player, networkIn(level), context.clickedPos, context.clickedFace)?.let { put(it, level, player, context.hand) }
        } else {
            placedForACar(level, player, context.hand, reachedABlockAt)
        }
        return placedOnTrack ?: placedOnACar(context, player) ?: super.useOn(context)
    }

    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, display: TooltipDisplay, lines: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, lines, flag)
        lines.accept(Component.translatable("bogey.${Locomotion.MOD_ID}.tooltip", Component.keybind(NEXT_AXIS_KEY)).withStyle(ChatFormatting.GRAY))
    }

    private fun networkIn(level: Level): TrackNetwork = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)

    /** Puts a bogey against the car whose block is clicked, where it is one's; the server alone knows a car from its scenery. */
    private fun placedOnACar(context: UseOnContext, player: Player): InteractionResult? {
        val level = context.level as? ServerLevel ?: return null
        val placing = BogeyPlacing.onACar(BlockPlaceContext(context), context.clickedPos, level) ?: return null
        return put(placing, level, player, context.hand)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult =
        placedForACar(level, player, hand, reachedABlockAt = null) ?: InteractionResult.PASS

    /** Puts a bogey where it holds a car, where the player aims at such a place; null where they do not. */
    private fun placedForACar(level: Level, player: Player, hand: InteractionHand, reachedABlockAt: Double?): InteractionResult? {
        val placing = BogeyPlacing.aimed(player, networkIn(level), reachedABlockAt) ?: return null
        return put(placing, level, player, hand)
    }

    private fun put(placing: BogeyPlacing.Placing, level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (placing.refusal != null) {
            (player as? ServerPlayer)?.sendOverlayMessage(Component.translatable("bogey.${Locomotion.MOD_ID}.${placing.refusal}"))
            return InteractionResult.FAIL
        }
        if (!placing.states.keys.all { BogeyPlacing.hasRoomAt(it, level) }) {
            (player as? ServerPlayer)?.sendOverlayMessage(Component.translatable("bogey.${Locomotion.MOD_ID}.in_the_way"))
            return InteractionResult.FAIL
        }
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val dockToRememberFor = placing.emptyDock?.dock?.takeUnless { isPutAgainstACar(placing, level) }
        dockToRememberFor?.let { GroundAtDocks.of(level).remember(it, level, except = RailLines.of(level).cellsStandingAsBlocks(level)) }
        val (onAnchors, inTheOpen) = placing.states.entries.partition { CarriedBlocks.mayCarryAt(level, it.key) }
        for ((position, state) in onAnchors) CarriedBlocks.carry(level, position, state, data = null)
        for ((position, state) in inTheOpen) level.setBlock(position, state, Block.UPDATE_ALL)
        val first = placing.states.entries.first()
        val sound = first.value.soundType
        level.playSound(null, first.key, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * PITCHED)
        player.getItemInHand(hand).consume(1, player)
        return InteractionResult.SUCCESS
    }

    /** Whether [placing] is against a block on the side its car is on: a car built already, which is no scenery. */
    private fun isPutAgainstACar(placing: BogeyPlacing.Placing, level: Level): Boolean = placing.states.any { (cell, state) ->
        val onTheCarsSide = cell.relative(state.getValue(BogeyBlock.RAIL).opposite)
        CarriedBlocks.carsStateAt(level, onTheCarsSide)?.let(CarsAsBlocks::isSomething) == true
    }

    companion object {
        private const val PITCHED = 0.8f

        /** The name of the key that turns a bogey held, as `TrackKeys` maps it. */
        private const val NEXT_AXIS_KEY = "key.${Locomotion.MOD_ID}.next_axis"
    }
}

/** Where a player looks from, which way, and how far they reach. */
data class Aim(val eye: Vec3, val look: Vec3, val reach: Double) {
    val end: Vec3 get() = eye.add(look.scale(reach))

    companion object {
        fun of(player: Player): Aim = Aim(player.eyePosition, player.getViewVector(1.0f), player.blockInteractionRange())
    }
}

/** Where a bogey aimed as a player aims would go to hold a car. */
object BogeyPlacing {
    /** How near the aim track must pass to be put on, and how far along it is looked at at a time, in blocks. */
    private const val PASSES_WITHIN = 0.6
    private const val LOOKED_AT_EVERY = 0.25

    /** How far behind the block aimed at track may be and still be put on. */
    private const val BEHIND_A_BLOCK = 0.75
    private const val TURNED_OFF = 1.0e-3

    private const val DOCKS_WITHIN = 40.0

    /**
     * What a bogey goes in, as it stands: the blocks it is; the plan of the empty dock whose car it is the first of, if it is;
     * or why it cannot go where it is aimed. [isAtAGhost] where a dock shows a ghost there; [mayBeTurned] where the player may
     * choose which side of the track its car is on.
     */
    class Placing(
        val states: Map<BlockPos, BlockState>,
        val refusal: String? = null,
        val emptyDock: DockPlan? = null,
        val isAtAGhost: Boolean = false,
        val mayBeTurned: Boolean = false,
    )

    /** Whether a bogey may go in [position]: nothing is in its way, or an anchor there may carry it. */
    fun hasRoomAt(position: BlockPos, level: Level): Boolean =
        level.getBlockState(position).canBeReplaced() || CarriedBlocks.mayCarryAt(level, position)

    /**
     * Where a bogey aimed as [player] aims goes to hold a car, with a block aimed at [reachedABlockAt] away if any, as the block of
     * the gauge of the ghost or track it is aimed at.
     */
    fun aimed(player: Player, network: TrackNetwork, reachedABlockAt: Double?): Placing? {
        val aim = Aim.of(player)
        val level = player.level()
        val docks = docksNear(player, network)
        atAGhost(aim, docks)?.let { return it }
        val aimedAt = trackAimedAt(aim, network, reachedABlockAt) ?: return null
        return onTrack(aimedAt, aim, docks, BogeyTurns.of(player), network, level)
    }

    /** Whether [player] puts a bogey against the block at [clicked], by sneaking, rather than on the track they aim at: not for an anchor, which is the track's. */
    fun isPutAgainst(player: Player, level: Level, clicked: BlockPos): Boolean =
        player.isSecondaryUseActive && !TrackAnchorBlock.holdsTrack(level.getBlockState(clicked))

    /**
     * Where a bogey put against [face] of the block at [clicked] goes on the track running square through the cell there, its
     * car on that block's side and its wheels away from it; null where none does, or it runs into that block.
     */
    fun against(player: Player, network: TrackNetwork, clicked: BlockPos, face: Direction): Placing? {
        val level = player.level()
        val at = if (level.getBlockState(clicked).canBeReplaced()) clicked else clicked.relative(face)
        val carSide = face.opposite
        val middle = Vec3.atCenterOf(at)
        fun holdsItThere(track: TrackAimedAt): Boolean {
            val along = axisOf(track.toward)?.takeIf { BuildingSide.mayLie(carSide, it) } ?: return false
            return at in DockPlans.cellsAround(track.point, DockPlans.thirdAxis(along, carSide.axis), track.link.gauge)
        }
        val track = pointsOnCarTrack(network, Aim.of(player)).filter(::holdsItThere).minByOrNull { it.point.distanceToSqr(middle) } ?: return null
        return held(track, carSide, docksNear(player, network), network, level)
    }

    /**
     * Where a bogey put as [context] says goes on the car standing at a dock that the block at [clicked] is part of, turned out
     * from it; null where that is no such car's. It is refused where a wide one has no room for its partner.
     */
    fun onACar(context: BlockPlaceContext, clicked: BlockPos, level: ServerLevel): Placing? {
        val at = context.clickedPos
        if (at == clicked || !context.canPlace()) return null
        val network = Tracks.of(level).network
        fun isWithinReach(dock: BlockPos) = level.isLoaded(dock) && SettableAnchorBlock.isADock(level.getBlockState(dock)) && BuildingSide.reachAbout(dock).isInside(clicked)
        val (dock, car) = network.anchors.asSequence().filter(::isWithinReach)
            .map { it to MakingACar.detect(it, level).blocks }
            .firstOrNull { (_, car) -> clicked in car } ?: return null
        val plan = DockPlans.of(dock, network, level, carCells = car) ?: return null
        val rail = context.clickedFace
        val along = if (rail.axis.isVertical) plan.squared.inTheWorld(Direction.NORTH).axis else Direction.Axis.Y
        val gauge = plan.ghosts.firstOrNull { it.worldAlong.isVertical == along.isVertical }?.gauge ?: plan.dockLeg.gauge
        val bogey = LocomotionContent.bogeyFor(gauge) ?: return null
        if (gauge != Gauge.WIDE) return Placing(mapOf(at to bogey.mountedState(rail, along)))
        val partner = Direction.entries.firstOrNull { it.axis != along && it.axis != rail.axis && level.getBlockState(at.relative(it)).canBeReplaced() }
            ?: return Placing(emptyMap(), refusal = "in_the_way")
        return Placing(mapOf(at to bogey.mountedState(rail, along, partner), at.relative(partner) to bogey.mountedState(rail, along, partner.opposite)))
    }

    /** The docks near [player], nearest first, each planned for the car they last detected there, as its ghosts are drawn for them. */
    private fun docksNear(player: Player, network: TrackNetwork): List<DockPlan> {
        val level = player.level()
        return network.anchors
            .filter { it.distToCenterSqr(player.eyePosition) < DOCKS_WITHIN * DOCKS_WITHIN && SettableAnchorBlock.isADock(level.getBlockState(it)) }
            .sortedBy { it.distToCenterSqr(player.eyePosition) }
            .mapNotNull { DockPlans.of(it, network, level, carCells = DetectedCars.at(player, it)) }
    }

    /**
     * On the track [aimedAt], its car on the side the player has [turns] for; or else the side a car being built at a dock there
     * is on already; or else the side they look from. Refused where the track is not square.
     */
    private fun onTrack(aimedAt: TrackAimedAt, aim: Aim, docks: List<DockPlan>, turns: BogeyTurns.Turns, network: TrackNetwork, level: Level): Placing {
        val along = axisOf(aimedAt.toward) ?: return Placing(emptyMap(), refusal = "track_not_square")
        val sides = sidesOf(along)
        val toTheEye = aim.eye.subtract(aimedAt.point)
        val carSide = turns.on(along)
            ?: docks.firstOrNull { it.hasABogey && isOnTheTrackOf(it, aimedAt, along) }?.side
            ?: sides.maxBy { it.unitVec3.dot(toTheEye) }
        return held(aimedAt, carSide, docks, network, level, mayBeTurned = true) ?: Placing(emptyMap(), refusal = "track_not_square")
    }

    /** The sides of track running along [along] a car may be on, in the order they are gone through. */
    fun sidesOf(along: Direction.Axis): List<Direction> =
        if (along.isVertical) listOf(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST) else listOf(Direction.UP, Direction.DOWN)

    /** A bogey on [track], its car on [carSide]; the first of the car of a dock of [docks] there, where that has none yet. */
    private fun held(track: TrackAimedAt, carSide: Direction, docks: List<DockPlan>, network: TrackNetwork, level: Level, mayBeTurned: Boolean = false): Placing? {
        val along = axisOf(track.toward) ?: return null
        val bogey = LocomotionContent.bogeyFor(track.link.gauge) ?: return null
        val cells = DockPlans.cellsAround(track.point, DockPlans.thirdAxis(along, carSide.axis), bogey.gauge)
        val states = cells.mapValues { (_, partner) -> bogey.mountedState(carSide.opposite, along, partner) }
        val emptyDock = docks.firstOrNull { !it.hasABogey && isOnTheTrackOf(it, track, along) }?.let { DockPlans.of(it.dock, network, level, onSide = carSide) }
        return Placing(states, emptyDock = emptyDock, mayBeTurned = mayBeTurned)
    }

    /** Whether a bogey on [track], running [along], would hold a car made at the dock of [plan]. */
    private fun isOnTheTrackOf(plan: DockPlan, track: TrackAimedAt, along: Direction.Axis): Boolean {
        val span = listOf(track.link.from.anchor, track.link.to.anchor)
        val isItsTrack = plan.legsThrough.chains[plan.legsThrough.startedFrom].sharesASpanWith(span)
        return isItsTrack && plan.trackAxis == along && plan.dockLeg.gauge == track.link.gauge && plan.reach.isInside(BlockPos.containing(track.point))
    }

    /** The axis track running [toward] runs along, where it is square to the world. */
    private fun axisOf(toward: Vec3): Direction.Axis? =
        Direction.getApproximateNearest(toward).axis.takeIf { abs(toward.get(it)) > 1 - TURNED_OFF }

    /** A point on the track a player aims at, which way the track runs there, and the link it is on. */
    class TrackAimedAt(val link: Link, val point: Vec3, val toward: Vec3)

    /** Where the ghost of a bogey that one of [docks]' cars wants stands, where the aim passes through it. */
    private fun atAGhost(aim: Aim, docks: List<DockPlan>): Placing? {
        fun isAimedAt(cell: BlockPos) = AABB(cell).clip(aim.eye, aim.end).isPresent
        val ghost = docks.flatMap { it.ghosts }.firstOrNull { it.bogeys.keys.any(::isAimedAt) } ?: return null
        val bogey = LocomotionContent.bogeyFor(ghost.gauge) ?: return null
        return Placing(ghost.ghostOf(bogey), isAtAGhost = true)
    }

    /** The car track nearest the aim, where the aim passes near enough to it. */
    private fun trackAimedAt(aim: Aim, network: TrackNetwork, reachedABlockAt: Double?): TrackAimedAt? =
        pointsOnCarTrack(network, aim)
            .mapNotNull { track -> passing(track.point, aim, reachedABlockAt, track.link.gauge)?.let { track to it } }
            .minByOrNull { it.second }?.first

    /** Points along all the car track near enough [aim] to be reached. */
    private fun pointsOnCarTrack(network: TrackNetwork, aim: Aim): Sequence<TrackAimedAt> {
        fun isCarTrack(link: Link) = LocomotionContent.bogeyFor(link.gauge) != null
        return network.links.asSequence()
            .filter { isCarTrack(it) && isWithinReach(network.pointOf(it.from.anchor), network.pointOf(it.to.anchor), aim) }
            .flatMap { link -> pointsAlong(Track(network.pointsOf(link))).map { (point, toward) -> TrackAimedAt(link, point, toward) } }
    }

    private fun isWithinReach(from: Vec3, to: Vec3, aim: Aim): Boolean {
        val span = from.distanceTo(to)
        return from.distanceTo(aim.eye) < span + aim.reach + 1 || to.distanceTo(aim.eye) < span + aim.reach + 1
    }

    private fun pointsAlong(track: Track): List<Pair<Vec3, Vec3>> {
        val count = (track.length / LOOKED_AT_EVERY).toInt().coerceAtLeast(1)
        return (0..count).map { track.length * it / count }.map { track.pointAt(it) to track.towardAt(it) }
    }

    /** How far off the aim [point] on a line of [gauge] is, where it is within reach, near its rails and not behind the block aimed at. */
    private fun passing(point: Vec3, aim: Aim, reachedABlockAt: Double?, gauge: Gauge): Double? {
        val along = point.subtract(aim.eye).dot(aim.look)
        val isBehindTheBlock = reachedABlockAt != null && along > reachedABlockAt + BEHIND_A_BLOCK
        if (along < 0 || along > aim.reach || isBehindTheBlock) return null
        val off = point.distanceTo(aim.eye.add(aim.look.scale(along)))
        return off.takeIf { it < PASSES_WITHIN + gauge.railsApart / 2 }
    }
}
