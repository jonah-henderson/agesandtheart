package co.voik.agesandtheart.command

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.age.Report
import co.voik.agesandtheart.age.ReportFor
import co.voik.agesandtheart.age.word.CannotAppearInLoot
import co.voik.agesandtheart.age.word.Vocabulary
import co.voik.agesandtheart.content.AgeComponents
import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.content.NotebookItem
import co.voik.agesandtheart.page.PageLoot
import co.voik.agesandtheart.page.PageLootTarget
import co.voik.agesandtheart.page.PageWordFunction
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.builder.ArgumentBuilder
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import com.mojang.serialization.JsonOps
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.HolderLookup
import net.minecraft.core.Registry
import net.minecraft.core.RegistryAccess
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.tags.TagKey
import net.minecraft.world.RandomizableContainer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.storage.loot.LootParams
import net.minecraft.world.level.storage.loot.LootTable
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets
import net.minecraft.world.level.storage.loot.parameters.LootContextParams

internal object LootInstruments {

    /**
     * `/age loot [<times> [<finds>]]` — every container pages are put in, opened [times] times over through vanilla's own
     * table, or until it has held writing [finds] times: how often one held a page or a notebook against the chance it was
     * given, and how many it held. Proof that the injection reaches each table on this loader, which a list of targets
     * cannot be. A container with a treasure map in it searches for the map's structure at each opening, which is slow.
     */
    fun addTo(age: LiteralArgumentBuilder<CommandSourceStack>) {
        age.then(
            Commands.literal(LOOT_LITERAL)
                .openingUntilFound { context -> Report.prose(context.source) }
                .then(
                    Commands.literal(Report.STRUCTURED_LITERAL)
                        .openingUntilFound { context -> Report.structured(context.source) },
                ),
        )
        age.then(
            Commands.literal(FENCED_LITERAL)
                .opening(DEFAULT_FENCED_TIMES, ::runFenced) { context -> Report.prose(context.source) }
                .then(
                    Commands.literal(Report.STRUCTURED_LITERAL)
                        .opening(DEFAULT_FENCED_TIMES, ::runFenced) { context -> Report.structured(context.source) },
                ),
        )
        age.then(
            Commands.literal(CONTAINERS_LITERAL).then(
                Commands.argument(RADIUS_ARGUMENT, IntegerArgumentType.integer(0, MOST_RADIUS))
                    .executes { context -> runContainers(context, IntegerArgumentType.getInteger(context, RADIUS_ARGUMENT)) },
            ),
        )
    }

