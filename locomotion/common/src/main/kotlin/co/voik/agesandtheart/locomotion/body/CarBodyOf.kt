package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.RailLines
import co.voik.agesandtheart.locomotion.client.BodiesSeen
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level

/** The body a line's car is built of, on either side: as kept on a server, and as far as a client has been sent it. */
object CarBodyOf {
    fun line(level: Level, line: RailLine): CarBody = when (level) {
        is ServerLevel -> RailLines.of(level).bodyOf(line, level)
        else -> line.body?.let { BodiesSeen.bodyOfLine(level, line.id, it.id) } ?: CarBody.debug(line.mountings)
    }
}
