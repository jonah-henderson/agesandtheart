package co.voik.agesandtheart.command

import co.voik.agesandtheart.BlockLightFlood
import co.voik.agesandtheart.age.Report
import co.voik.agesandtheart.optics.LevelLight
import co.voik.agesandtheart.optics.LightNetworks
import co.voik.agesandtheart.optics.LightStationBlock
import co.voik.agesandtheart.optics.LightStations
import co.voik.agesandtheart.optics.OpticalConduitBlock
import co.voik.agesandtheart.optics.OpticsMap
import co.voik.agesandtheart.optics.OpticsView
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.coordinates.BlockPosArgument
import net.minecraft.core.BlockPos
import net.minecraft.world.level.LightLayer

internal object LightInstruments {

    fun addTo(age: LiteralArgumentBuilder<CommandSourceStack>) {
        age.then(lightFloodSubcommand())
        age.then(opticsSubcommand())
    }

    /**
     * `/age lightflood <pos>` — **whether coloured light reaches exactly where vanilla's does**: the block at
     * [POS_ARGUMENT] flooded by [BlockLightFlood], against the block light the server's own engine holds, at every
     * block either reaches. Meant with nothing else lit nearby, where the two should agree at every block.
     */
    private fun lightFloodSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        reporting("lightflood") { reportFor ->
            Commands.argument(POS_ARGUMENT, BlockPosArgument.blockPos())
                .executes { context -> runLightFlood(context, reportFor(context)) }
        }

    private fun runLightFlood(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val level = context.source.level
        val source = BlockPosArgument.getLoadedBlockPos(context, POS_ARGUMENT)
        // NeoForge deprecates `lightEmission` for its own level-aware form, which common code cannot name.
        @Suppress("DEPRECATION")
        val emitted = level.getBlockState(source).lightEmission
        val flooded = BlockLightFlood.from(level, source, emitted)
        var compared = 0
        var differing = 0
        val reach = emitted.coerceAtLeast(1)
        for (at in BlockPos.betweenClosed(source.offset(-reach, -reach, -reach), source.offset(reach, reach, reach))) {
            val ours = flooded.get(at.asLong()).toInt()
            val theirs = level.getBrightness(LightLayer.BLOCK, at)
            if (ours == 0 && theirs == 0) continue
            compared++
            if (ours == theirs) continue
            differing++
            report.entry("differing", mapOf("at" to "${at.x} ${at.y} ${at.z}", "flooded" to ours, "vanilla" to theirs)) {
                "${at.x} ${at.y} ${at.z}: flooded $ours, vanilla $theirs"
            }
        }
        report.fact("compared", compared) { "$compared lit block(s) compared around a light of $emitted" }
        report.fact("differing", differing) { "$differing differ" }
        report.finish()
        return SUCCESS
    }

    /**
     * `/age optics <pos>` — **what light knows of a place without loading it** ([OpticsMap]): whether [POS_ARGUMENT] is
     * loaded, what is remembered there, what light a conduit there carries, what a station there lists, and where the beam of a source standing there would end, read from the world where
     * it is loaded and from memory where it is not.
     */
    private fun opticsSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        reporting("optics") { reportFor ->
            Commands.argument(POS_ARGUMENT, BlockPosArgument.blockPos())
                .executes { context -> runOptics(context, reportFor(context)) }
        }

    private fun runOptics(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val level = context.source.level
        val pos = BlockPosArgument.getBlockPos(context, POS_ARGUMENT)
        val map = OpticsMap.of(level)
        val view = OpticsView(level, map)
        report.fact("chunks", map.chunkCount) {
            "${map.opticCount} optical block(s) and ${map.crossedCount} in their beams' way remembered over ${map.chunkCount} chunk(s)"
        }
        val worked = LevelLight.of(level).workedCount(level)
        report.fact("worked", worked) { "$worked worked out where nothing ticks" }
        map.storeSince(pos)?.let { store -> report.fact("store_since", store) { "left with $store since" } }
        val isLoaded = level.isLoaded(pos)
        report.fact("loaded", isLoaded) { if (isLoaded) "loaded" else "not loaded" }
        val remembered = (map.opticAt(pos) ?: map.stateAt(pos))?.toString() ?: "nothing"
        report.fact("remembered", remembered) { "remembered: $remembered" }
        if (OpticalConduitBlock.isLaidThrough(view.getBlockState(pos))) {
            val carried = LightNetworks.carriedIn(level, pos)?.intensity ?: 0
            report.fact("carries", carried) { "carries a light of $carried" }
        }
        if (view.getBlockState(pos).block is LightStationBlock) {
            val listed = LightStations.listedFrom(level, pos).map { "${it.name} (${if (it.isLit) "lit" else "dark"})" }
            report.fact("lists", listed.joinToString()) { "lists: ${listed.joinToString().ifEmpty { "nothing" }}" }
        }
        if (view.isKnown(pos) && OpticsMap.sendsToward(view.getBlockState(pos)) != null) {
            val way = OpticsMap.wayFrom(view, pos)
            val ends = way.ends.map { "${it.x} ${it.y} ${it.z}" }.sorted()
            val met = way.met.size
            report.fact("met", met) { "its beam meets $met block(s)" }
            report.fact("ends", ends.joinToString()) { "its beam ends against: ${ends.joinToString().ifEmpty { "nothing" }}" }
        }
        report.finish()
        return SUCCESS
    }

    private const val POS_ARGUMENT = "pos"
}
