package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.AnchorKind
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.AnchorTurn
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * The mouth of the catch cone at [anchor]: [middle] is where a ball's middle is as it comes out of its narrow end onto the
 * track, [inward] the way onto that track, and [up] the way up from it.
 */
class ConeMouth(val anchor: BlockPos, val middle: Vec3, val inward: Vec3, val up: Vec3) {

    /** Whether a ball [flying] is in the cone and on its way in, however squarely. */
    fun takes(flying: BallStep.Flying): Boolean {
        val fromTheMiddle = flying.where.subtract(middle)
        val out = -fromTheMiddle.dot(inward)
        val aside = fromTheMiddle.add(inward.scale(out)).length()
        val isWithinTheCone = out in 0.0..DEPTH && aside <= CATCHES_WITHIN
        return isWithinTheCone && flying.velocity.dot(inward) > GOING_IN
    }

    /** How long into [flight] a ball on it comes into the cone, in ticks; null where it never does. */
    fun entryOf(flight: BallRolling.Flight): Double? =
        (0..BallRolling.LONGEST_FLIGHT * Landing.SAMPLES_A_TICK)
            .firstOrNull { takes(flight.after(it.toDouble() / Landing.SAMPLES_A_TICK)) }
            ?.let { it.toDouble() / Landing.SAMPLES_A_TICK }

    companion object {
        /** How far aside of the way through it a ball's middle may be and be caught, and how far out from its track it reaches. */
        const val CATCHES_WITHIN = 2.5
        const val DEPTH = 2.0

        private const val GOING_IN = 0.001

        /** The mouth of the cone at [anchor], open on the side its track does not leave by; null where there is no cone. */
        fun of(network: TrackNetwork, anchor: BlockPos): ConeMouth? {
            if (!network.isACatchCone(anchor)) return null
            val link = network.linksAt(anchor).firstOrNull { it.gauge.isGravity }
            val opensOn = link?.endAt(anchor)?.side?.opposite ?: Side.BACK
            val inward = network.outwardAt(End(anchor, opensOn)).reverse()
            val track = link?.let(network::spanTrackOf) ?: Track(network.stubOf(anchor, opensOn.opposite, STUB_LENGTH))
            val along = if (link == null || link.from.anchor == anchor) 0.0 else track.length
            val up = BallRolling.upAt(track, along)
            return ConeMouth(anchor, network.pointOf(anchor).add(up.scale(GravityBall.RADIUS)), inward, up)
        }

        private const val STUB_LENGTH = 1.0
    }
}

/**
 * A ball's way through the catch cone at [cone], from where it came into it at [entered], a level's time, to the track it
 * leaves along [lasts] ticks later: a curve that carries on from its flight and comes out along the track at [speed].
 */
data class Funnel(
    val cone: BlockPos,
    val entered: Double,
    val lasts: Double,
    private val from: BallStep.Flying,
    private val to: Vec3,
    private val inward: Vec3,
    val speed: Double,
) {
    val leaves: Double get() = entered + lasts

    fun at(time: Double): BallStep.Flying {
        val share = ((time - entered) / lasts).coerceIn(0.0, 1.0)
        val squared = share * share
        val cubed = squared * share
        val leaving = inward.scale(speed)
        val where = from.where.scale(2 * cubed - 3 * squared + 1)
            .add(from.velocity.scale(lasts * (cubed - 2 * squared + share)))
            .add(to.scale(3 * squared - 2 * cubed))
            .add(leaving.scale(lasts * (cubed - squared)))
        return BallStep.Flying(where, from.velocity.lerp(leaving, share))
    }

    companion object {
        private const val SHORTEST = 1.0
        private const val LONGEST = 12.0

        /** Through [mouth] for a ball that comes into it [entry] ticks into [flight], keeping all its speed. */
        fun through(mouth: ConeMouth, flight: BallRolling.Flight, entry: Double): Funnel {
            val entering = flight.after(entry)
            val speed = entering.velocity.length().coerceAtMost(BallRolling.FASTEST)
            val lasts = (entering.where.distanceTo(mouth.middle) / speed).coerceIn(SHORTEST, LONGEST)
            return Funnel(mouth.anchor, flight.since + entry, lasts, entering, mouth.middle, mouth.inward, speed)
        }
    }
}

/**
 * An anchor for the end of a stretch of gravity track, where a ball coming through the air is caught from further out than
 * by track alone and keeps all its speed ([ConeMouth]). Placed by itself it opens toward its placer, and always away from the
 * one span it takes.
 */
class CatchConeBlock(properties: Properties) : TrackAnchorBlock(properties) {

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) Tracks.of(level).addCatchCone(pos, level)
    }

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        super.setPlacedBy(level, pos, state, placer, stack)
        if (level !is ServerLevel || placer == null) return
        val tracks = Tracks.of(level)
        tracks.turn(pos, CatchConePlacing.turnFacing(placer, tracks.network.turnOf(pos)), level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillACone = level.getBlockState(pos).block is CatchConeBlock
        if (!isStillACone) Tracks.of(level).removeCatchCone(pos, level)
    }
}

