package co.voik.agesandtheart.content

import co.voik.agesandtheart.location
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.TagKey
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Relative
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil

/**
 * Phasmium boots blink the wearer a short way: aimed on a key with a preview, and there on its release (Jonah). Short
 * of the wall looked at, or past it to the first open space beyond; never through what [STOPS_BLINKS] holds, phasmium
 * first. A blink ends a fall, and costs the boots wear and the wearer hunger by the distance, twice over through a
 * wall, with a short cooldown between.
 *
 * The client finds the landing ([landing]) and asks for it; the server checks it again ([blink]) rather than trust it.
 */
object PhasmiumBlink {

    val STOPS_BLINKS: TagKey<Block> = TagKey.create(Registries.BLOCK, "stops_blinks".location())

    /** How far a blink reaches from the eye, walls passed through included. */
    const val REACH = 12.0

    /** Where a blink lands, how far it is from the eye it left, and whether it passed through anything solid. */
    data class Landing(val feet: Vec3, val distance: Double, val throughWalls: Boolean)

    fun wornBy(entity: Entity): Boolean =
        entity is LivingEntity && entity.getItemBySlot(EquipmentSlot.FEET).item === AgeContent.PHASMIUM_BOOTS

    /** Whether [player] may aim a blink at all now: wearing the boots, on their feet, and not waiting on a cooldown. */
    fun canBlink(player: Player): Boolean {
        val boots = player.getItemBySlot(EquipmentSlot.FEET)
        val isOccupied = player.isPassenger || player.isSleeping || player.isSpectator
        return wornBy(player) && !isOccupied && !player.cooldowns.isOnCooldown(boots)
    }

