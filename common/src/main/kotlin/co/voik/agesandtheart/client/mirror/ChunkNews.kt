package co.voik.agesandtheart.client.mirror

import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import net.minecraft.client.multiplayer.ClientChunkCache
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState

/** Which chunks have come and gone, and which sections emptied and filled: what a level renderer has to be told to draw any ground. */
internal class ChunkNews {
    val arrivedChunks = LongOpenHashSet()
    private val goneChunks = LongOpenHashSet()
    val emptiedSections = LongOpenHashSet()
    private val filledSections = LongOpenHashSet()

    /** Takes in [later] news on top of this, the later word standing wherever the two disagree. */
    fun hear(later: ChunkLoadingRenderState) {
        goneChunks.removeAll(later.addedLoadedChunks)
        arrivedChunks.addAll(later.addedLoadedChunks)
        arrivedChunks.removeAll(later.removedLoadedChunks)
        goneChunks.addAll(later.removedLoadedChunks)
        filledSections.removeAll(later.addedEmptySections)
        emptiedSections.addAll(later.addedEmptySections)
        emptiedSections.removeAll(later.removedEmptySections)
        filledSections.addAll(later.removedEmptySections)
    }

    /** Leaves this news with [cache], for the next extraction to take. */
    fun tell(cache: ClientChunkCache) {
        cache.addedLoadedChunks().addAll(arrivedChunks)
        cache.removedLoadedChunks().addAll(goneChunks)
        cache.addedEmptySections().addAll(emptiedSections)
        cache.removedEmptySections().addAll(filledSections)
    }

    fun putBackInto(state: ChunkLoadingRenderState) {
        state.addedLoadedChunks.addAll(arrivedChunks)
        state.removedLoadedChunks.addAll(goneChunks)
        state.addedEmptySections.addAll(emptiedSections)
        state.removedEmptySections.addAll(filledSections)
    }

    fun clear() = listOf(arrivedChunks, goneChunks, emptiedSections, filledSections).forEach(LongOpenHashSet::clear)
}
