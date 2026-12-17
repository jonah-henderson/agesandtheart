package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.ride.Pace
import co.voik.agesandtheart.locomotion.track.Anchor
import co.voik.agesandtheart.locomotion.track.Track
import com.mojang.brigadier.CommandDispatcher
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.roundToInt

/**
 * `/locomotion`, which lays track and works its cars until there are anchors and controls to do it with. Track is laid for a
 * car whose floor is at the feet of whoever lays it; every other branch works the car nearest the source.
 */
object LocomotionCommand {
    private val OPERATOR_PERMISSION = Commands.hasPermission<CommandSourceStack>(Commands.LEVEL_GAMEMASTERS)
    private const val DONE = 1
    private const val NOTHING_DONE = 0

    /** Nobody's, for a source that is not an entity. */
    private val NOBODY = UUID(0, 0)

    /** The anchors each has put down and not yet laid track through. */
    private val puttingDown = mutableMapOf<UUID, List<Anchor>>()

    /** Steeper than this a car could not say which way it faced. */
    private const val STEEPEST = 60f

    /** How far before whoever lays it a ready-made track starts, so its car is not about them. */
    private const val STARTS_AHEAD_BY = 4.0

    fun register(dispatcher: CommandDispatcher<CommandSourceStack>) {
        dispatcher.register(
            Commands.literal("locomotion")
                .requires(OPERATOR_PERMISSION)
                .then(Commands.literal("anchor").executes(::putDownAnchor))
                .then(Commands.literal("lay").executes(::layThroughAnchors))
                .then(Commands.literal("clear").executes(::takeUpAnchors))
                .then(courseSubcommand())
                .then(paceSubcommand())
                .then(worksTheNearest("go", "sent") { lines, line, source -> lines.send(line.id, source.level) })
                .then(worksTheNearest("turn", "turning") { lines, line, source -> lines.turnRound(line.id, source.level) })
                .then(worksTheNearest("remove", "removed") { lines, line, _ -> lines.remove(line.id) })
                .then(Commands.literal("where").executes(::sayWhere)),
        )
    }

    private fun putDownAnchor(context: CommandContext<CommandSourceStack>): Int {
        val source = context.source
        val pitch = source.rotation.x.coerceIn(-STEEPEST, STEEPEST)
        val anchor = Anchor(heldAbove(source.position), Vec3.directionFromRotation(pitch, source.rotation.y))
        val anchors = puttingDown[ownerOf(source)].orEmpty() + anchor
        puttingDown[ownerOf(source)] = anchors
        return source.say("anchor", anchors.size)
    }

    private fun takeUpAnchors(context: CommandContext<CommandSourceStack>): Int {
        puttingDown.remove(ownerOf(context.source))
        return context.source.say("cleared")
    }

    private fun layThroughAnchors(context: CommandContext<CommandSourceStack>): Int {
        val source = context.source
        val anchors = puttingDown[ownerOf(source)].orEmpty()
        if (anchors.size < 2) return source.refuse("too_few_anchors")
        puttingDown.remove(ownerOf(source))
        return lay(source, Track(anchors), Pace.ROUGH)
    }

    private fun courseSubcommand(): LiteralArgumentBuilder<CommandSourceStack> {
        val course = Commands.literal("course")
        for (ready in Course.entries) {
            course.then(
                Commands.literal(ready.key).executes { context ->
                    val source = context.source
                    val ahead = Vec3.directionFromRotation(0f, source.rotation.y)
                    val start = heldAbove(source.position.add(ahead.scale(STARTS_AHEAD_BY)))
                    lay(source, ready.laidFrom(start, ahead), ready.pace)
                },
            )
        }
        return course
    }

    private fun paceSubcommand(): LiteralArgumentBuilder<CommandSourceStack> {
        val paces = Commands.literal("pace")
        for (pace in Pace.entries) {
            paces.then(worksTheNearest(pace.serializedName, "paced") { lines, line, _ -> lines.setPace(line.id, pace) })
        }
        return paces
    }

    private fun lay(source: CommandSourceStack, track: Track, pace: Pace): Int {
        RailLines.of(source.level).lay(track, pace)
        return source.say("laid", track.length.roundToInt())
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

    private fun sayWhere(context: CommandContext<CommandSourceStack>): Int {
        val source = context.source
        val line = nearest(source) ?: return source.refuse("no_lines")
        val time = source.level.gameTime.toDouble()
        val floor = line.poseAt(time).place(RailCar.FLOOR)
        return source.say("where", line.car.distanceAt(time).roundToInt(), line.track.length.roundToInt(), "%.2f %.2f %.2f".format(floor.x, floor.y, floor.z))
    }

    private fun nearest(source: CommandSourceStack): RailLine? {
        val time = source.level.gameTime.toDouble()
        return RailLines.of(source.level).all.minByOrNull { it.poseAt(time).heldAt.distanceToSqr(source.position) }
    }

    private fun heldAbove(feet: Vec3): Vec3 = feet.add(0.0, RailCar.FLOOR_DROP, 0.0)

    private fun ownerOf(source: CommandSourceStack): UUID = source.entity?.uuid ?: NOBODY

    private fun CommandSourceStack.say(what: String, vararg about: Any): Int {
        sendSuccess({ Component.translatable("commands.${Locomotion.MOD_ID}.$what", *about) }, false)
        return DONE
    }

    private fun CommandSourceStack.refuse(why: String): Int {
        sendFailure(Component.translatable("commands.${Locomotion.MOD_ID}.$why"))
        return NOTHING_DONE
    }
}
