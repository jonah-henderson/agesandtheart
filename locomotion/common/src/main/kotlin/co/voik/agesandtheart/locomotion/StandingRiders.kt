package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.CarFrame
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.UUIDUtil
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.UUID

/** Where [rider] stands in the car on line [lineId]: [place], from the middle of its floor. */
data class StandingRider(val rider: UUID, val lineId: Int, val place: Vec3) {
    companion object {
        val CODEC: Codec<StandingRider> = RecordCodecBuilder.create { instance ->
            instance.group(
                UUIDUtil.CODEC.fieldOf("rider").forGetter(StandingRider::rider),
                Codec.INT.fieldOf("line").forGetter(StandingRider::lineId),
                Vec3.CODEC.fieldOf("place").forGetter(StandingRider::place),
            ).apply(instance, ::StandingRider)
        }
    }
}

/**
 * Who stands in each car of a level, so that whoever logs out there is back in the car when they log in again, wherever it
 * has got to, rather than where it was. Those who sit are [RailLine.seated].
 */
class StandingRiders private constructor(saved: List<StandingRider>) : SavedData() {
    private val byRider: MutableMap<UUID, StandingRider> = saved.associateByTo(HashMap(), StandingRider::rider)

    /** Who has logged out of a car and is not yet back in it: everyone, as a level opens. */
    private val away: MutableSet<UUID> = byRider.keys.toMutableSet()

    private val returns = HashMap<UUID, Return>()

    /** Someone logged in again being put back in their car, to stand at [place]. */
    private class Return(val place: Vec3) {
        var ticks = 0
        var timesPut = 0

        /** Where they were last put in the world, which they leave only once their own game carries or walks them. */
        var putAt: Vec3? = null

        /** For how many ticks together their own game has kept them in the car. */
        var carriedFor = 0
    }

    /** Once the cars of [lines] have moved: whoever is back is put in their car, and where everyone else stands is noted. */
    fun tick(lines: RailLines, level: ServerLevel) {
        for (stood in byRider.values.toList()) {
            val player = level.server.playerList.getPlayer(stood.rider)
            val isElsewhere = player != null && player.level() !== level
            when {
                player == null -> {
                    away += stood.rider
                    returns -= stood.rider
                }
                isElsewhere -> forget(stood.rider)
                stood.rider in away -> if (isBack(player, stood, lines, level)) forget(stood.rider)
            }
        }
        for (player in level.players()) if (player.uuid !in away) note(player, lines, level)
    }

    private fun note(player: ServerPlayer, lines: RailLines, level: ServerLevel) {
        val now = if (mayStandInACar(player)) standingIn(player, lines, level) else null
        CarFrame.noteStanding(player, now?.let { lines.carOn(it.lineId) })
        if (now == null) {
            forget(player.uuid)
            return
        }
        if (byRider.put(player.uuid, now) != now) setDirty()
    }

    private fun forget(rider: UUID) {
        away -= rider
        returns -= rider
        if (byRider.remove(rider) != null) setDirty()
    }

    private fun mayStandInACar(player: ServerPlayer): Boolean =
        player.isAlive && !player.isPassenger && !player.isSpectator && !player.abilities.flying

    private fun standingIn(player: ServerPlayer, lines: RailLines, level: ServerLevel): StandingRider? =
        lines.all.firstNotNullOfOrNull { line ->
            placeIn(line, lines.bodyOf(line, level), player, level)?.let { StandingRider(player.uuid, line.id, it) }
        }

    /**
     * Where [player] stands in the car on [line], built of [body], or null where they are not in it or on its roof. Where they
     * are is heard late from their own game, which has the car where it was a round trip ago; so it is looked for there first,
     * and then a few ticks to either side.
     */
    private fun placeIn(line: RailLine, body: CarBody, player: ServerPlayer, level: ServerLevel): Vec3? {
        val now = level.gameTime.toDouble()
        val room = body.bounds.expandTowards(0.0, ON_ITS_ROOF, 0.0)
        fun placeAt(time: Double) = line.poseAt(time).fromFloorOf(player.position()).takeIf(room::contains)
        if (line.isAtRest(now)) return placeAt(now)
        if (line.poseAt(now).placeFromFloor().distanceToSqr(player.position()) > LOOKED_FOR_WITHIN * LOOKED_FOR_WITHIN) return null
        val heardFrom = now - player.connection.latency() / MILLISECONDS_A_TICK
        return TICKS_TRIED.firstNotNullOfOrNull { placeAt(heardFrom + it) }
    }

