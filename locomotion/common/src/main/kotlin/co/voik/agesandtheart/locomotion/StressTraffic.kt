package co.voik.agesandtheart.locomotion

import net.minecraft.server.level.ServerLevel

/**
 * Cars kept running for `/locomotion stress`: each, once it is at rest and waits for nothing, pauses a little and is sent
 * on the way [isBackwards] says for it, to the next dock, as long as the run lasts.
 */
class StressTraffic(private val isBackwards: Map<Int, Boolean>) {
    private val sendsAt = HashMap<Int, Long>()

    fun tick(lines: RailLines, level: ServerLevel) {
        val now = level.gameTime
        for ((id, backwards) in isBackwards) {
            val line = lines[id] ?: continue
            if (!line.isAtRest(now.toDouble()) || line.waiting != null) continue
            val sendAt = sendsAt.getOrPut(id) { now + pauseFor(id, now) }
            if (now < sendAt) continue
            sendsAt.remove(id)
            lines.send(id, level, backwards)
        }
    }

    /** How long car [id] pauses at a dock arrived at by [now], in ticks: varied from car to car and stop to stop. */
    private fun pauseFor(id: Int, now: Long): Long = SHORTEST_PAUSE + Math.floorMod(id * PAUSE_SPREAD + now, PAUSE_RANGE)

    private companion object {
        const val SHORTEST_PAUSE = 20L
        const val PAUSE_RANGE = 40L
        const val PAUSE_SPREAD = 31L
    }
}
