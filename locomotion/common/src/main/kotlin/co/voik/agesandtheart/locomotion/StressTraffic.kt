package co.voik.agesandtheart.locomotion

import net.minecraft.server.level.ServerLevel

/**
 * Cars kept running for `/locomotion stress`: each of [ids], once it is at rest and waits for nothing, pauses a little and
 * is sent on by [sendOn], given how many times it has been sent before, as long as the run lasts.
 */
class StressTraffic(private val ids: Collection<Int>, private val sendOn: (RailLines, ServerLevel, Int, Int) -> Unit) {
    private val sendsAt = HashMap<Int, Long>()
    private val timesSent = HashMap<Int, Int>()

    fun tick(lines: RailLines, level: ServerLevel) {
        val now = level.gameTime
        for (id in ids) {
            val line = lines[id] ?: continue
            if (!line.isAtRest(now.toDouble()) || line.waiting != null) continue
            val sendAt = sendsAt.getOrPut(id) { now + pauseFor(id, now) }
            if (now < sendAt) continue
            sendsAt.remove(id)
            val sent = timesSent.merge(id, 1, Int::plus) ?: 1
            sendOn(lines, level, id, sent)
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
