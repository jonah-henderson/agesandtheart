package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.DeckShape
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TurntablePart
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.ItemTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

/** What a player aims at to set its look: a span of rails, one part of a turntable, or a rail support; and where the aim meets it. */
sealed interface LookTarget {
    val at: Vec3

    fun lookIn(network: TrackNetwork): Block?

    data class OfASpan(val link: Link, override val at: Vec3) : LookTarget {
        override fun lookIn(network: TrackNetwork): Block? = network.lookOf(link)
    }

    data class OfATurntable(val pivot: BlockPos, val part: TurntablePart, override val at: Vec3) : LookTarget {
        override fun lookIn(network: TrackNetwork): Block? = network.turntableAt(pivot)?.lookOf(part)
    }

    data class OfASupport(val cell: BlockPos, override val at: Vec3) : LookTarget {
        override fun lookIn(network: TrackNetwork): Block? = network.supports[cell]?.look
    }
}

/**
 * Looks set by hand: a full block used on a span of rails, on a turntable's platform, pin or ring, or on a rail support's
 * block, draws it in that block's texture, taking nothing; an axe puts its own look back. Sneaking places the block as it would anywhere. Both sides
 * work out the same aim, from the player's eye, as a bogey's is.
 */
object HandLooks {
    /** How near the aim must pass a span's rails, beyond the half of its gauge, in blocks; and how often along it to look. */
    private const val PASSES_RAILS_WITHIN = 0.2
    private const val LOOKED_AT_EVERY = 0.25

    /** How far behind the face of the block aimed at the part may be, and how finely the aim is stepped through a deck. */
    private const val BEHIND_A_BLOCK = 0.1
    private const val DECK_STEP = 0.05
    private const val DECK_SLACK = 0.08
    private const val NEAR_A_DECK = 3.0