    /**
     * `/age containers <radius>` — every unopened container in the loaded chunks within `radius` chunks of where it is
     * run, by the table it fills from, and what of ours they would hold, each opened as its own seed would: what a
     * structure placed with `/place structure` actually gives a player who loots all of it.
     */
    private fun runContainers(context: CommandContext<CommandSourceStack>, radius: Int): Int {
        val source = context.source
        val level = source.level
        val centre = ChunkPos.containing(BlockPos.containing(source.position))
        val containers = (-radius..radius).flatMap { x ->
            (-radius..radius).mapNotNull { z -> level.chunkSource.getChunkNow(centre.x() + x, centre.z() + z) }
        }.flatMap { it.blockEntities.values }.filterIsInstance<RandomizableContainer>().filter { it.lootTable != null }
        val params = LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, source.position).create(LootContextParamSets.CHEST)
        val byTable = containers.groupBy { it.lootTable?.identifier().toString() }
        fun heldBy(container: RandomizableContainer) =
            container.lootTable?.let(source.server.reloadableRegistries()::getLootTable)?.getRandomItems(params, container.lootTableSeed).orEmpty()
        fun idOf(stack: ItemStack) = BuiltInRegistries.ITEM.getKey(stack.item)
        val ours = containers.flatMap(::heldBy).filter { idOf(it).namespace == Constants.MOD_ID }
            .groupBy { idOf(it).path }.mapValues { (_, stacks) -> stacks.sumOf { it.count } }
        source.sendSuccess({ Component.literal("${containers.size} unopened containers within $radius chunks:") }, false)
        for ((table, held) in byTable.toSortedMap()) source.sendSuccess({ Component.literal("  $table: ${held.size}") }, false)
        source.sendSuccess({ Component.literal("Of ours, they would hold:") }, false)
        for ((item, count) in ours.toSortedMap()) source.sendSuccess({ Component.literal("  $item: $count") }, false)
        return SUCCESS
    }

    private const val LOOT_LITERAL = "loot"
    private const val FENCED_LITERAL = "fenced"
    private const val DEFAULT_FENCED_TIMES = 100
    private const val FINDS_ARGUMENT = "finds"
    private const val CONTAINERS_LITERAL = "containers"
    private const val RADIUS_ARGUMENT = "radius"
    private const val MOST_RADIUS = 32
    private const val TIMES_ARGUMENT = "times"
    private const val DEFAULT_TIMES = 400
    private const val MOST_TIMES = 10_000

    private fun <T : ArgumentBuilder<CommandSourceStack, T>> T.opening(
        defaultTimes: Int,
        run: (CommandContext<CommandSourceStack>, Int, Report) -> Int,
        reportFor: ReportFor,
    ): T =
        executes { context -> run(context, defaultTimes, reportFor(context)) }
            .then(
                Commands.argument(TIMES_ARGUMENT, IntegerArgumentType.integer(1, MOST_TIMES))
                    .executes { context ->
                        run(context, IntegerArgumentType.getInteger(context, TIMES_ARGUMENT), reportFor(context))
                    },
            )

    private fun <T : ArgumentBuilder<CommandSourceStack, T>> T.openingUntilFound(reportFor: ReportFor): T {
        fun times(context: CommandContext<CommandSourceStack>) = IntegerArgumentType.getInteger(context, TIMES_ARGUMENT)
        val finds = Commands.argument(FINDS_ARGUMENT, IntegerArgumentType.integer(1, MOST_TIMES)).executes { context ->
            runLoot(context, times(context), IntegerArgumentType.getInteger(context, FINDS_ARGUMENT), reportFor(context))
        }
        return executes { context -> runLoot(context, DEFAULT_TIMES, Int.MAX_VALUE, reportFor(context)) }
            .then(
                Commands.argument(TIMES_ARGUMENT, IntegerArgumentType.integer(1, MOST_TIMES))
                    .executes { context -> runLoot(context, times(context), Int.MAX_VALUE, reportFor(context)) }
                    .then(finds),
            )
    }

    /**
     * The chest tables that write a page or a notebook themselves. Any other table with writing in it nests one of these.
     */
    private fun tablesThatWrite(server: MinecraftServer): List<Holder.Reference<LootTable>> {
        val written = listOf(AgeContent.PAGE, AgeContent.NOTEBOOK).map { "\"${BuiltInRegistries.ITEM.getKey(it)}\"" }
        val lookup = server.reloadableRegistries().lookup()
        val ops = lookup.createSerializationContext(JsonOps.INSTANCE)
        fun writes(table: LootTable): Boolean {
            val text = LootTable.DIRECT_CODEC.encodeStart(ops, table).getOrThrow().toString()
            return written.any { it in text }
        }
        return lookup.lookupOrThrow(Registries.LOOT_TABLE).listElements().toList()
            .filter { it.value().paramSet == LootContextParamSets.CHEST && writes(it.value()) }
            .sortedBy { it.key().identifier().toString() }
    }

    /**
     * `/age fenced [<times>]` — every chest table that writes pages opened [times] times over, and each word a page or notebook
     * from it carried that no found page may (`PageWordFunction.canBeFound`). Silent where a table carried none. Then
     * everything tagged `cannot_appear_in_loot` that the draw would still accept, which the first half cannot see.
     */
    private fun runFenced(context: CommandContext<CommandSourceStack>, times: Int, report: Report): Int {
        val server = context.source.server
        val vocabulary = Vocabulary.of(server)
        val registries = server.registryAccess()
        val params = LootParams.Builder(context.source.level)
            .withParameter(LootContextParams.ORIGIN, context.source.position)
            .create(LootContextParamSets.CHEST)
        fun mayNotBeFound(id: Identifier): Boolean {
            val word = vocabulary.word(id) ?: return false
            return !PageWordFunction.canBeFound(word, vocabulary, registries)
        }
        val writingTables = tablesThatWrite(server)
        report.say { "Every chest table that writes pages opened $times times, with nobody opening it; words no found page may carry:" }
        val seen = mutableSetOf<Identifier>()
        for (table in writingTables) {
            val key = table.key()
            val written = (1..times).flatMap { table.value().getRandomItems(params) }.flatMap(::wordsOn).toSet()
            seen += written
            val fenced = written.filter(::mayNotBeFound)
            if (fenced.isEmpty()) continue
            val named = fenced.joinToString(" ")
            report.entry("fenced", mapOf("table" to key.identifier().toString(), "words" to named)) {
                "  ${key.identifier()}: $named"
            }
        }
        val fence = fencedByTag(registries)
        val leaking = fence.filter { id -> vocabulary.word(id)?.let { PageWordFunction.canBeFound(it, vocabulary, registries) } == true }
        for (id in leaking) report.entry("leaks", mapOf("word" to id.toString())) { "  fenced, yet a found page may carry it: $id" }
        report.only("fence", fence.size)
        report.only("tables", writingTables.size)
        report.only("words", seen.size)
        report.say { "${writingTables.size} tables opened, ${seen.size} different words found in them." }
        report.finish()
        return SUCCESS
    }

    /** Everything tagged `cannot_appear_in_loot`, in every registry, read off the tags rather than off the words. */
    private fun fencedByTag(registries: RegistryAccess): List<Identifier> =
        registries.listRegistries().toList().flatMap { lookup ->
            // A registry listed this way is star-projected, and a tag key has to name its element type.
            @Suppress("UNCHECKED_CAST")
            val typed = lookup as HolderLookup.RegistryLookup<Any>
            @Suppress("UNCHECKED_CAST")
            val tag = TagKey.create(typed.key() as ResourceKey<out Registry<Any>>, CannotAppearInLoot.TAG_NAME)
            typed.get(tag).map { tagged -> tagged.mapNotNull { it.unwrapKey().orElse(null)?.identifier() } }.orElse(emptyList())
        }

    /** The words written on [stack]: a page's own, or every page a notebook holds. */
    private fun wordsOn(stack: ItemStack): List<Identifier> = when {
        stack.`is`(AgeContent.PAGE) -> listOfNotNull(stack.get(AgeComponents.PAGE_WORD))
        stack.`is`(AgeContent.NOTEBOOK) -> NotebookItem.pagesIn(stack).mapNotNull { it.get(AgeComponents.PAGE_WORD) }
        else -> emptyList()
    }

    private fun runLoot(context: CommandContext<CommandSourceStack>, times: Int, finds: Int, report: Report): Int {
        val source = context.source
        val params = LootParams.Builder(source.level)
            .withParameter(LootContextParams.ORIGIN, source.position)
            .create(LootContextParamSets.CHEST)
        val targets = PageLoot.TARGETS.filter { it.injected in PageLoot.PAGE_TABLES }
        val until = if (finds == Int.MAX_VALUE) "" else ", or until it held writing $finds times"
        report.say { "Every page container opened $times times$until, with nobody opening it:" }
        for (target in targets) {
            val table = source.server.reloadableRegistries().getLootTable(target.table)
            val opened = openedTimes(table, params, times, finds)
            val path = target.table.identifier().path
            report.entry(
                "containers",
                mapOf(
                    "table" to target.table.identifier().toString(),
                    "chance" to target.chance,
                    "found" to opened.found,
                    "pages" to opened.pages,
                    "notebooks" to opened.notebooks,
                    "times" to opened.times,
                ),
            ) { sayingOf(path, target, opened) }
        }
        report.finish()
        return SUCCESS
    }

    /** How many openings there were, how many held writing of either kind, and how much of each there was. */
    private data class Opened(val times: Int, val found: Int, val pages: Int, val notebooks: Int)

    private fun openedTimes(table: LootTable, params: LootParams, times: Int, finds: Int): Opened {
        var opened = 0
        var found = 0
        var pages = 0
        var notebooks = 0
        while (opened < times && found < finds) {
            opened++
            val items = table.getRandomItems(params)
            val heldPages = items.filter { it.`is`(AgeContent.PAGE) }.sumOf { it.count }
            val heldNotebooks = items.filter { it.`is`(AgeContent.NOTEBOOK) }.sumOf { it.count }
            if (heldPages + heldNotebooks > 0) found++
            pages += heldPages
            notebooks += heldNotebooks
        }
        return Opened(opened, found, pages, notebooks)
    }

    private fun sayingOf(path: String, target: PageLootTarget, opened: Opened): String {
        val share = opened.found.toDouble() / opened.times
        val perFind = if (opened.found == 0) 0.0 else opened.pages.toDouble() / opened.found
        val reached = if (opened.found == 0) "  — NEVER" else ""
        return "  %s: %.0f%% held writing (given %.0f%%), %.1f pages a time, %d notebook(s)$reached"
            .format(path, share * PER_CENT, target.chance * PER_CENT, perFind, opened.notebooks)
    }

}
