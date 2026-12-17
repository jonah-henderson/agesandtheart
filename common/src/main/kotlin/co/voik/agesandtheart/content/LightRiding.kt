package co.voik.agesandtheart.content

import co.voik.agesandtheart.optics.BeamSegment
import co.voik.agesandtheart.optics.LightPulse
import co.voik.agesandtheart.optics.LitWays
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.tags.DamageTypeTags
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import java.util.UUID

/**
 * Astrite boots take their wearer into a laser of a full light, to ride it and the conduits it runs into as light does
 * ([LightPulse], Jonah): the way along it they are looking, whichever way it shines.
 *
 * Only whoever jumps or falls into one is taken, so a beam across a doorway can be walked through in them. Being taken in
 * ends a fall. Jumping out leaves at the light's pace, and sneaking drops out of it.
 */
object LightRiding {

    /** A laser's whole line, which whoever just left it is not taken back into. */
    private data class Line(val axis: Direction.Axis, val through: BlockPos) {
        fun isOf(laser: BeamSegment): Boolean = laser.direction.axis == axis &&
            Direction.Axis.entries.all { it == axis || laser.from.get(it) == through.get(it) }
    }

    /** What a wearer off the ground has done since they left it. */
    private class Aloft(var hasJumped: Boolean = false, var left: Line? = null, var leftAt: Int = 0)

    private val aloft = mutableMapOf<UUID, Aloft>()

    fun wornBy(entity: Entity): Boolean =
        entity is LivingEntity && entity.getItemBySlot(EquipmentSlot.FEET).item === AgeContent.ASTRITE_BOOTS

    /** The end of a server tick: every wearer who has jumped or fallen into a laser taken into it. */
    fun tick(server: MinecraftServer) {
        aloft.keys.removeIf { server.playerList.getPlayer(it) == null }
        for (player in server.playerList.players) if (wornBy(player)) lookForALaser(player)
    }

    fun serverStopped() = aloft.clear()

    private fun lookForALaser(player: ServerPlayer) {
        if (player.onGround() || player.isPassenger || !player.isAlive) {
            aloft.remove(player.uuid)
            return
        }
        val since = aloft.getOrPut(player.uuid) { Aloft() }
        if (player.knownMovement.y > RISES_FASTER_THAN) since.hasJumped = true
        val isOnTheirOwnWing = player.abilities.flying || player.isSpectator
        val isComingDown = player.fallDistance > FALLS_FARTHER_THAN || player.isFallFlying
        val mayBeTaken = (since.hasJumped || isComingDown) && !isOnTheirOwnWing && !player.isShiftKeyDown
        if (!mayBeTaken) return
        val level = player.level()
        val justLeft = since.left?.takeIf { level.server.tickCount - since.leftAt < NOT_TAKEN_BACK_FOR }
        val (laser, at) = LitWays.laserThrough(level, player.boundingBox) { justLeft?.isOf(it) != true } ?: return
        // The very end of a laser lies on the face of what it meets, which is as near to one block as to the other.
        val (start, end) = laser.ends()
        val cell = BlockPos.containing(at.lerp(start.lerp(end, HALF), FROM_ITS_END))
        val alongIt = Direction.fromAxisAndDirection(laser.direction.axis, lookingAlong(player, laser.direction.axis))
        val travelling = listOf(alongIt, alongIt.opposite).firstOrNull { LitWays.loaded(level).mayPass(cell, it) } ?: return
        aloft.remove(player.uuid)
        player.resetFallDistance()
        LightPulse.takeIn(level, player, cell, travelling)
    }

    private fun lookingAlong(player: Player, axis: Direction.Axis): Direction.AxisDirection {
        val look = player.lookAngle.get(axis)
        return if (look < 0.0) Direction.AxisDirection.NEGATIVE else Direction.AxisDirection.POSITIVE
    }

    /** [player] let out of the light running through [cell] along [axis], which does not take them straight back. */
    fun cameOut(player: ServerPlayer, cell: BlockPos, axis: Direction.Axis) {
        aloft[player.uuid] = Aloft(hasJumped = true, Line(axis, cell), player.level().server.tickCount)
    }

    /** A block ridden, drawn rather than counted, as the skates' wear is. */
    fun wearFromRiding(player: Player) {
        if (player.random.nextInt(BLOCKS_PER_POINT) != 0) return
        player.getItemBySlot(EquipmentSlot.FEET).hurtAndBreak(1, player, EquipmentSlot.FEET)
    }

    /** Whether [player], being light, is past hurting by [source]. */
    @JvmStatic
    fun isPastHurting(player: Player, source: DamageSource): Boolean =
        LightPulse.isLight(player) && !source.`is`(DamageTypeTags.BYPASSES_INVULNERABILITY)

    /** Rising faster than this off the ground is a jump, not a step up or down. */
    private const val RISES_FASTER_THAN = 0.1

    /** Farther than a step down, a stair or a slab: a fall. */
    private const val FALLS_FARTHER_THAN = 1.2

    /** How long whoever left a laser is not taken back by it, in ticks: long enough to jump clear and land. */
    private const val NOT_TAKEN_BACK_FOR = 30

    private const val HALF = 0.5
    private const val FROM_ITS_END = 0.01

    /** The skates': a pair lasts as far either way. */
    private const val BLOCKS_PER_POINT = 40
}
