package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component

/**
 * The companion's development instruments, added to `/locomotion` only in a development run: `plans`, what planning cars'
 * ways has cost, and `stress`, parallel lines of track filled with cars kept running.
 */
object LocomotionInstruments {
    fun addTo(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(plansSubcommand()).then(stressSubcommand())
    }

    /** `plans`, what planning has cost since the last `plans reset`; `plans efficient <on>` turns windows and kept plans on or off. */
    private fun plansSubcommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("plans")
        .executes { context -> report(context.source) }
        .then(Commands.literal("reset").executes { context -> RailLines.of(context.source.level).planCosts.reset(); say(context.source, "Plan costs reset") })
        .then(
            Commands.literal("efficient").then(
                Commands.argument(ON, BoolArgumentType.bool()).executes { context ->
                    val costs = RailLines.of(context.source.level).planCosts
                    costs.isEfficient = BoolArgumentType.getBool(context, ON)
                    costs.reset()
                    say(context.source, "Efficient planning ${if (costs.isEfficient) "on" else "off"}; costs reset")
                },
            ),
        )

    private fun report(source: CommandSourceStack): Int {
        val level = source.level
        val lines = RailLines.of(level)
        val costs = lines.planCosts
        val (moving, waiting) = lines.movingAndWaiting(level)
        val ticks = costs.ticks.coerceAtLeast(1)
        fun milliseconds(nanos: Long) = "%.3f".format(nanos / NANOS_PER_MILLISECOND)
        val windowsAskedFor = (costs.windowsSwept + costs.windowsKept).coerceAtLeast(1)
        val plansAskedFor = (costs.plansMade + costs.plansKept).coerceAtLeast(1)
        return say(
            source,
            "plans efficient=${costs.isEfficient} cars=${lines.all.size} moving=$moving waiting=$waiting ticks=${costs.ticks} " +
                "tick_ms_mean=${milliseconds(costs.tickNanos / ticks)} tick_ms_longest=${milliseconds(costs.longestTickNanos)} " +
                "checks=${costs.checks} check_ms_mean=${milliseconds(costs.checkNanos / costs.checks.coerceAtLeast(1))} " +
                "check_ms_per_tick=${milliseconds(costs.checkNanos / ticks)} comparisons=${costs.comparisons} " +
                "contact_ms_per_tick=${milliseconds(costs.contactNanos / ticks)} " +
                "windows_swept=${costs.windowsSwept} windows_kept_pct=${costs.windowsKept * PERCENT / windowsAskedFor} " +
                "plans_made=${costs.plansMade} plans_kept_pct=${costs.plansKept * PERCENT / plansAskedFor}",
        )
    }

    /**
     * `stress <lines> <cars>`: that many parallel lines of track laid east from where it is run, each its own network with a
     * dock at every anchor, and that many cars on each at consecutive docks from the west, kept running east dock by dock.
     * `stress stop` lets them be; `stress clear` removes every line in the level.
     */
    private fun stressSubcommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("stress")
        .then(Commands.literal("stop").executes { context -> RailLines.of(context.source.level).stressTraffic = null; say(context.source, "Stress traffic stopped") })
        .then(Commands.literal("clear").executes { context -> clear(context.source) })
        .then(
            Commands.argument(LINES, IntegerArgumentType.integer(1, MOST_LINES)).then(
                Commands.argument(CARS, IntegerArgumentType.integer(1, MOST_CARS)).executes { context ->
                    stress(context.source, IntegerArgumentType.getInteger(context, LINES), IntegerArgumentType.getInteger(context, CARS))
                },
            ),
        )

    private fun stress(source: CommandSourceStack, lineCount: Int, carsPerLine: Int): Int {
        val level = source.level
        val tracks = Tracks.of(level)
        val lines = RailLines.of(level)
        val mounting = Mounting(Gauge.ONE_RAIL, Hold.HANGING)
        val dock = LocomotionContent.DOCK_BLOCK.defaultBlockState().setValue(DockBlock.FACING, Direction.SOUTH)
        val docks = maxOf(LEAST_DOCKS, carsPerLine * DOCKS_PER_CAR)
        val origin = BlockPos.containing(source.position)
        val isBackwards = HashMap<Int, Boolean>()
        val anchorsOfEachLine = (0..<lineCount).map { lineIndex -> (0..<docks).map { origin.offset(it * DOCK_SPACING, 0, lineIndex * LINE_SPACING) } }
        for (anchors in anchorsOfEachLine) {
            anchors.forEach { level.setBlockAndUpdate(it, dock) }
            anchors.zipWithNext().forEach { (from, to) -> tracks.link(from, to, mounting.gauge, level, longest = Double.MAX_VALUE, holdsLaidTrack = false) }
        }
        for (anchors in anchorsOfEachLine) {
            for (carIndex in 0..<carsPerLine) {
                val at = anchors[carIndex]
                val legs = tracks.network.legsThrough(at, mounting.gauge) ?: continue
                val line = lines.place(legs, tracks.network, legs.chains.map { mounting }, at, Pace.ROUGH, CarBody.debug(listOf(mounting)), level) ?: continue
                val runsEast = line.route.indexOf(anchors.last()) > line.route.indexOf(anchors.first())
                isBackwards[line.id] = !runsEast
            }
        }
        lines.stressTraffic = StressTraffic(isBackwards)
        lines.planCosts.reset()
        return say(source, "Stress: ${isBackwards.size} cars on $lineCount lines of $docks docks")
    }

    /** Every line in the level removed and the traffic stopped, for the next run to start from no cars; the track stays. */
    private fun clear(source: CommandSourceStack): Int {
        val lines = RailLines.of(source.level)
        lines.stressTraffic = null
        val ids = lines.all.map { it.id }
        ids.forEach(lines::remove)
        return say(source, "Cleared ${ids.size} lines")
    }

    private fun say(source: CommandSourceStack, text: String): Int {
        source.sendSuccess({ Component.literal(text) }, false)
        return 1
    }

    private const val ON = "on"
    private const val LINES = "lines"
    private const val CARS = "cars"
    private const val MOST_LINES = 64
    private const val MOST_CARS = 64
    private const val LEAST_DOCKS = 32
    private const val DOCKS_PER_CAR = 4
    private const val DOCK_SPACING = 12
    private const val LINE_SPACING = 4
    private const val PERCENT = 100
    private const val NANOS_PER_MILLISECOND = 1_000_000.0
}
