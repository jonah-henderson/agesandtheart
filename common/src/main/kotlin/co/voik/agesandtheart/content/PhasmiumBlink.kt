package co.voik.agesandtheart.content

import co.voik.agesandtheart.location
import co.voik.agesandtheart.platform.Services
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.server.MinecraftServer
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
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.ceil

/**
 * Phasmium boots blink the wearer a short way: aimed on a key with a ghost of the portal where it would open, which
 * opens on the key's release as another takes them in, puts them down and closes (Jonah). A blink ends a fall, and
 * costs the boots wear and the wearer hunger by the distance, twice over through a wall, with a short cooldown between.
 *
 * It stops short of the wall or floor looked at, unless that would barely move them: then they can only mean to go
 * through, and it goes on past as far as it would have in the open. So there is no mode to choose, and nothing is gone
 * through from across a room (Jonah). Never through what [STOPS_BLINKS] holds, phasmium first.
 *
 * The client finds the landing ([landing]) and asks for it; the server checks it again ([blink]) rather than trust it.
 * The portal, the ghost and what a wearer and those near them see are the client's (`client/BlinkAiming`,
 * `client/BlinkPortals`, `client/BlinkMotes`, `client/BlinkView`).
 */
object PhasmiumBlink {

    val STOPS_BLINKS: TagKey<Block> = TagKey.create(Registries.BLOCK, "stops_blinks".location())

    /** The key a blink is aimed on, by the name its binding goes under. */
    const val AIM_KEY = "key.agesandtheart.blink"

    /** How far a blink reaches from the eye, walls passed through included. */
    const val REACH = 12.0

    /** How long a portal takes to open. */
    const val OPENS_FOR_TICKS = 3

    /**
     * How long after the portal in the portal out begins to open, and whoever blinked goes through as it does. They are
     * ahead of both portals, which are for show: a blink should feel instant to whoever makes it (Jonah).
     */
    const val EXIT_FOLLOWS_BY_TICKS = 2

    /** Where a blink lands, how far it is from the eye it left, and whether it passed through anything solid. */
    data class Landing(val feet: Vec3, val distance: Double, val throughWalls: Boolean)

    fun wornBy(entity: Entity): Boolean =
        entity is LivingEntity && entity.getItemBySlot(EquipmentSlot.FEET).item === AgeContent.PHASMIUM_BOOTS

    /** Whether [player] may aim a blink at all now: wearing the boots, on their feet, and not waiting on a cooldown. */
    fun canBlink(player: Player): Boolean {
        val boots = player.getItemBySlot(EquipmentSlot.FEET)
        return wornBy(player) && !isOccupied(player) && !player.cooldowns.isOnCooldown(boots)
    }

    private fun isOccupied(player: Player): Boolean = player.isPassenger || player.isSleeping || player.isSpectator

    /**
     * Where [player] would land blinking along their look: as far as [REACH], or short of the first wall or floor in
     * the way. Where stopping short would [BARELY_MOVES] them it starts again past that, and goes on as far as it
     * would have. Null where there is nowhere to stand.
     */
    fun landing(player: Player): Landing? {
        val level = player.level()
        val eye = player.eyePosition
        val look = player.lookAngle
        val farthest = eye.add(look.scale(REACH))
        val hit = firstStruck(player, eye, farthest)
        val short = standingAt(player, hit, look)
        val feet = (if (isToGoThrough(player, hit, short)) past(player, hit.location, look) else short) ?: return null
        val arrivingEye = eyeAt(player, feet)
        val passage = passageBetween(level, eye, arrivingEye)
        if (passage.isStopped) return null
        return Landing(feet, eye.distanceTo(arrivingEye), passage.throughWalls)
    }

    /** Portals beginning to open, and the blink that goes through them. */
    private class Opening(
        val level: ServerLevel,
        val feet: Vec3,
        val distance: Double,
        val throughWalls: Boolean,
        val goesThroughAt: Int,
    )

    private val openings = mutableMapOf<UUID, Opening>()

    /**
     * Opens portals for [player], on them and over [feet], if the server agrees they may blink there: wearing the
     * boots, in reach, with room to stand and nothing that stops a blink in the way. They go through as the second
     * begins to open ([tick]).
     */
    fun blink(player: ServerPlayer, feet: Vec3) {
        if (!canBlink(player) || player.uuid in openings) return
        val level = player.level()
        val eye = player.eyePosition
        val arrivingEye = eyeAt(player, feet)
        val distance = eye.distanceTo(arrivingEye)
        val isInReach = distance <= REACH + MOVED_SINCE_AIMING
        val isLoaded = level.isLoaded(BlockPos.containing(feet))
        if (!isInReach || !isLoaded || !hasRoomAt(player, feet)) return
        val passage = passageBetween(level, eye, arrivingEye)
        if (passage.isStopped) return

        val goesThroughAt = level.server.tickCount + EXIT_FOLLOWS_BY_TICKS
        openings[player.uuid] = Opening(level, feet, distance, passage.throughWalls, goesThroughAt)
        player.resetFallDistance()
        sound(level, player.position())
        val opened = BlinkPortalOpened(player.id, player.position(), feet, player.yRot)
        level.players()
            .filter { it.distanceToSqr(feet) < PORTAL_SEEN_FROM * PORTAL_SEEN_FROM }
            .forEach { Services.NETWORK.sendToPlayer(it, opened) }
    }

