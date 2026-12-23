package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.DetectedCars
import co.voik.agesandtheart.locomotion.DockBlock
import co.voik.agesandtheart.locomotion.DockPlan
import co.voik.agesandtheart.locomotion.DockPlans
import co.voik.agesandtheart.locomotion.MakingACar
import co.voik.agesandtheart.locomotion.Docks
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailLines
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.BuildingSide
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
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
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * The one bogey, put where it holds a car as the block of the gauge there: aimed at the track through a dock with no bogey on
 * its line yet, at the dock, on the side of the track the player looks from, the dock remembering its scenery as it stands
 * then; aimed at a ghost of a bogey a dock's car wants, where the ghost shows; aimed at other car track running square to the
 * world, beside it on the side the player looks from; put against a car standing at a dock, on it there, its wheels out from
 * the car, of the gauge the car still wants on track running that way or else its dock's. Put anywhere else it is [lookedLike], only what it looks like, which
 * the track wrench changes.
 */
class BogeyItem(lookedLike: BogeyBlock, properties: Properties) : BlockItem(lookedLike, properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return super.useOn(context)
        val reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition)
        val placedOnTrack = placedForACar(context.level, player, context.hand, reachedABlockAt)
        return placedOnTrack ?: placedOnACar(context, player) ?: super.useOn(context)
    }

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
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val placing = BogeyPlacing.aimed(player, network, reachedABlockAt) ?: return null
        return put(placing, level, player, hand)
    }

    private fun put(placing: BogeyPlacing.Placing, level: Level, player: Player, hand: InteractionHand): InteractionResult {
        if (placing.refusal != null) {
            (player as? ServerPlayer)?.sendOverlayMessage(Component.translatable("bogey.${Locomotion.MOD_ID}.${placing.refusal}"))
            return InteractionResult.FAIL
        }
        fun isFree(position: BlockPos) = level.getBlockState(position).canBeReplaced() || CarriedBlocks.mayCarryAt(level, position)
        if (!placing.states.keys.all(::isFree)) {
            (player as? ServerPlayer)?.sendOverlayMessage(Component.translatable("bogey.${Locomotion.MOD_ID}.in_the_way"))
            return InteractionResult.FAIL
        }
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        placing.emptyDock?.let { GroundAtDocks.of(level).remember(it.dock, level, except = RailLines.of(level).cellsStandingAsBlocks(level)) }
        val (onAnchors, inTheOpen) = placing.states.entries.partition { CarriedBlocks.mayCarryAt(level, it.key) }
        for ((position, state) in onAnchors) CarriedBlocks.carry(level, position, state, data = null)
        for ((position, state) in inTheOpen) level.setBlock(position, state, Block.UPDATE_ALL)
        val first = placing.states.entries.first()
        val sound = first.value.soundType
        level.playSound(null, first.key, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * PITCHED)
        player.getItemInHand(hand).consume(1, player)
        placing.emptyDock?.let { buildOnItsSide(it, level) }
        return InteractionResult.SUCCESS
    }

    /** [plan]'s dock set to build its car on the side its first bogey went on, as [plan] has it. */
    private fun buildOnItsSide(plan: DockPlan, level: ServerLevel) {
        val stop = Tracks.of(level).network.stopAt(plan.dock)
        if (stop.building.side != plan.side) Docks.setStop(level, plan.dock, stop.copy(building = BuildingSide(plan.side)))
    }

    companion object {
        private const val PITCHED = 0.8f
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

    /** What a bogey goes in, as it stands: the blocks it is; the plan of the empty dock it goes at, if it does; or why it cannot go where it is aimed. */
    class Placing(val states: Map<BlockPos, BlockState>, val refusal: String? = null, val emptyDock: DockPlan? = null)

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
        val bogey = LocomotionContent.bogeyFor(aimedAt.link.gauge) ?: return null
        return atAnEmptyDock(aimedAt, aim, bogey, docks, network, level) ?: onTrack(aimedAt, aim, bogey)
    }

    /**
     * Where a bogey put as [context] says goes on the car standing at a dock that the block at [clicked] is part of, turned out
     * from it; null where that is no such car's. It is refused where a wide one has no room for its partner.
     */
    fun onACar(context: BlockPlaceContext, clicked: BlockPos, level: ServerLevel): Placing? {
        val at = context.clickedPos
        if (at == clicked || !context.canPlace()) return null
        val network = Tracks.of(level).network
        fun isWithinReach(dock: BlockPos) = level.isLoaded(dock) && level.getBlockState(dock).block is DockBlock && BuildingSide.reachAbout(dock).isInside(clicked)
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

    /** The docks near [player], each planned for the car they last detected there, as its ghosts are drawn for them. */
    private fun docksNear(player: Player, network: TrackNetwork): List<DockPlan> {
        val level = player.level()
        return network.anchors
            .filter { it.distToCenterSqr(player.eyePosition) < DOCKS_WITHIN * DOCKS_WITHIN && level.getBlockState(it).block is DockBlock }
            .mapNotNull { DockPlans.of(it, network, level, carCells = DetectedCars.at(player, it)) }
    }

    /**
     * Where a bogey aimed at the track through a dock among [docks] with no bogey on its line goes: at the dock, on the side of
     * its track the player looks from, where it holds a car made there.
     */
    private fun atAnEmptyDock(aimedAt: TrackAimedAt, aim: Aim, bogey: BogeyBlock, docks: List<DockPlan>, network: TrackNetwork, level: Level): Placing? {
        val span = listOf(aimedAt.link.from.anchor, aimedAt.link.to.anchor)
        fun isThroughIt(plan: DockPlan) = plan.legsThrough.chains[plan.legsThrough.startedFrom].sharesASpanWith(span)
        fun isEmptyForIt(plan: DockPlan) = !plan.hasABogey && plan.dockLeg.gauge == bogey.gauge
        val dock = docks.firstOrNull { isEmptyForIt(it) && isThroughIt(it) } ?: return null
        val toTheEye = aim.eye.subtract(aimedAt.point)
        val side = Direction.entries.filter { BuildingSide.mayLie(it, dock.trackAxis) }.maxBy { it.unitVec3.dot(toTheEye) }
        val sided = DockPlans.of(dock.dock, network, level, onSide = side) ?: return null
        return Placing(sided.dockLeg.ghostOf(bogey), emptyDock = sided)
    }

    /** A point on the track a player aims at, which way the track runs there, and the link it is on. */
    class TrackAimedAt(val link: Link, val point: Vec3, val toward: Vec3)

    /** Where the ghost of a bogey that one of [docks]' cars wants stands, where the aim passes through it. */
    private fun atAGhost(aim: Aim, docks: List<DockPlan>): Placing? {
        fun isAimedAt(cell: BlockPos) = AABB(cell).clip(aim.eye, aim.end).isPresent
        val ghost = docks.flatMap { it.ghosts }.firstOrNull { it.bogeys.keys.any(::isAimedAt) } ?: return null
        val bogey = LocomotionContent.bogeyFor(ghost.gauge) ?: return null
        return Placing(ghost.ghostOf(bogey))
    }

    /** The car track nearest the aim, where the aim passes near enough to it. */
    private fun trackAimedAt(aim: Aim, network: TrackNetwork, reachedABlockAt: Double?): TrackAimedAt? {
        fun isCarTrack(link: Link) = LocomotionContent.bogeyFor(link.gauge) != null
        val nearest = network.links
            .filter { isCarTrack(it) && isWithinReach(network.pointOf(it.from.anchor), network.pointOf(it.to.anchor), aim) }
            .flatMap { link -> pointsAlong(Track(network.pointsOf(link))).map { link to it } }
            .mapNotNull { (link, along) -> passing(along.first, aim, reachedABlockAt, link.gauge)?.let { Triple(link, along, it) } }
            .minByOrNull { it.third }
            ?: return null
        val (link, along) = nearest
        return TrackAimedAt(link, along.first, along.second)
    }

    /** Beside the track [aimedAt], on the side the player looks from; refused where it is not square. */
    private fun onTrack(aimedAt: TrackAimedAt, aim: Aim, bogey: BogeyBlock): Placing {
        val point = aimedAt.point
        val toward = aimedAt.toward
        val runs = Direction.getApproximateNearest(toward)
        val isSquare = toward.dot(runs.unitVec3) > 1 - TURNED_OFF || toward.dot(runs.unitVec3) < -(1 - TURNED_OFF)
        if (!isSquare) return Placing(emptyMap(), refusal = "track_not_square")
        val sides = if (runs.axis.isVertical) Direction.Plane.HORIZONTAL.toList() else listOf(Direction.UP, Direction.DOWN)
        val toTheEye = aim.eye.subtract(point)
        val carSide = sides.maxBy { it.unitVec3.dot(toTheEye) }
        val cells = DockPlans.cellsAround(point, DockPlans.thirdAxis(runs.axis, carSide.axis), bogey.gauge)
        return Placing(cells.mapValues { (_, partner) -> bogey.mountedState(carSide.opposite, runs.axis, partner) })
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
