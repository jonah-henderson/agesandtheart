package co.voik.agesandtheart.locomotion

import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The blocks of the car each player last detected at each dock, on the server and on the player's client alike, so that a
 * bogey goes where the ghost that player sees stands.
 */
object DetectedCars {
    private data class Key(val isOnTheClient: Boolean, val player: UUID, val dimension: ResourceKey<Level>, val dock: BlockPos)

    /** Read and written by the client's thread and the server's, which are in one game in singleplayer. */
    private val blocks = ConcurrentHashMap<Key, Set<BlockPos>>()

    private fun keyOf(player: Player, dock: BlockPos) = Key(player.level().isClientSide, player.uuid, player.level().dimension(), dock.immutable())

    fun at(player: Player, dock: BlockPos): Set<BlockPos> = blocks[keyOf(player, dock)].orEmpty()

    /** Keeps [detected] as the car at [dock], or none where it is empty. */
    fun keep(player: Player, dock: BlockPos, detected: Set<BlockPos>) {
        val key = keyOf(player, dock)
        if (detected.isEmpty()) blocks.remove(key) else blocks[key] = detected
    }

    fun forget(onTheClient: Boolean) {
        blocks.keys.removeIf { it.isOnTheClient == onTheClient }
    }
}
