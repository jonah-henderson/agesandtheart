package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.DockBlock
import co.voik.agesandtheart.locomotion.DockPlan
import co.voik.agesandtheart.locomotion.DockPlans
import co.voik.agesandtheart.locomotion.Docks
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.BuildableArea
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
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * A bogey, put where it holds a car: aimed at the track through a dock with no bogey in its buildable area yet, at the dock,
 * on the side of the track the player looks from; aimed into a dock's area that wants a bogey of its gauge, where the dock's
 * ghost shows;
 * aimed at other track of its gauge running square to the world, beside it on the side the player looks from. Put anywhere
 * else, it is only what it looks like.
 */
class BogeyItem(private val bogey: BogeyBlock, properties: Properties) : BlockItem(bogey, properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return super.useOn(context)
        val reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition)
        return placedForACar(context.level, player, context.hand, reachedABlockAt) ?: super.useOn(context)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult =
        placedForACar(level, player, hand, reachedABlockAt = null) ?: InteractionResult.PASS

    /** Puts a bogey where it holds a car, where the player aims at such a place; null where they do not. */
    private fun placedForACar(level: Level, player: Player, hand: InteractionHand, reachedABlockAt: Double?): InteractionResult? {
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val placing = BogeyPlacing.aimed(Aim.of(player), bogey, network, level, reachedABlockAt) ?: return null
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
        val (onAnchors, inTheOpen) = placing.states.entries.partition { CarriedBlocks.mayCarryAt(level, it.key) }
        for ((position, state) in onAnchors) CarriedBlocks.carry(level, position, state, data = null)
        for ((position, state) in inTheOpen) level.setBlock(position, state, Block.UPDATE_ALL)
        val first = placing.states.entries.first()
        val sound = first.value.soundType
        level.playSound(null, first.key, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * PITCHED)
        player.getItemInHand(hand).consume(1, player)
        placing.emptyDock?.let { turnTheAreaOf(it, level) }
        return InteractionResult.SUCCESS
    }

    /** The empty buildable area of [plan]'s dock turned to the side its first bogey went on, as [plan] has it. */
    private fun turnTheAreaOf(plan: DockPlan, level: ServerLevel) {
        val stop = Tracks.of(level).network.stopAt(plan.dock)
        if (stop.area.side != plan.side) Docks.setStop(level, plan.dock, stop.copy(area = BuildableArea(plan.side)))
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

    /** Where a bogey of [bogey]'s kind aimed as [aim] goes to hold a car, with a block aimed at [reachedABlockAt] away if any. */
    fun aimed(aim: Aim, bogey: BogeyBlock, network: TrackNetwork, level: Level, reachedABlockAt: Double?): Placing? {
        val docks = docksNear(aim.eye, network, level)
        intoTheArea(aim, bogey, docks)?.let { return it }
        val aimedAt = trackAimedAt(aim, bogey, network, reachedABlockAt) ?: return null
        return atAnEmptyDock(aimedAt, aim, bogey, docks, network, level) ?: onTrack(aimedAt, aim, bogey)
    }

    private fun docksNear(eye: Vec3, network: TrackNetwork, level: Level): List<DockPlan> = network.anchors
        .filter { it.distToCenterSqr(eye) < DOCKS_WITHIN * DOCKS_WITHIN && level.getBlockState(it).block is DockBlock }
        .mapNotNull { DockPlans.of(it, network, level) }

    /**
     * Where a bogey aimed at the track through a dock among [docks] with no bogey in its buildable area goes: at the dock, on the side of
     * its track the player looks from, where it holds a car made there.
     */
    private fun atAnEmptyDock(aimedAt: TrackAimedAt, aim: Aim, bogey: BogeyBlock, docks: List<DockPlan>, network: TrackNetwork, level: Level): Placing? {
        val span = listOf(aimedAt.link.from.anchor, aimedAt.link.to.anchor)
        fun isThroughIt(plan: DockPlan) = plan.legsThrough.chains[plan.legsThrough.startedFrom].sharesASpanWith(span)
        fun isEmptyForIt(plan: DockPlan) = !plan.hasABogey && plan.dockLeg.gauge == bogey.gauge
        val dock = docks.firstOrNull { isEmptyForIt(it) && isThroughIt(it) } ?: return null
        val toTheEye = aim.eye.subtract(aimedAt.point)
        val side = Direction.entries.filter { BuildableArea.mayLie(it, dock.trackAxis) }.maxBy { it.unitVec3.dot(toTheEye) }
        val sided = DockPlans.of(dock.dock, network, level, onSide = side) ?: return null
        return Placing(sided.dockLeg.ghostOf(bogey), emptyDock = sided)
    }

    /** A point on the track a player aims at, which way the track runs there, and the link it is on. */
    class TrackAimedAt(val link: Link, val point: Vec3, val toward: Vec3)

    /**
     * Where the ghost of a bogey of [bogey]'s gauge stands: the ghost aimed at, or else the one in the first of [docks]'
     * buildable areas the aim passes through.
     */
    fun intoTheArea(aim: Aim, bogey: BogeyBlock, docks: List<DockPlan>): Placing? {
        fun isAimedAt(cell: BlockPos) = AABB(cell).clip(aim.eye, aim.end).isPresent
        fun ghostsIn(plan: DockPlan) = plan.ghosts.filter { it.gauge == bogey.gauge }.map { plan to it }
        val ghosts = docks.flatMap(::ghostsIn)
        val aimedAt = ghosts.firstOrNull { (_, ghost) -> ghost.bogeys.keys.any(::isAimedAt) }
        val aimedInto = ghosts.firstOrNull { (plan, _) -> AABB.of(plan.worldBox).clip(aim.eye, aim.end).isPresent }
        val (plan, ghost) = aimedAt ?: aimedInto ?: return null
        val isWithinTheArea = ghost.bogeys.keys.all(plan.worldBox::isInside)
        return if (isWithinTheArea) Placing(ghost.ghostOf(bogey)) else Placing(emptyMap(), refusal = "ghost_outside_the_area")
    }

    /** The track of [bogey]'s gauge nearest the aim, where the aim passes near enough to it. */
    private fun trackAimedAt(aim: Aim, bogey: BogeyBlock, network: TrackNetwork, reachedABlockAt: Double?): TrackAimedAt? {
        val nearest = network.links
            .filter { it.gauge == bogey.gauge && isWithinReach(network.pointOf(it.from.anchor), network.pointOf(it.to.anchor), aim) }
            .flatMap { link -> pointsAlong(Track(network.pointsOf(link))).map { link to it } }
            .mapNotNull { (link, along) -> passing(along.first, aim, reachedABlockAt, bogey.gauge)?.let { Triple(link, along, it) } }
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