    /** The block whose look [stack] would set: any full one. */
    fun blockShownBy(stack: ItemStack): Block? {
        val block = (stack.item as? BlockItem)?.block ?: return null
        return block.takeIf { it.defaultBlockState().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) }
    }

    private fun isResetting(stack: ItemStack): Boolean = stack.`is`(ItemTags.AXES)

    /** What [player] using [hand] does to a look, as an interaction's result; null where it is not ours to answer. */
    fun used(player: Player, hand: InteractionHand): InteractionResult? {
        val stack = player.getItemInHand(hand)
        val shown = blockShownBy(stack)
        val isResetting = isResetting(stack)
        val usesNothingOfOurs = shown == null && !isResetting
        if (usesNothingOfOurs || player.isSecondaryUseActive || player.isSpectator) return null
        val level = player.level()
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val hit = blockHitBy(player)
        val target = supportHit(hit, network) ?: aimed(Aim.of(player), network, level, hit?.location?.distanceTo(player.eyePosition)) ?: return null
        val current = target.lookIn(network)
        if (isResetting && current == null) return null
        if (level is ServerLevel && current != shown) {
            set(target, shown, level)
            val sound = shown?.defaultBlockState()?.soundType?.placeSound ?: SoundEvents.AXE_SCRAPE.value()
            level.playSound(null, BlockPos.containing(target.at), sound, SoundSource.BLOCKS, 1.0f, 1.0f)
        }
        return InteractionResult.SUCCESS
    }

    private fun set(target: LookTarget, block: Block?, level: ServerLevel) {
        val tracks = Tracks.of(level)
        when (target) {
            is LookTarget.OfASpan -> tracks.setSpanLook(target.link, block)
            is LookTarget.OfATurntable -> tracks.setTurntableLook(target.pivot, target.part, block)
            is LookTarget.OfASupport -> tracks.setSupportLook(target.cell, block, level)
        }
    }

    private fun blockHitBy(player: Player): BlockHitResult? =
        (player.pick(player.blockInteractionRange(), 1.0f, false) as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }

    /** The support whose block [hit] is on, where the track keeps one there. */
    private fun supportHit(hit: BlockHitResult?, network: TrackNetwork): LookTarget.OfASupport? {
        val cell = hit?.blockPos ?: return null
        return if (cell in network.supports) LookTarget.OfASupport(cell, hit.location) else null
    }

    /** The span or turntable part [aim] meets first, not behind a block it reached [reachedABlockAt] away. */
    fun aimed(aim: Aim, network: TrackNetwork, level: Level, reachedABlockAt: Double?): LookTarget? {
        val nearerThan = reachedABlockAt?.plus(BEHIND_A_BLOCK) ?: aim.reach
        val candidates = listOfNotNull(spanAimedAt(aim, network, nearerThan), turntablePartAimedAt(aim, network, level, nearerThan))
        return candidates.minByOrNull { it.at.distanceTo(aim.eye) }
    }

    /** The span [aim] meets first, not behind a block it reached [reachedABlockAt] away, and where it meets it. */
    fun spanAimed(aim: Aim, network: TrackNetwork, reachedABlockAt: Double?): LookTarget.OfASpan? =
        spanAimedAt(aim, network, reachedABlockAt?.plus(BEHIND_A_BLOCK) ?: aim.reach)

    private fun spanAimedAt(aim: Aim, network: TrackNetwork, nearerThan: Double): LookTarget.OfASpan? {
        fun isWithinReach(link: Link): Boolean {
            val from = network.pointOf(link.from.anchor)
            val to = network.pointOf(link.to.anchor)
            val span = from.distanceTo(to)
            return from.distanceTo(aim.eye) < span + aim.reach + 1 || to.distanceTo(aim.eye) < span + aim.reach + 1
        }
        fun pointsAlong(link: Link): List<Vec3> {
            val track = network.spanTrackOf(link)
            val count = (track.length / LOOKED_AT_EVERY).toInt().coerceAtLeast(1)
            return (0..count).map { track.pointAt(track.length * it / count) }
        }
        fun isPassedBy(point: Vec3, link: Link): Boolean {
            val along = point.subtract(aim.eye).dot(aim.look)
            if (along < 0 || along > nearerThan) return false
            return point.distanceTo(aim.eye.add(aim.look.scale(along))) <= link.gauge.railsApart / 2 + PASSES_RAILS_WITHIN
        }
        return network.links.filter(::isWithinReach)
            .flatMap { link -> pointsAlong(link).filter { isPassedBy(it, link) }.map { LookTarget.OfASpan(link, it) } }
            .minByOrNull { it.at.distanceTo(aim.eye) }
    }

    /** The first part of a turntable the aim passes through, stepping along it: its pin, its ring or its platform. */
    private fun turntablePartAimedAt(aim: Aim, network: TrackNetwork, level: Level, nearerThan: Double): LookTarget.OfATurntable? {
        val near = network.turntables.filter { (pivot, turntable) ->
            network.pointOf(pivot).distanceTo(aim.eye) < aim.reach + turntable.reach + NEAR_A_DECK
        }
        if (near.isEmpty()) return null
        val decks = near.map { (pivot, turntable) ->
            val middle = network.pointOf(pivot)
            val shape = DeckShape(turntable, middle.y, DeckShape.carriedFromYOf(pivot, turntable, level))
            val along = TrackNetwork.headingOf(turntable.heading)
            Triple(pivot, middle, shape) to along
        }
        val steps = (nearerThan / DECK_STEP).toInt()
        for (step in 0..steps) {
            val point = aim.eye.add(aim.look.scale(step * DECK_STEP))
            for ((deck, along) in decks) {
                val (pivot, middle, shape) = deck
                partAt(point, middle, along, shape)?.let { return LookTarget.OfATurntable(pivot, it, point) }
            }
        }
        return null
    }

    /** The part of the deck about [middle], lying [along], that [point] is in, if any. */
    private fun partAt(point: Vec3, middle: Vec3, along: Vec3, shape: DeckShape): TurntablePart? {
        val offset = point.subtract(middle)
        val outFromThePin = sqrt(offset.x * offset.x + offset.z * offset.z)
        fun isBetween(y: Double, one: Double, other: Double) = y >= minOf(one, other) - DECK_SLACK && y <= maxOf(one, other) + DECK_SLACK
        val reach = shape.turntable.reach
        val isInThePin = outFromThePin <= DeckShape.POST_THICKNESS / 2 + DECK_SLACK && isBetween(point.y, shape.girdersFar, shape.carriedFrom)
        val isInTheRing = abs(outFromThePin - reach) <= DeckShape.RING_THICKNESS / 2 + DECK_SLACK &&
            abs(point.y - shape.ringY) <= DeckShape.RING_THICKNESS / 2 + DECK_SLACK
        val across = Vec3(-along.z, 0.0, along.x)
        val isOverTheDeck = abs(offset.dot(along)) <= reach && abs(offset.dot(across)) <= shape.width / 2
        val isInThePlatform = isOverTheDeck && isBetween(point.y, middle.y, shape.girdersFar)
        return when {
            isInThePin -> TurntablePart.PIN
            isInTheRing -> TurntablePart.RING
            isInThePlatform -> TurntablePart.PLATFORM
            else -> null
        }
    }
}