    /** The end of a server tick: whoever's portal out begins to open goes through. */
    fun tick(server: MinecraftServer) {
        for ((id, opening) in openings.toList()) {
            val player = server.playerList.getPlayer(id)
            val mayStillGo = player != null && player.isAlive && wornBy(player) && !isOccupied(player) &&
                player.level() === opening.level
            if (!mayStillGo) {
                openings.remove(id)
                continue
            }
            // A blink ends a fall from the moment it is asked for, not from when they go through.
            player.resetFallDistance()
            if (server.tickCount < opening.goesThroughAt) continue
            openings.remove(id)
            goThrough(player, opening)
        }
    }

    fun serverStopped() = openings.clear()

    /** Puts [player] down where [opening] leads, then wears the boots, tires the wearer and starts the cooldown. */
    private fun goThrough(player: ServerPlayer, opening: Opening) {
        val feet = opening.feet
        // Something may have been put there since.
        if (!hasRoomAt(player, feet)) return
        player.teleportTo(opening.level, feet.x, feet.y, feet.z, Relative.ROTATION, 0f, 0f, false)
        player.resetFallDistance()
        sound(opening.level, feet)

        val boots = player.getItemBySlot(EquipmentSlot.FEET)
        val throughWalls = if (opening.throughWalls) THROUGH_A_WALL else 1
        player.cooldowns.addCooldown(boots, COOLDOWN_TICKS)
        player.causeFoodExhaustion((opening.distance * HUNGER_PER_BLOCK * throughWalls).toFloat())
        boots.hurtAndBreak(wearFor(opening.distance) * throughWalls, player, EquipmentSlot.FEET)
    }

    /** What a blink of [distance] blocks wears the boots, before a wall doubles it: a point for every few blocks. */
    fun wearFor(distance: Double): Int = ceil(distance / BLOCKS_PER_POINT).toInt().coerceAtLeast(1)

    private fun sound(level: ServerLevel, at: Vec3) =
        level.playSound(null, at.x, at.y, at.z, SoundEvents.CHORUS_FRUIT_TELEPORT, SoundSource.PLAYERS, 1f, 1f)

    private fun firstStruck(player: Player, from: Vec3, to: Vec3): BlockHitResult =
        player.level().clip(ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))

    /** Where [player] stands for a look along [look] that ended at [hit]: short of what it struck, or in the open. */
    private fun standingAt(player: Player, hit: BlockHitResult, look: Vec3): Vec3? =
        if (hit.type == HitResult.Type.MISS) {
            standingNear(player, hit.location, face = null)
        } else {
            standingNear(player, hit.location.subtract(look.scale(OFF_THE_SURFACE)), hit.direction)
        }

    /** Whether what [player] struck at [hit] is to be gone through, stopping [short] of it being hardly a blink. */
    private fun isToGoThrough(player: Player, hit: BlockHitResult, short: Vec3?): Boolean {
        if (hit.type == HitResult.Type.MISS) return false
        // In the air, the ground below is somewhere to land however near it is: a blink is how a fall is ended.
        val isToLand = !player.onGround() && hit.direction == Direction.UP
        val movesBy = short?.distanceTo(player.position()) ?: player.eyePosition.distanceTo(hit.location)
        return movesBy < BARELY_MOVES && !isToLand
    }

    /**
     * Where [player] lands past a wall struck at [struck]: from the first place along [look] they can stand, on to the
     * end of [REACH] from the eye or short of whatever is struck next. Null where something that stops a blink comes
     * first or no open space does.
     */
    private fun past(player: Player, struck: Vec3, look: Vec3): Vec3? {
        val level = player.level()
        val eye = player.eyePosition
        var along = struck.add(look.scale(STEP))
        while (eye.distanceTo(along) <= REACH) {
            val pos = BlockPos.containing(along)
            val state = level.getBlockState(pos)
            if (state.`is`(STOPS_BLINKS)) return null
            val isOpenHere = state.getCollisionShape(level, pos).isEmpty
            val first = if (isOpenHere) standingNear(player, along, face = null) else null
            if (first != null) {
                val onward = standingAt(player, firstStruck(player, along, eye.add(look.scale(REACH))), look)
                return listOfNotNull(first, onward).maxBy { eye.distanceToSqr(it) }
            }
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

    /** How finely a blink's line is walked, in blocks. */
    private const val STEP = 0.1

    /** A blink that would move its wearer less than this by stopping short goes through instead, in blocks. */
    private const val BARELY_MOVES = 2.0

    /** How far short of a surface struck a blink aims, so its landing starts in the open. */
    private const val OFF_THE_SURFACE = 0.05

    /** How far below where it was aimed a blink settles onto a floor; past that it arrives in the air and falls. */
    private const val ONTO_A_FLOOR = 1.5

    /** How far above where it was aimed a blink lifts onto a ledge. */
    private const val ONTO_A_LEDGE = 1.2

    /** What the server allows for the player moving between aiming and the request arriving. */
    private const val MOVED_SINCE_AIMING = 1.5

    /** How near a portal somebody must be to be shown it. */
    private const val PORTAL_SEEN_FROM = 64.0

    private const val COOLDOWN_TICKS = 10
    private const val BLOCKS_PER_POINT = 4.0

    /** A sprint's, twice over: 0.1 a block is what vanilla charges a sprint. */
    private const val HUNGER_PER_BLOCK = 0.2

    /** How many times as much a blink through a wall costs. */
    private const val THROUGH_A_WALL = 2
}
