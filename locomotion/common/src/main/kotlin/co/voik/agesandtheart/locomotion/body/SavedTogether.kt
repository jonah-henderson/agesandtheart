package co.voik.agesandtheart.locomotion.body

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos

/**
 * Saves the chunks a car was set down in or taken up from, and the cushions there, along with what is saved of the cars. The game saves the two
 * minutes apart, and stopped by a crash between them it would come back with a car missing, or there twice.
 */
class SavedTogether {
    private val chunksChanged = mutableSetOf<Long>()
    private var savedAt: Long? = null

    /** A car was set down as the blocks at [positions], or taken up from there. */
    fun carChanged(positions: Iterable<BlockPos>) {
        positions.mapTo(chunksChanged, ChunkPos::pack)
    }

    /** Saves what has changed in [level], at most once every [SAVED_EVERY] ticks. */
    fun tick(level: ServerLevel) {
        val hasJustSaved = savedAt?.let { level.gameTime - it in 0..<SAVED_EVERY } == true
        if (chunksChanged.isEmpty() || hasJustSaved || level.noSave()) return
        val chunkMap = level.chunkSource.chunkMap
        val holders = chunksChanged.mapNotNull(chunkMap::getUpdatingChunkIfPresent)
        if (!holders.all { it.isReadyForSaving }) return
        holders.mapNotNull { it.latestChunk }.forEach(chunkMap::save)
        chunksChanged.filter(level::areEntitiesLoaded).forEach { level.entityManager.storeChunkSections(it) {} }
        level.dataStorage.scheduleSave()
        chunksChanged.clear()
        savedAt = level.gameTime
    }

    private companion object {
        const val SAVED_EVERY = 20L
    }
}
