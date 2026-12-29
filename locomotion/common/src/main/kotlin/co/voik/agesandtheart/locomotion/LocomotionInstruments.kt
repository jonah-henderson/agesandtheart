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
import net.minecraft.commands.arguments.coordinates.BlockPosArgument
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import kotlin.math.ceil

/**
 * The companion's development instruments, added to `/locomotion` only in a development run: `plans`, what planning cars'
 * ways has cost, `stress`, parallel lines of track filled with cars kept running, and `make`, a car made at a dock.
 */
object LocomotionInstruments {
    fun addTo(root: LiteralArgumentBuilder<CommandSourceStack>) {
        root.then(plansSubcommand()).then(stressSubcommand()).then(makeSubcommand())
    }

    /** `make <dock>`: the car built at the dock detected and made, as its screen does; or what is wrong with it. */
    private fun makeSubcommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("make").then(
        Commands.argument(DOCK, BlockPosArgument.blockPos()).executes { context ->
            val level = context.source.level
            val dock = BlockPosArgument.getBlockPos(context, DOCK)
            val detected = MakingACar.detect(dock, level)
            val refused = MakingACar.make(dock, detected.stamp, level)
            val problems = refused?.problems.orEmpty().joinToString { "${it.reason} ${it.at?.toShortString() ?: it.gauge?.serializedName.orEmpty()}" }
            say(context.source, if (refused == null) "Made a car of ${detected.blocks.size} blocks" else "Not made, of ${refused.blocks.size} blocks: $problems")
        },
    )

    /** `plans`, what planning has cost since the last `plans reset`; `plans efficient <on>` turns windows and kept plans on or off, `plans reroute <on>` routing round booked track. */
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
        .then(
            Commands.literal("reroute").then(
                Commands.argument(ON, BoolArgumentType.bool()).executes { context ->
                    val costs = RailLines.of(context.source.level).planCosts
                    costs.mayRouteRoundBookings = BoolArgumentType.getBool(context, ON)
                    say(context.source, "Routing round booked track ${if (costs.mayRouteRoundBookings) "on" else "off"}")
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
                "plans_made=${costs.plansMade} plans_kept_pct=${costs.plansKept * PERCENT / plansAskedFor} departures=${costs.departures} yields=${costs.yields} trips_to_wait=${costs.tripsToWait} ways_made=${costs.waysMade}",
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
            Commands.literal("why").executes { context ->
                val counts = RailLines.of(context.source.level).whyWaiting(context.source.level)
                say(context.source, "Waiting: " + counts.entries.sortedByDescending { it.value }.joinToString { "${it.key}=${it.value}" })
            },
        )
        .then(
            Commands.literal("overworld").then(
                Commands.argument(STATIONS, IntegerArgumentType.integer(2, MOST_STATIONS)).then(
                    Commands.argument(CARS, IntegerArgumentType.integer(1, MOST_OVERWORLD_CARS)).executes { context ->
                        stressOverworld(context.source, IntegerArgumentType.getInteger(context, STATIONS), IntegerArgumentType.getInteger(context, CARS), false)
                    }.then(
                        Commands.literal("holding").executes { context ->
                            stressOverworld(context.source, IntegerArgumentType.getInteger(context, STATIONS), IntegerArgumentType.getInteger(context, CARS), true)
                        },
                    ),
                ),
            ),
        )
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
                val line = lines.place(legs, tracks.network, legs.chains.map { mounting }, at, Pace.SMOOTH, CarBody.debug(listOf(mounting)), level) ?: continue
                val runsEast = line.route.indexOf(anchors.last()) > line.route.indexOf(anchors.first())
                isBackwards[line.id] = !runsEast
            }
        }
        lines.stressTraffic = StressTraffic(isBackwards.keys) { running, level, id, _ -> running.send(id, level, isBackwards.getValue(id)) }
        lines.planCosts.reset()
        return say(source, "Stress: ${isBackwards.size} cars on $lineCount lines of $docks docks")
    }

    /**
     * `stress overworld <stations> <cars> [holding]`: [StressOverworld]'s layout laid south-east of where it is run, over ground
     * already loaded, a holding dock on each station's through track where `holding` is said, and that many cars at its docks,
     * each sent on to a free dock drawn at random once it has come to rest.
     */
    private fun stressOverworld(source: CommandSourceStack, stationCount: Int, carCount: Int, withHoldingDocks: Boolean): Int {
        val level = source.level
        val lines = RailLines.of(level)
        val mounting = Mounting(Gauge.STANDARD, Hold.STANDING)
        val docksEach = ceil(carCount * DOCKS_PER_OVERWORLD_CAR / (stationCount * STATION_PLATFORMS)).toInt().coerceIn(2, MOST_DOCKS_A_PLATFORM)
        val laid = StressOverworld.lay(level, BlockPos.containing(source.position), stationCount, docksEach, mounting.gauge, OVERWORLD_SEED, withHoldingDocks)
        val network = Tracks.of(level).network
        val body = CarBody.debug(listOf(mounting))
        val ids = laid.docks.shuffled(java.util.Random(OVERWORLD_SEED)).take(carCount).mapNotNull { dock ->
            val legs = network.legsThrough(dock, mounting.gauge) ?: return@mapNotNull null
            lines.place(legs, network, legs.chains.map { mounting }, dock, Pace.SMOOTH, body, level)?.id
        }
        val docks = laid.docks
        var takenAt = -1L
        var taken = mutableSetOf<BlockPos>()
        lines.stressTraffic = StressTraffic(ids) { running, at, id, sent ->
            if (takenAt != at.gameTime) {
                taken = running.docksTaken(at).toMutableSet()
                takenAt = at.gameTime
            }
            val first = Math.floorMod(id * DESTINATION_SPREAD + sent * DESTINATION_STEP, docks.size)
            val free = (docks.indices).asSequence().map { docks[(first + it) % docks.size] }.firstOrNull { it !in taken }
            if (free != null) {
                taken += free
                running.sendToDock(id, free, at)
            }
        }
        lines.planCosts.reset()
        return say(
            source,
            "Stress: ${ids.size} cars on ${laid.stations} stations of $STATION_PLATFORMS platforms of $docksEach docks, " +
                "${laid.junctions} junctions, ${laid.anchors} anchors, ${laid.refused} spans refused",
        )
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
    private const val DOCK = "dock"
    private const val LINES = "lines"
    private const val CARS = "cars"
    private const val MOST_LINES = 64
    private const val MOST_CARS = 64
    private const val STATIONS = "stations"
    private const val MOST_STATIONS = 256
    private const val MOST_OVERWORLD_CARS = 4096
    private const val STATION_PLATFORMS = 2
    private const val DOCKS_PER_OVERWORLD_CAR = 1.6
    private const val MOST_DOCKS_A_PLATFORM = 8
    private const val OVERWORLD_SEED = 20261220L
    private const val DESTINATION_SPREAD = 7919
    private const val DESTINATION_STEP = 104729
    private const val LEAST_DOCKS = 32
    private const val DOCKS_PER_CAR = 4
    private const val DOCK_SPACING = 12
    private const val LINE_SPACING = 4
    private const val PERCENT = 100
    private const val NANOS_PER_MILLISECOND = 1_000_000.0
}
