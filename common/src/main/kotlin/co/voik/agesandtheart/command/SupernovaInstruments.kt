package co.voik.agesandtheart.command

import co.voik.agesandtheart.age.Report
import co.voik.agesandtheart.age.cataclysm.MagnetosphereGlow
import co.voik.agesandtheart.age.cataclysm.SupernovaTrial
import co.voik.agesandtheart.age.cataclysm.SupernovaTrialPayload
import co.voik.agesandtheart.age.cataclysm.SupernovaTrials
import co.voik.agesandtheart.platform.Services
import com.mojang.brigadier.arguments.FloatArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel

/**
 * `/age supernova` — a supernova's sky drawn by hand in the level stood in, to try its looks (design §5.3 "The
 * supernova"). It ends nothing and is never saved.
 *
 * - `/age supernova` says where the one here has got to.
 * - `/age supernova at <seconds> [<pace>]` shows it that many seconds after the explosion, negative for before,
 *   running on at [pace] times real time; `0` holds it there.
 * - `/age supernova hold` holds it where it is, and `/age supernova play [<pace>]` runs it on again.
 * - `/age supernova glow <none|sheath|bow_shock|aurora|all>` chooses how the Age's own magnetosphere lights.
 * - `/age supernova stop` takes it away.
 */
object SupernovaInstruments {

    fun addTo(age: LiteralArgumentBuilder<CommandSourceStack>) {
        age.then(
            Commands.literal(SUPERNOVA_LITERAL)
                .executes(asking(::runReport))
                .then(
                    Commands.literal(AT_LITERAL).then(
                        Commands.argument(SECONDS_ARGUMENT, FloatArgumentType.floatArg(EARLIEST_SECONDS))
                            .executes(asking { context, report -> runAt(context, report, pace = REAL_TIME) })
                            .then(
                                Commands.argument(PACE_ARGUMENT, FloatArgumentType.floatArg(0f))
                                    .executes(asking { context, report ->
                                        runAt(context, report, FloatArgumentType.getFloat(context, PACE_ARGUMENT))
                                    }),
                            ),
                    ),
                )
                .then(Commands.literal(HOLD_LITERAL).executes(asking { context, report -> runPace(context, report, 0f) }))
                .then(
                    Commands.literal(PLAY_LITERAL)
                        .executes(asking { context, report -> runPace(context, report, REAL_TIME) })
                        .then(
                            Commands.argument(PACE_ARGUMENT, FloatArgumentType.floatArg(0f))
                                .executes(asking { context, report ->
                                    runPace(context, report, FloatArgumentType.getFloat(context, PACE_ARGUMENT))
                                }),
                        ),
                )
                .then(
                    Commands.literal(GLOW_LITERAL).then(
                        Commands.argument(GLOW_ARGUMENT, StringArgumentType.word())
                            .suggests { _, builder ->
                                SharedSuggestionProvider.suggest(MagnetosphereGlow.entries.map { it.serializedName }, builder)
                            }
                            .executes(asking(::runGlow)),
                    ),
                )
                .then(Commands.literal(STOP_LITERAL).executes(asking(::runStop))),
        )
    }

    private fun asking(run: (CommandContext<CommandSourceStack>, Report) -> Int) =
        { context: CommandContext<CommandSourceStack> -> run(context, Report.prose(context.source)) }

    private fun runReport(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val level = context.source.level
        val trial = SupernovaTrials.trialIn(level)
        if (trial == null) report.say { "No supernova is shown here" } else sayWhereItHasGot(level, trial, report)
        report.finish()
        return SUCCESS
    }

    private fun runAt(context: CommandContext<CommandSourceStack>, report: Report, pace: Float): Int {
        val level = context.source.level
        val seconds = FloatArgumentType.getFloat(context, SECONDS_ARGUMENT)
        val glow = SupernovaTrials.trialIn(level)?.glow ?: MagnetosphereGlow.ALL
        sayWhereItHasGot(level, show(level, SupernovaTrial(seconds, level.gameTime, pace, glow)), report)
        report.finish()
        return SUCCESS
    }

    private fun runPace(context: CommandContext<CommandSourceStack>, report: Report, pace: Float): Int {
        val level = context.source.level
        val trial = SupernovaTrials.trialIn(level) ?: return report.fail("No supernova is shown here: start one with `/age supernova at <seconds>`")
        val running = show(level, trial.copy(secondsAtSet = trial.secondsAt(level.gameTime.toDouble()), setAtGameTime = level.gameTime, pace = pace))
        sayWhereItHasGot(level, running, report)
        report.finish()
        return SUCCESS
    }

    private fun runGlow(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val level = context.source.level
        val key = StringArgumentType.getString(context, GLOW_ARGUMENT)
        val glow = MagnetosphereGlow.entries.firstOrNull { it.serializedName == key }
            ?: return report.fail("No glow '$key' — one of ${MagnetosphereGlow.entries.joinToString { it.serializedName }}")
        val trial = SupernovaTrials.trialIn(level) ?: return report.fail("No supernova is shown here: start one with `/age supernova at <seconds>`")
        sayWhereItHasGot(level, show(level, trial.copy(glow = glow)), report)
        report.finish()
        return SUCCESS
    }

    private fun runStop(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val level = context.source.level
        val trial = SupernovaTrials.takeAway(level) ?: return report.fail("No supernova is shown here")
        tellTheClients(level, trial, isShown = false)
        report.say { "The supernova here is taken away" }
        report.finish()
        return SUCCESS
    }

    private fun show(level: ServerLevel, trial: SupernovaTrial): SupernovaTrial {
        SupernovaTrials.show(level, trial)
        tellTheClients(level, trial, isShown = true)
        return trial
    }

    private fun tellTheClients(level: ServerLevel, trial: SupernovaTrial, isShown: Boolean) {
        val telling = SupernovaTrialPayload(nameOf(level), trial, isShown)
        for (player in level.players()) Services.NETWORK.sendToPlayer(player, telling)
    }

    private fun sayWhereItHasGot(level: ServerLevel, trial: SupernovaTrial, report: Report) {
        val seconds = trial.secondsAt(level.gameTime.toDouble())
        val running = if (trial.pace == 0f) "held" else "running at ${trial.pace}x"
        report.fact("seconds", seconds) {
            "Supernova: %.1fs after the explosion, %s, the Age's magnetosphere glowing as %s".format(seconds, running, trial.glow.serializedName)
        }
    }

    private fun nameOf(level: ServerLevel): Identifier = level.dimension().identifier()

    private const val SUPERNOVA_LITERAL = "supernova"
    private const val AT_LITERAL = "at"
    private const val HOLD_LITERAL = "hold"
    private const val PLAY_LITERAL = "play"
    private const val STOP_LITERAL = "stop"
    private const val GLOW_LITERAL = "glow"
    private const val GLOW_ARGUMENT = "glow"
    private const val SECONDS_ARGUMENT = "seconds"
    private const val PACE_ARGUMENT = "pace"
    private const val REAL_TIME = 1f

    /** How long before the explosion it may be shown, in seconds: the sun's last three days. */
    private const val EARLIEST_SECONDS = -3600f
}
