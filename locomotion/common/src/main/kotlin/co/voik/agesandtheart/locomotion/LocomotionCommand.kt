package co.voik.agesandtheart.locomotion

import com.mojang.brigadier.arguments.DoubleArgumentType
import co.voik.agesandtheart.locomotion.ride.OrientationMode
import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.platform.Services
import co.voik.agesandtheart.locomotion.body.CarBody
import co.voik.agesandtheart.locomotion.body.Holding
import co.voik.agesandtheart.locomotion.ride.CarOnTrack
import co.voik.agesandtheart.locomotion.ride.CarRoom
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.minecraft.commands.SharedSuggestionProvider
import java.util.concurrent.CompletableFuture
import net.minecraft.commands.arguments.coordinates.BlockPosArgument
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * `/locomotion`, which lays the ready-made courses and puts cars on track and works them until there are docks and controls to
 * do it with. Every branch but `course` and `car` works the car nearest the source.
 */
object LocomotionCommand {
    private val OPERATOR_PERMISSION = Commands.hasPermission<CommandSourceStack>(Commands.LEVEL_GAMEMASTERS)
    private const val DONE = 1
    private const val NOTHING_DONE = 0

    /** How far before whoever lays it a ready-made course starts, so its car is not about them. */
    private const val STARTS_AHEAD_BY = 4.0

    private const val RIGHT_TURN = 90.0

    /** How far from the source an anchor may be to have a car put at it. */
    private const val ANCHOR_REACH = 8.0