/** A catch cone, used on an open end of gravity track to put it there, or placed as any block is. */
class CatchConeItem(block: Block, properties: Properties) : BlockItem(block, properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return super.useOn(context)
        val reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition)
        return placedOnAnEnd(context.level, player, context.hand, reachedABlockAt) ?: super.useOn(context)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult =
        placedOnAnEnd(level, player, hand, reachedABlockAt = null) ?: InteractionResult.PASS

    private fun placedOnAnEnd(level: Level, player: Player, hand: InteractionHand, reachedABlockAt: Double?): InteractionResult? {
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val aim = Aim.of(player)
        val end = CatchConePlacing.aimedAmong(CatchConePlacing.openEndsNear(aim, network, level), aim, network, reachedABlockAt) ?: return null
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val state = block.defaultBlockState()
        level.setBlock(end, state, Block.UPDATE_ALL)
        val sound = state.soundType
        level.playSound(null, end, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch)
        player.getItemInHand(hand).consume(1, player)
        return InteractionResult.SUCCESS
    }
}

/** Where a held catch cone would go, the same on both sides. */
object CatchConePlacing {
    private const val BEHIND_A_BLOCK = 0.1
    private const val MARKER_HALF = 0.5
    private const val FACING_STRIDE_DEGREES = 45.0

    /** [turn] facing the way [placer] does, to the nearest eighth of a turn, so that a cone opens back toward them. */
    fun turnFacing(placer: LivingEntity, turn: AnchorTurn): AnchorTurn = turn.facing(placer.yRot.toDouble(), FACING_STRIDE_DEGREES)

    /** The plain anchors within [aim]'s reach where gravity track ends in the open. */
    fun openEndsNear(aim: Aim, network: TrackNetwork, level: Level): List<BlockPos> {
        fun isNear(anchor: BlockPos) = network.pointOf(anchor).distanceTo(aim.eye) < aim.reach + 1
        fun isPlain(anchor: BlockPos) = AnchorKind.of(level.getBlockState(anchor)) == AnchorKind.PLAIN
        return network.anchors.filter { isNear(it) && network.isAnOpenGravityEnd(it) && isPlain(it) }
    }

    /** [network] with a cone at [at], loose and facing the way [placer] does, or on the open end of track there. */
    fun withConeAt(at: BlockPos, network: TrackNetwork, placer: LivingEntity): TrackNetwork {
        val withCone = network.withAnchor(at).withCatchCone(at)
        val isLoose = network.linksAt(at).isEmpty()
        return if (isLoose) withCone.withTurn(at, turnFacing(placer, network.turnOf(at))) else withCone
    }

    /**
     * How far into [flight], in ticks, the cone at [cone] of [network] takes a ball on it; null where it does not, other
     * track catching it first or a block having stopped it [struckAt] ticks in. A cone with no track yet is judged as though it had some.
     */
    fun entryInto(cone: BlockPos, network: TrackNetwork, flight: BallRolling.Flight, struckAt: Long?): Double? {
        val entry = ConeMouth.of(network, cone)?.entryOf(flight) ?: return null
        val isStruckFirst = struckAt != null && struckAt < entry.toLong()
        val landing = Landing.of(network, flight)
        val isCaughtFirst = landing != null && landing.funnel?.cone != cone && (landing.funnel?.entered ?: landing.time - 1.0) - flight.since < entry
        return if (isStruckFirst || isCaughtFirst) null else entry
    }

    fun markerOf(end: BlockPos, network: TrackNetwork): AABB = network.pointOf(end).let { AABB(it, it).inflate(MARKER_HALF) }

    /** The one of [ends] that [aim] meets first, not behind a block it reached [reachedABlockAt] away. */
    fun aimedAmong(ends: List<BlockPos>, aim: Aim, network: TrackNetwork, reachedABlockAt: Double?): BlockPos? {
        val nearerThan = reachedABlockAt?.plus(BEHIND_A_BLOCK) ?: aim.reach
        fun metAt(end: BlockPos): Double? = markerOf(end, network).clip(aim.eye, aim.end).orElse(null)?.distanceTo(aim.eye)
        return ends.mapNotNull { end -> metAt(end)?.let { end to it } }
            .filter { (_, distance) -> distance <= nearerThan }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    }
}

/** The flight of the last ball this client saw leave its track, in each level. */
object LastFlightSeen {
    private val flights = mutableMapOf<ResourceKey<Level>, BallRolling.Flight>()

    /** Remembers [flight], unless one that began later is remembered already. */
    fun note(level: Level, flight: BallRolling.Flight) {
        val known = flights[level.dimension()]
        if (known == null || flight.since > known.since) flights[level.dimension()] = flight
    }

    fun inLevel(level: Level): BallRolling.Flight? = flights[level.dimension()]

    fun forget() = flights.clear()
}
