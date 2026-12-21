package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailLine
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Squared
import co.voik.agesandtheart.locomotion.body.CarBodyOf
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level

/**
 * Which cars a client sees standing as blocks. A car's blocks reach a client apart from its line, and are drawn a little
 * after they arrive, so its body is drawn until they have stood a few ticks, and again the moment they are gone.
 */
object StandingSeen {
    /** How long a car's blocks must have stood before its body is no longer drawn, in ticks. */
    private const val HANDED_OVER_AFTER = 4L

    private data class Key(val dimension: ResourceKey<Level>, val lineId: Int)

    private val standingSince = mutableMapOf<Key, Long>()

    /** Whether the car on [line], built of [body], stands as blocks in [level] as this client sees it: at rest, square, and there. */
    fun isStanding(level: Level, line: RailLine, body: CarBody): Boolean {
        val time = LinesSeen.clock.time
        if (!line.isAtRest(time)) return false
        return Squared.of(line.poseAt(time), body)?.isStandingIn(level, body) == true
    }

    /** Whether the car on [line] has stood as blocks long enough for the world to draw them, so that its body need not be. */
    fun isHandedOver(level: Level, line: RailLine, body: CarBody): Boolean {
        val key = Key(level.dimension(), line.id)
        if (!isStanding(level, line, body)) {
            standingSince.remove(key)
            return false
        }
        val since = standingSince.getOrPut(key) { level.gameTime }
        return level.gameTime - since >= HANDED_OVER_AFTER
    }

    /** The line whose car this client sees standing as blocks about [position] in [level], if one does. */
    fun lineStandingAround(level: Level, position: BlockPos): RailLine? {
        val time = LinesSeen.clock.time
        return LinesSeen.linesIn(level).firstOrNull { line ->
            val body = CarBodyOf.line(level, line)
            val squared = Squared.of(line.poseAt(time), body)
            val isAbout = squared != null && squared.worldBoxOf(body.box).isInside(position)
            isAbout && isStanding(level, line, body)
        }
    }

    fun forget() = standingSince.clear()
}
