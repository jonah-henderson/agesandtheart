package co.voik.agesandtheart.optics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel

/**
 * The shortest way by light from one place to a station, over whatever is lit, loaded or not ([LitWays.remembered]):
 * every turn [LightPulse] could take, so what is found here can be ridden. A dispersion lens leads nowhere.
 */
object LightRoutes {
    /** Having come into [cell] going [travelling]. */
    private data class Step(val cell: BlockPos, val travelling: Direction)

    /** Past this many steps nothing further is looked for. */
    private const val MOST_STEPS = 200_000

    /** The lower half of every station light leads to from the one at [station]. */
    fun stationsReachedFrom(level: ServerLevel, station: BlockPos): Set<BlockPos> =
        stationsAlong(LitWays.remembered(level), station)

    /** The lower half of every station on the same network as the one at [station], whether light leads there now or not. */
    fun stationsJoinedTo(level: ServerLevel, station: BlockPos): Set<BlockPos> = stationsAlong(LitWays.laidOut(level), station)

    private fun stationsAlong(ways: LitWays, station: BlockPos): Set<BlockPos> {
        val reached = mutableSetOf<BlockPos>()
        follow(ways, station, ways.outOf(station)) { cell ->
            LightStationBlock.footAt(ways.blocks, cell)?.let { reached += it }
            false
        }
        return reached - station
    }

    /** The way from the station at [station] to the one at [to], or null where no light leads there. */
    fun between(level: ServerLevel, station: BlockPos, to: BlockPos): List<Direction>? {
        val ways = LitWays.remembered(level)
        return follow(ways, station, ways.outOf(station)) { LightStationBlock.footAt(ways.blocks, it) == to }
    }

    /** The way to the station at [to] for whoever is already in [cell] going [travelling], who may turn back. */
    fun from(level: ServerLevel, cell: BlockPos, travelling: Direction, to: BlockPos): List<Direction>? {
        val ways = LitWays.remembered(level)
        val back = listOf(travelling.opposite).filter { ways.isLit(cell, it) }
        return follow(ways, cell, ways.onwardFrom(cell, travelling) + back) { LightStationBlock.footAt(ways.blocks, it) == to }
    }

    /** Every way from [start] by [first] and on, the nearest first, until one comes into a block that [isThere]. */
    private fun follow(ways: LitWays, start: BlockPos, first: List<Direction>, isThere: (BlockPos) -> Boolean): List<Direction>? {
        val cameBy = HashMap<Step, Step?>()
        val waiting = ArrayDeque<Step>()
        fun goOn(from: Step?, at: BlockPos, toward: Direction) {
            val step = Step(at.relative(toward), toward)
            if (step in cameBy) return
            cameBy[step] = from
            waiting += step
        }
        for (toward in first) goOn(null, start, toward)
        while (waiting.isNotEmpty() && cameBy.size < MOST_STEPS) {
            val step = waiting.removeFirst()
            if (isThere(step.cell)) return generateSequence(step) { cameBy[it] }.map { it.travelling }.toList().asReversed()
            for (toward in ways.onwardFrom(step.cell, step.travelling)) goOn(step, step.cell, toward)
        }
        return null
    }
}