    /**
     * Keeps [player] where they stood in their car until their own game has loaded and carries them with it, and says whether
     * it does: put where the car is each tick while it loads, and again whenever it leaves them behind after.
     */
    private fun isBack(player: ServerPlayer, stood: StandingRider, lines: RailLines, level: ServerLevel): Boolean {
        val line = lines[stood.lineId] ?: return true
        if (!mayStandInACar(player)) return true
        val body = lines.bodyOf(line, level)
        val back = returns.getOrPut(player.uuid) { Return(placeToStand(body, stood.place)) }
        back.ticks++
        if (back.ticks > GIVEN_UP_AFTER) return true
        player.resetFallDistance()
        val hasLoaded = player.connection.hasClientLoaded()
        val hasMoved = back.putAt?.let { player.position().distanceToSqr(it) > MOVED * MOVED } == true
        if (hasLoaded && hasMoved && line.isAtRest(level.gameTime.toDouble())) return true
        val isInTheCar = back.putAt != null && placeIn(line, body, player, level) != null
        if (!hasLoaded || !isInTheCar) {
            put(player, back, line, hasLoaded, level)
            return false
        }
        if (hasMoved) back.carriedFor++
        return back.carriedFor >= CARRIED_FOR_LONG_ENOUGH
    }

    /** Puts [player] at their place in the car on [line]; where it left them behind before, a little ahead of it or behind, as their game may have it. */
    private fun put(player: ServerPlayer, back: Return, line: RailLine, hasLoaded: Boolean, level: ServerLevel) {
        val aheadBy = if (hasLoaded) TICKS_TRIED[back.timesPut++ % TICKS_TRIED.size] else 0.0
        val at = line.poseAt(level.gameTime + aheadBy).placeFromFloor(back.place)
        player.teleportTo(at.x, at.y, at.z)
        player.deltaMovement = Vec3.ZERO
        back.putAt = at
        back.carriedFor = 0
    }

    companion object {
        private const val ON_ITS_ROOF = 0.1
        private const val MILLISECONDS_A_TICK = 50.0

        /** How far from a moving car's floor a rider may be and be looked for in it, in blocks: past any car's length. */
        private const val LOOKED_FOR_WITHIN = 128.0

        /** How many ticks either side of when a rider was heard from their car is tried at, nearest first. */
        private val TICKS_TRIED = listOf(0.0, 1.0, -1.0, 2.0, -2.0, 3.0, -3.0, 4.0, -4.0)

        /** How far from where they were put a rider must be to have moved, in blocks. */
        private const val MOVED = 0.01

        /** How long a rider's own game must keep them in their car for them to be back in it, in ticks, and how long that is waited for. */
        private const val CARRIED_FOR_LONG_ENOUGH = 20
        private const val GIVEN_UP_AFTER = 1200

        private const val HALF_A_PLAYER = 0.3
        private const val A_PLAYERS_HEIGHT = 1.8
        private const val HALF_A_BLOCK = 0.5

        /**
         * The nearest place to [place] in a car built of [body] that a player can stand, from the middle of its floor: on
         * something there, or else over the middle of any of its cells. [place] itself where there is none.
         */
        fun placeToStand(body: CarBody, place: Vec3): Vec3 {
            val x = place.x.coerceIn(body.bounds.minX, body.bounds.maxX)
            val z = place.z.coerceIn(body.bounds.minZ, body.bounds.maxZ)
            val overItsCells = body.blocks.keys.map { cell -> body.fromFloor(cell) }.distinctBy { it.x to it.z }
                .map { it.x + HALF_A_BLOCK to it.z + HALF_A_BLOCK }
            return nearestStanding(body, listOf(x to z), place) ?: nearestStanding(body, overItsCells, place) ?: place
        }

        private fun nearestStanding(body: CarBody, columns: List<Pair<Double, Double>>, place: Vec3): Vec3? =
            columns.flatMap { (x, z) -> standingAt(body, x, z) }.minByOrNull(place::distanceToSqr)

        /** Every height a player can stand at over ([x], [z]) in [body]: on top of a block of it, with room for them. */
        private fun standingAt(body: CarBody, x: Double, z: Double): List<Vec3> {
            val column = AABB(x - HALF_A_PLAYER, body.bounds.minY, z - HALF_A_PLAYER, x + HALF_A_PLAYER, body.bounds.maxY + A_PLAYERS_HEIGHT, z + HALF_A_PLAYER)
            val met = body.solidBoxes.filter(column::intersects)
            fun hasRoom(feetY: Double): Boolean {
                val standing = AABB(column.minX, feetY, column.minZ, column.maxX, feetY + A_PLAYERS_HEIGHT, column.maxZ)
                return met.none(standing::intersects)
            }
            return met.map { it.maxY }.distinct().filter(::hasRoom).map { Vec3(x, it, z) }
        }

        private val CODEC: Codec<StandingRiders> =
            StandingRider.CODEC.listOf().fieldOf("riders").codec().xmap(::StandingRiders) { it.byRider.values.toList() }

        private val TYPE: SavedDataType<StandingRiders> =
            SavedDataType(Locomotion.id("standing_riders"), { StandingRiders(emptyList()) }, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): StandingRiders = level.dataStorage.computeIfAbsent(TYPE)
    }
}
