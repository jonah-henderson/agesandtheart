package co.voik.agesandtheart.content

import co.voik.agesandtheart.advancement.AgeTriggers
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import java.util.Collections
import java.util.WeakHashMap

/**
 * Temperstone climbers: any wall can be climbed, and temperstone's underside hung from as well (design §7.1.2).
 *
 * **Temperstone takes hold of them; anything else they must take hold of.** Against temperstone a climber is held by
 * touch alone. Against any other surface they are held once they have pushed into it, and from then on the way
 * temperstone holds them, until they step off it, let go to the ground, or leave it behind. Touch alone everywhere
 * would hang a player in the air in every corridor they jumped along.
 *
 * **Temperstone is free to climb, and anything else wears them** by the distance climbed, as rime skates wear by the
 * distance skated ([RimeSkates.wearFromSkating]).
 *
 * They share the boot slot with [RimeSkates], so owning both is a choice between going fast and going up.
 */
object Temperstone {

    /**
     * Whether [entity] may climb where it is.
     *
     * Only ever widens the answer — a false result leaves vanilla's own standing, so this can never take a
     * ladder away from someone in the wrong boots.
     */
    @JvmStatic
    fun climbing(entity: LivingEntity): Boolean =
        wearing(entity) && (onTemperstone(entity) || entity in holdingOn(entity))

    /**
     * The start of a climber's tick, which on the server is after their move: it arrived with their packet. The server
     * then moves them itself with no input, which forgets that they were pushing into a wall.
     */
    @JvmStatic
    fun beforeTheTick(entity: LivingEntity) {
        if (!entity.level().isClientSide) afterTheMove(entity)
    }

    /** The end of a climber's tick, which on the client is after their move. */
    @JvmStatic
    fun afterTheTick(entity: LivingEntity) {
        if (entity.level().isClientSide) afterTheMove(entity)
    }

    /**
     * Takes or lets go of a wall, notes a climb of temperstone for the advancements, and wears the boots for a climb of
     * anything else. Runs on both sides, since the client climbs and the server charges.
     */
    private fun afterTheMove(entity: LivingEntity) {
        takeHold(entity)
        noteClimbing(entity)
        wearFromClimbing(entity)
    }

    private fun wearing(entity: LivingEntity): Boolean =
        entity is Player && entity.getItemBySlot(EquipmentSlot.FEET).item === AgeContent.TEMPERSTONE_CLIMBERS

    private fun onTemperstone(entity: LivingEntity): Boolean = againstIt(entity) || hangingFromIt(entity)

    /**
     * Takes hold of a wall the climber pushed into, and lets go of one they stepped off.
     *
     * On the ground a wall is held only while pushed against, so walking beside one does not slow the walk to a
     * ladder's pace. Off the ground it is held by adjacency, as temperstone is, so letting go of forward does not
     * drop the climber.
     */
    private fun takeHold(entity: LivingEntity) {
        val holding = holdingOn(entity)
        val pushing = entity.horizontalCollision
        val holds = wearing(entity) &&
            againstAnything(entity) &&
            (pushing || entity in holding) &&
            (pushing || !entity.onGround())
        if (holds) holding.add(entity) else holding.remove(entity)
    }

    /**
     * Whether the entity hangs from temperstone over its head: off the ground, with the stuff within [REACH] of its
     * crown anywhere across its width. Clinging rather than walking upside down — climbing holds it there and lets it
     * edge along at a ladder's pace, and sneaking lets go. Never on the ground, so a low corridor of it does not slow
     * the walk.
     */
    private fun hangingFromIt(entity: LivingEntity): Boolean {
        if (entity.onGround()) return false
        val box = entity.boundingBox
        val above = BlockPos.betweenClosed(
            BlockPos.containing(box.minX, box.maxY + REACH, box.minZ),
            BlockPos.containing(box.maxX, box.maxY + REACH, box.maxZ),
        )
        return above.any { temperstoneAt(entity, it) }
    }

    /**
     * Whether the entity is up against temperstone.
     *
     * Adjacency alone, and deliberately not `horizontalCollision`: that flag is only true while you are
     * pushing into the wall, so letting go of forward would end the climb and drop you — the opposite of
     * [heldOn]'s rule that stopping leaves you where you are.
     *
     * Feet and head are both asked so a wall is not lost halfway up as the feet clear a ledge.
     */
    private fun againstIt(entity: LivingEntity): Boolean = against(entity, ::temperstoneAt)

