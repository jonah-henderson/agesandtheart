package co.voik.agesandtheart.age.phenomena

import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import java.util.concurrent.ConcurrentHashMap

/**
 * The ground each storm found, column by column, before its first crater moved it: what lets a storm's later craters
 * dig into its earlier ones rather than piling rim on rim (`MeteorCarving`).
 *
 * Kept while a storm's craters are still landing and forgotten a minute after its last; not saved, so a storm that
 * outlives a restart remembers only from then on.
 */
object StormFootprints {

    private class Footprint(var lastStruck: Long) {
        val grounds = HashMap<Long, Int>()
    }

    private val footprints = ConcurrentHashMap<Pair<ResourceKey<Level>, Long>, Footprint>()

    /** The grounds [storm] has found in [level], for a crater of it striking now — or null for a body of no storm. */
    fun of(level: ServerLevel, storm: Long): MutableMap<Long, Int>? {
        if (storm == NO_STORM) return null
        val footprint = footprints.computeIfAbsent(level.dimension() to storm) { Footprint(level.gameTime) }
        footprint.lastStruck = level.gameTime
        return footprint.grounds
    }

    /** Forgets every storm whose last crater landed long enough ago. */
    fun tick(server: MinecraftServer) {
        if (server.tickCount % TIDYING != 0) return
        footprints.entries.removeIf { (key, footprint) ->
            val level = server.getLevel(key.first) ?: return@removeIf true
            level.gameTime - footprint.lastStruck > FORGOTTEN_AFTER
        }
    }

    fun serverStopped() = footprints.clear()

    /** A column's key in a footprint: its x and z, as a block position's are packed. */
    fun columnOf(x: Int, z: Int): Long = BlockPos.asLong(x, 0, z)

    /** What a body that came from no storm carries, and so remembers nothing. */
    const val NO_STORM = 0L

    /** How long after its last crater a storm's footprint is kept, in ticks: a minute. */
    private const val FORGOTTEN_AFTER = 1200L
    private const val TIDYING = 200
}