    /**
     * Where [player] would land blinking along their look, short of the first wall in the way or, [beyond] it, at the
     * first open space past it within [REACH]; null where there is nowhere to stand.
     */
    fun landing(player: Player, beyond: Boolean): Landing? {
        val level = player.level()
        val eye = player.eyePosition
        val look = player.lookAngle
        val farthest = eye.add(look.scale(REACH))
        val hit = level.clip(ClipContext(eye, farthest, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
        val feet = when {
            hit.type == HitResult.Type.MISS -> standingNear(player, farthest, face = null)
            !beyond -> standingNear(player, hit.location.subtract(look.scale(OFF_THE_SURFACE)), hit.direction)
            else -> firstOpenSpacePast(player, hit.location, look)
        } ?: return null
        val arrivingEye = eyeAt(player, feet)
        val passage = passageBetween(level, eye, arrivingEye)
        if (passage.isStopped) return null
        return Landing(feet, eye.distanceTo(arrivingEye), passage.throughWalls)
    }

    /**
     * Blinks [player] to [feet] if the server agrees they may: wearing the boots, in reach, with room to stand and
     * nothing that stops a blink in the way. Then wears the boots, tires the wearer and starts the cooldown.
     */
    fun blink(player: ServerPlayer, feet: Vec3) {
        if (!canBlink(player)) return
        val level = player.level()
        val eye = player.eyePosition
        val arrivingEye = eyeAt(player, feet)
        val distance = eye.distanceTo(arrivingEye)
        val isInReach = distance <= REACH + MOVED_SINCE_AIMING
        val isLoaded = level.isLoaded(BlockPos.containing(feet))
        if (!isInReach || !isLoaded || !hasRoomAt(player, feet)) return
        val passage = passageBetween(level, eye, arrivingEye)
        if (passage.isStopped) return

        val leaving = player.position()
        player.teleportTo(level, feet.x, feet.y, feet.z, Relative.ROTATION, 0f, 0f, false)
        player.resetFallDistance()
        signs(level, leaving, player)
        signs(level, feet, player)

        val boots = player.getItemBySlot(EquipmentSlot.FEET)
        val throughWalls = if (passage.throughWalls) THROUGH_A_WALL else 1
        player.cooldowns.addCooldown(boots, COOLDOWN_TICKS)
        player.causeFoodExhaustion((distance * HUNGER_PER_BLOCK * throughWalls).toFloat())
        boots.hurtAndBreak(wearFor(distance) * throughWalls, player, EquipmentSlot.FEET)
    }

    /** What a blink of [distance] blocks wears the boots, before a wall doubles it: a point for every few blocks. */
    fun wearFor(distance: Double): Int = ceil(distance / BLOCKS_PER_POINT).toInt().coerceAtLeast(1)

    private fun signs(level: ServerLevel, at: Vec3, player: ServerPlayer) {
        level.playSound(null, at.x, at.y, at.z, SoundEvents.CHORUS_FRUIT_TELEPORT, SoundSource.PLAYERS, 1f, 1f)
        level.sendParticles(
            DustParticleOptions(PHASMIUM_BLUE, PARTICLE_SIZE),
            at.x, at.y + player.bbHeight / 2, at.z,
            SIGN_PARTICLES,
            player.bbWidth / 2.0, player.bbHeight / 2.0, player.bbWidth / 2.0,
            0.0,
        )
    }

    /**
     * The first place past a wall struck at [struck], along [look], where [player] can stand, within [REACH] of the
     * eye; null where something that stops a blink comes first or no open space does.
     */
    private fun firstOpenSpacePast(player: Player, struck: Vec3, look: Vec3): Vec3? {
        val level = player.level()
        val eye = player.eyePosition
        var along = struck.add(look.scale(STEP))
        while (eye.distanceTo(along) <= REACH) {
            val pos = BlockPos.containing(along)
            val state = level.getBlockState(pos)
            if (state.`is`(STOPS_BLINKS)) return null
            val isOpenHere = state.getCollisionShape(level, pos).isEmpty
            if (isOpenHere) standingNear(player, along, face = null)?.let { return it }
            along = along.add(look.scale(STEP))
        }
        return null
    }

    /**
     * Where [player]'s feet go for a blink aimed at [aimed], against a block's [face] where it struck one: on top of a
     * floor looked down at, backed off a wall looked at, then settled onto a floor a little below or lifted onto a
     * ledge a little above. Null where they fit nowhere near.
     */
    private fun standingNear(player: Player, aimed: Vec3, face: Direction?): Vec3? {
        val start = when (face) {
            Direction.UP -> aimed
            null -> aimed.subtract(0.0, player.bbHeight / 2.0, 0.0)
            else -> aimed.add(face.unitVec3.scale(player.bbWidth / 2.0)).subtract(0.0, player.bbHeight / 2.0, 0.0)
        }
        if (hasRoomAt(player, start)) return settledOntoAFloor(player, start)
        val lifted = generateSequence(STEP) { it + STEP }.takeWhile { it <= ONTO_A_LEDGE }
            .map { start.add(0.0, it, 0.0) }
            .firstOrNull { hasRoomAt(player, it) }
        return lifted
    }

    /** [feet] lowered onto a floor within [ONTO_A_FLOOR] below, or left in the air where there is none. */
    private fun settledOntoAFloor(player: Player, feet: Vec3): Vec3 {
        var lowered = feet
        while (feet.y - lowered.y < ONTO_A_FLOOR) {
            val next = lowered.subtract(0.0, STEP, 0.0)
            if (!hasRoomAt(player, next)) return lowered
            lowered = next
        }
        return feet
    }

    private fun hasRoomAt(player: Player, feet: Vec3): Boolean {
        val halfWidth = player.bbWidth / 2.0
        val box = AABB(
            feet.x - halfWidth, feet.y, feet.z - halfWidth,
            feet.x + halfWidth, feet.y + player.bbHeight, feet.z + halfWidth,
        )
        return player.level().noCollision(player, box)
    }

    private fun eyeAt(player: Player, feet: Vec3): Vec3 = feet.add(0.0, player.eyeHeight.toDouble(), 0.0)

    /** What lies on the line from [from] to [to]: whether anything solid does, and whether a blink is stopped. */
    private data class Passage(val throughWalls: Boolean, val isStopped: Boolean)

    private fun passageBetween(level: Level, from: Vec3, to: Vec3): Passage {
        val length = from.distanceTo(to)
        val steps = ceil(length / STEP).toInt().coerceAtLeast(1)
        var throughWalls = false
        for (step in 0..steps) {
            val point = from.lerp(to, step.toDouble() / steps)
            val pos = BlockPos.containing(point)
            val state = level.getBlockState(pos)
            if (state.`is`(STOPS_BLINKS)) return Passage(throughWalls, isStopped = true)
            if (!state.getCollisionShape(level, pos).isEmpty) throughWalls = true
        }
        return Passage(throughWalls, isStopped = false)
    }

    /** The colour phasmium's signs are drawn in. */
    const val PHASMIUM_BLUE = 0x5A8CFF

    const val PARTICLE_SIZE = 1.0f

    /** How finely a blink's line is walked, in blocks. */
    private const val STEP = 0.1

    /** How far short of a surface struck a blink aims, so its landing starts in the open. */
    private const val OFF_THE_SURFACE = 0.05

    /** How far below where it was aimed a blink settles onto a floor; past that it arrives in the air and falls. */
    private const val ONTO_A_FLOOR = 1.5

    /** How far above where it was aimed a blink lifts onto a ledge. */
    private const val ONTO_A_LEDGE = 1.2

    /** What the server allows for the player moving between aiming and the request arriving. */
    private const val MOVED_SINCE_AIMING = 1.5

    private const val COOLDOWN_TICKS = 10
    private const val BLOCKS_PER_POINT = 4.0

    /** A sprint's, twice over: 0.1 a block is what vanilla charges a sprint. */
    private const val HUNGER_PER_BLOCK = 0.2

    /** How many times as much a blink through a wall costs. */
    private const val THROUGH_A_WALL = 2

    private const val SIGN_PARTICLES = 24
}