    /** Whether the entity is up against anything solid, by [againstIt]'s rule. */
    private fun againstAnything(entity: LivingEntity): Boolean = against(entity, ::solidAt)

    private fun against(entity: LivingEntity, wall: (LivingEntity, BlockPos) -> Boolean): Boolean {
        val feet = entity.blockPosition()
        return Direction.Plane.HORIZONTAL.any { way ->
            wall(entity, feet.relative(way)) || wall(entity, feet.above().relative(way))
        }
    }

    private fun temperstoneAt(entity: LivingEntity, at: BlockPos): Boolean =
        entity.level().getBlockState(at).`is`(AgeContent.TEMPERSTONE_BLOCK)

    private fun solidAt(entity: LivingEntity, at: BlockPos): Boolean =
        !entity.level().getBlockState(at).getCollisionShape(entity.level(), at).isEmpty

    /**
     * The vertical motion of a climber holding a wall, replacing a ladder's slow slide.
     *
     * A ladder drops you at 0.15 unless you sneak; this holds you still unless you ask to move. Sneak
     * descends at a ladder's own rate, and rising is left to vanilla, which already lifts anything pressed
     * into a climbable or jumping against one.
     *
     * Returns null where the entity is not climbing, leaving vanilla's rule alone.
     */
    @JvmStatic
    fun heldOn(entity: LivingEntity, rising: Double): Double? {
        if (!climbing(entity)) return null
        if (entity.isShiftKeyDown) return -LADDER_RATE
        return maxOf(rising, HOLDING)
    }

    /**
     * Tells the advancements a climber is going up temperstone. Server-side, on the movement the client
     * reported, since the server never runs a player's own climbing.
     */
    private fun noteClimbing(entity: LivingEntity) {
        if (entity !is ServerPlayer) return
        if (!wearing(entity) || !onTemperstone(entity)) return
        val isGoingUp = entity.knownMovement.y > GOING_UP
        if (isGoingUp) AgeTriggers.CLIMBED_TEMPERSTONE.trigger(entity)
    }

    /**
     * Spends a little of the boots while they climb something other than temperstone, **only while going
     * somewhere**: holding still on a wall costs nothing.
     *
     * Drawn at a chance proportional to the distance covered this tick, as [RimeSkates.wearFromSkating] is, and on
     * `knownMovement` for the reason given there.
     */
    private fun wearFromClimbing(entity: LivingEntity) {
        if (entity !is ServerPlayer) return
        if (entity !in holdingOn(entity) || onTemperstone(entity) || entity.onGround()) return
        val climbed = entity.knownMovement.length()
        if (entity.random.nextDouble() * BLOCKS_PER_POINT >= climbed) return
        entity.getItemBySlot(EquipmentSlot.FEET).hurtAndBreak(ONE_POINT, entity, EquipmentSlot.FEET)
    }

    /**
     * The climbers holding on to a wall that is not temperstone, as each side has them: a player is equal to their other
     * self in a single-player game, so one set would mix the two. Weak, so a player who leaves takes their entry with them.
     */
    private val holdingOnTheClient = nobodyYet()
    private val holdingOnTheServer = nobodyYet()

    private fun nobodyYet(): MutableSet<LivingEntity> = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

    private fun holdingOn(entity: LivingEntity): MutableSet<LivingEntity> =
        if (entity.level().isClientSide) holdingOnTheClient else holdingOnTheServer

    /** A ladder's slide, borrowed so going down feels like something players already know. */
    private const val LADDER_RATE = 0.15

    private const val HOLDING = 0.0

    private const val GOING_UP = 0.05

    /**
     * How far a climber climbs something other than temperstone per point of durability: some eight hundred
     * blocks to a pair, a few dozen cliffs. The repulsors wear by it too ([ArcHover]).
     */
    const val BLOCKS_PER_POINT = 4.0

    private const val ONE_POINT = 1

    /** How far over a climber's crown temperstone may be and still be held: a jump's reach, short of a gap. */
    private const val REACH = 0.3
}