    private const val HOLDS = "holds"
    private const val STOP = "stop"
    private const val ANCHOR = "anchor"
    private const val NAME = "name"
    private const val TRANSFER_FROM = "from"
    private const val TRANSFER_TO = "to"
    private const val NUMBER = "number"
    private const val COMPENSATION = "compensation"

    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        val root = Commands.literal("locomotion")
            .requires(OPERATOR_PERMISSION)
            .then(courseSubcommand())
            .then(carSubcommand())
            .then(transferSubcommand())
            .then(nameSubcommand())
            .then(paceSubcommand())
            .then(prioritySubcommand())
            .then(worksTheNearest("go", "sent") { lines, line, source -> lines.send(line.id, source.level) })
            .then(worksTheNearest("stop", "stopping") { lines, line, source -> lines.stop(line.id, source.level) })
            .then(worksTheNearest("turn", "turning") { lines, line, source -> lines.turnRound(line.id, source.level) })
            .then(orientationSubcommand())
            .then(Commands.literal("to").then(Commands.argument(STOP, StringArgumentType.greedyString()).suggests(::suggestStops).executes(::sendToStop)))
            .then(worksTheNearest("remove", "removed") { lines, line, _ -> lines.remove(line.id) })
            .then(Commands.literal("where").executes(::sayWhere))
            .then(Commands.literal("panel").executes(::editPanel))
        if (Services.PLATFORM.isDevelopment) LocomotionInstruments.addTo(root)
        dispatcher.register(root)
    }

    /** `course <name>`, or `course <name> <mounting>`: anchors laid as the course has them, square to the world along the way the layer most faces, docks at its ends with their platforms to the right, track between, and a car at the first. */
    private fun courseSubcommand(): LiteralArgumentBuilder<CommandSourceStack> {
        val course = Commands.literal("course")
        for (ready in Course.entries) {
            val named = Commands.literal(ready.key).executes { layCourse(it.source, ready, ready.mounting) }
            for (mounting in Mounting.ALL) named.then(Commands.literal(mounting.key).executes { layCourse(it.source, ready, mounting) })
            course.then(named)
        }
        return course
    }

    private fun layCourse(source: CommandSourceStack, course: Course, mounting: Mounting): Int {
        val level = source.level
        val ahead = Direction.fromYRot(source.rotation.y.toDouble()).unitVec3
        val start = trackFor(source.position.add(ahead.scale(STARTS_AHEAD_BY)), mounting)
        val anchors = course.anchorsFrom(start, ahead).map(BlockPos::containing)
        val inTheWay = anchors.firstOrNull { !level.getBlockState(it).canBeReplaced() && !isAnAnchor(source, it) }
        if (inTheWay != null) return source.refuse("in_the_way", inTheWay.toShortString())
        val dock = LocomotionContent.DOCK_BLOCK.defaultBlockState().setValue(DockBlock.FACING, Direction.fromYRot(source.rotation.y + RIGHT_TURN))
        val ends = setOf(anchors.first(), anchors.last())
        anchors.forEach { level.setBlockAndUpdate(it, if (it in ends) dock else LocomotionContent.TRACK_ANCHOR_BLOCK.defaultBlockState()) }
        val tracks = Tracks.of(level)
        anchors.zipWithNext().forEach { (from, to) -> tracks.link(from, to, mounting.gauge, level, longest = Double.MAX_VALUE, holdsLaidTrack = false) }
        val legs = tracks.network.legsThrough(anchors.first(), mounting.gauge) ?: return source.refuse("no_anchor_near")
        RailLines.of(level).place(legs, tracks.network, legs.chains.map { mounting }, anchors.first(), course.pace, CarBody.debug(listOf(mounting)), level)
        return source.say("laid", anchors.size)
    }

    /**
     * `car`, or `car <hold>…`: a car built for the gauge of each leg of the line, hung from it unless asked otherwise. The
     * holds are given leg by leg outward from the one the car is put on, the last given for any leg further.
     */
    private fun carSubcommand(): LiteralArgumentBuilder<CommandSourceStack> {
        val car = Commands.literal("car").executes { putCarAtNearestAnchor(it.source, listOf(Hold.HANGING)) }
        fun holdsFrom(context: CommandContext<CommandSourceStack>): List<Hold>? =
            StringArgumentType.getString(context, HOLDS).split(' ').filter(String::isNotBlank).map { said ->
                Hold.entries.firstOrNull { it.serializedName == said && it != Hold.BESIDE } ?: return null
            }.ifEmpty { null }
        val holds = Commands.argument(HOLDS, StringArgumentType.greedyString()).executes { context ->
            val given = holdsFrom(context) ?: return@executes context.source.refuse("unknown_hold")
            putCarAtNearestAnchor(context.source, given)
        }
        return car.then(holds)
    }

    /**
     * A car held as [holds] says on the legs of the line through the anchor nearest the source, standing at that anchor,
     * where it fits all along them.
     */
    private fun putCarAtNearestAnchor(source: CommandSourceStack, holds: List<Hold>): Int {
        val level = source.level
        val network = Tracks.of(level).network
        fun isInReach(anchor: BlockPos) = Vec3.atCenterOf(anchor).distanceTo(source.position) <= ANCHOR_REACH
        val anchor = network.anchors
            .filter { network.linksAt(it).isNotEmpty() && isInReach(it) }
            .minByOrNull { Vec3.atCenterOf(it).distanceToSqr(source.position) }
            ?: return source.refuse("no_anchor_near")
        val legs = network.legsThrough(anchor) ?: return source.refuse("no_anchor_near")
        val lines = RailLines.of(level)
        if (lines.all.any { it.runsThrough(anchor) }) return source.refuse("has_a_car")
        fun holdOn(leg: Int) = holds[minOf(abs(leg - legs.startedFrom), holds.lastIndex)]
        val mountings = legs.chains.mapIndexed { index, chain -> Mounting(chain.gauge, holdOn(index)) }
        val tracks = legs.chains.map(network::trackOf)
        val body = CarBody.debug(mountings)
        for ((track, mounting) in tracks.zip(mountings)) {
            val car = CarOnTrack(body, body.holdingFor(mounting) ?: Holding.of(mounting))
            val blocked = CarRoom.firstBlocked(track, car, level, isLoaded = level::isLoaded) ?: continue
            return source.refuse("no_room_for_car", BlockPos.containing(blocked.pose.placeFromFloor()).toShortString())
        }
        lines.place(legs, network, mountings, anchor, Pace.SMOOTH, body, level) ?: return source.refuse("no_anchor_near")
        return source.say("car_put")
    }

    /** `transfer <from> <to>`: a transfer laid from the end of track at one anchor to the end at the other, as the item lays one. */
    private fun transferSubcommand(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("transfer").then(
        Commands.argument(TRANSFER_FROM, BlockPosArgument.blockPos()).then(
            Commands.argument(TRANSFER_TO, BlockPosArgument.blockPos()).executes { context ->
                val source = context.source
                val from = BlockPosArgument.getBlockPos(context, TRANSFER_FROM)
                val to = BlockPosArgument.getBlockPos(context, TRANSFER_TO)
                val refusal = Tracks.of(source.level).transfer(from, to, source.level)
                if (refusal != null) source.refuse("transfer_refused", refusal.key) else source.say("transfer_laid")
            },
        ),
    )

    /** `name <anchor> [<name>]`: the anchor named, as a name tag names a dock, or its name taken away. */
    private fun nameSubcommand(): LiteralArgumentBuilder<CommandSourceStack> {
        fun named(context: CommandContext<CommandSourceStack>, name: String?): Int {
            val source = context.source
            val anchor = BlockPosArgument.getBlockPos(context, ANCHOR)
            val tracks = Tracks.of(source.level)
            if (anchor !in tracks.network.anchors) return source.refuse("no_anchor_near")
            Docks.setStop(source.level, anchor, tracks.network.stopAt(anchor).copy(name = name))
            return source.say("named", name ?: "")
        }
        val anchor = Commands.argument(ANCHOR, BlockPosArgument.blockPos())
            .executes { named(it, null) }
            .then(Commands.argument(NAME, StringArgumentType.greedyString()).executes { named(it, StringArgumentType.getString(it, NAME)) })
        return Commands.literal("name").then(anchor)
    }

    /** `pace <compensation>`: how rough the nearest car's rides are, from nothing, perfectly smooth, to one. */
    private fun paceSubcommand(): LiteralArgumentBuilder<CommandSourceStack> {
        val compensation = Commands.argument(COMPENSATION, DoubleArgumentType.doubleArg(0.0, 1.0)).executes { context ->
            val source = context.source
            val line = nearest(source) ?: return@executes source.refuse("no_lines")
            RailLines.of(source.level).setPace(line.id, Pace.of(DoubleArgumentType.getDouble(context, COMPENSATION)))
            source.say("paced")
        }
        return Commands.literal("pace").then(compensation)
    }

    /** `priority <yields to> [<number>]`: what the nearest car gives way to, and its number where one is given. */
    private fun prioritySubcommand(): LiteralArgumentBuilder<CommandSourceStack> {
        val priority = Commands.literal("priority")
        for (yieldsTo in YieldsTo.entries) {
            val number = Commands.argument(NUMBER, IntegerArgumentType.integer(Priority.LOWEST, Priority.HIGHEST))
                .executes { setPriority(it.source, yieldsTo, IntegerArgumentType.getInteger(it, NUMBER)) }
            priority.then(Commands.literal(yieldsTo.serializedName).executes { setPriority(it.source, yieldsTo, number = null) }.then(number))
        }
        return priority
    }

    private fun setPriority(source: CommandSourceStack, yieldsTo: YieldsTo, number: Int?): Int {
        val line = nearest(source) ?: return source.refuse("no_lines")
        val lines = RailLines.of(source.level)
        lines.setPriority(line.id, Priority(yieldsTo, number ?: line.priority.number))
        val set = lines[line.id]?.priority ?: return source.refuse("no_lines")
        return source.say("priority_set", PriorityNames.of(set.yieldsTo), set.number)
    }

    /** A branch called [name] that does [work] to the line whose car is nearest, and says [said] once it has. */
    private fun worksTheNearest(
        name: String,
        said: String,
        work: (RailLines, RailLine, CommandSourceStack) -> Boolean,
    ): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal(name).executes { context ->
        val source = context.source
        val line = nearest(source)
        when {
            line == null -> source.refuse("no_lines")
            work(RailLines.of(source.level), line, source) -> source.say(said)
            else -> source.refuse("busy")
        }
    }

    /**
     * `to <stop>`: the nearest car sent to the stop on its track with that name, or that number, as its stops are numbered.
     */
    private fun sendToStop(context: CommandContext<CommandSourceStack>): Int {
        val source = context.source
        val line = nearest(source) ?: return source.refuse("no_lines")
        val lines = RailLines.of(source.level)
        val said = StringArgumentType.getString(context, STOP).trim()
        val stops = lines.stopsOn(line, source.level)
        val named = stops.indexOfFirst { it.name.equals(said, ignoreCase = true) }.takeIf { it >= 0 }?.plus(1)
        val number = named ?: said.toIntOrNull() ?: return source.refuse("no_such_stop", said)
        val called = lines.sendToStop(line.id, number, source.level) ?: return source.refuse("no_such_stop", said)
        return when (called) {
            RailLines.Called.COMING -> source.say("sent")
            RailLines.Called.THERE_ALREADY -> source.refuse("there_already")
            else -> {
                called.key?.let { source.sendFailure(CallButtonBlock.message(it)) }
                NOTHING_DONE
            }
        }
    }

    /** The nearest car's stops, by name where they have one and by number otherwise. */
    private fun suggestStops(context: CommandContext<CommandSourceStack>, builder: SuggestionsBuilder): CompletableFuture<Suggestions> {
        val source = context.source
        val line = nearest(source) ?: return builder.buildFuture()
        val stops = RailLines.of(source.level).stopsOn(line, source.level)
        return SharedSuggestionProvider.suggest(stops.mapIndexed { index, stop -> stop.name ?: "${index + 1}" }, builder)
    }

    /** `orientation <mode>`: how the nearest car's orientation is set, by the anchors it crosses, or locked or unlocked. */
    private fun orientationSubcommand(): LiteralArgumentBuilder<CommandSourceStack> {
        val orientation = Commands.literal("orientation")
        for (mode in OrientationMode.entries) {
            orientation.then(worksTheNearest(mode.serializedName, "orientation_${mode.serializedName}") { lines, line, source ->
                lines.setOrientationMode(line.id, mode, source.level)
            })
        }
        return orientation
    }

    /** `panel`: the panel nearest the player who asked, in the nearest car, opened in its editor for them. */
    private fun editPanel(context: CommandContext<CommandSourceStack>): Int {
        val source = context.source
        val player = source.player ?: return source.refuse("players_only")
        val line = nearest(source) ?: return source.refuse("no_lines")
        val body = RailLines.of(source.level).bodyOf(line, source.level)
        val pose = line.poseAt(source.level.gameTime.toDouble())
        val panel = body.panels.minByOrNull { pose.placeFromFloor(body.fromFloor(it.cell)).distanceToSqr(source.position) }
            ?: return source.refuse("no_panel")
        Services.NETWORK.sendToPlayer(player, EditCarPanelPayload(line.id, panel.cell, line.panelAt(panel.cell), RailLines.of(source.level).abilitiesOf(line, source.level)))
        return DONE
    }

    private fun sayWhere(context: CommandContext<CommandSourceStack>): Int {
        val source = context.source
        val line = nearest(source) ?: return source.refuse("no_lines")
        val time = source.level.gameTime.toDouble()
        val floor = line.poseAt(time).placeFromFloor()
        val along = line.car.distanceAt(line.track, time).roundToInt()
        return source.say("where", along, line.track.length.roundToInt(), "%.2f %.2f %.2f".format(floor.x, floor.y, floor.z))
    }

    private fun nearest(source: CommandSourceStack): RailLine? {
        val time = source.level.gameTime.toDouble()
        return RailLines.of(source.level).all.minByOrNull { it.poseAt(time).heldAt.distanceToSqr(source.position) }
    }

    private fun isAnAnchor(source: CommandSourceStack, at: BlockPos): Boolean =
        TrackAnchorBlock.holdsTrack(source.level.getBlockState(at))

    /** Where track runs for a car mounted as [mounting] to have its floor at [feet]. */
    private fun trackFor(feet: Vec3, mounting: Mounting): Vec3 = feet.subtract(Holding.of(mounting).floor)

    private fun CommandSourceStack.say(what: String, vararg about: Any): Int {
        sendSuccess({ Component.translatable("commands.${Locomotion.MOD_ID}.$what", *about) }, false)
        return DONE
    }

    private fun CommandSourceStack.refuse(why: String, vararg about: Any): Int {
        sendFailure(Component.translatable("commands.${Locomotion.MOD_ID}.$why", *about))
        return NOTHING_DONE
    }
}
