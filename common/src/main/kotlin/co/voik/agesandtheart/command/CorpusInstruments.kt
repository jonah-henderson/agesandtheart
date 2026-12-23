package co.voik.agesandtheart.command

import co.voik.agesandtheart.age.reward.Danger
import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.generation.Rewards
import net.minecraft.util.Prediction
import net.minecraft.world.item.ItemStack
import co.voik.agesandtheart.content.AgeComponents
import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.book.FoundBook
import co.voik.agesandtheart.age.AgeSavedData
import co.voik.agesandtheart.age.AgeTemplate
import co.voik.agesandtheart.age.Report
import net.minecraft.server.MinecraftServer
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.reading.Fate
import co.voik.agesandtheart.age.reading.Trace
import net.minecraft.commands.SharedSuggestionProvider
import co.voik.agesandtheart.age.word.DerivationRules
import co.voik.agesandtheart.age.word.Vocabulary
import co.voik.agesandtheart.age.word.generation.TerminalKind
import co.voik.agesandtheart.location
import co.voik.agesandtheart.book.FoundBookDraft
import co.voik.agesandtheart.book.FoundBookKind
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.LongArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.context.CommandContext
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.arguments.IdentifierArgument
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import kotlin.random.Random
import net.minecraft.network.chat.Component

internal object CorpusInstruments {

    /** What the Art currently knows, and what the registries hold for it to draw on. */
    fun addTo(age: LiteralArgumentBuilder<CommandSourceStack>) {
        age.then(tagsSubcommand())
            .then(rulesSubcommand())
            .then(dimensionsSubcommand())
            .then(holdingsSubcommand())
            .then(bookSubcommand())
            .then(booksSubcommand())
            .then(draftSubcommand())
            .then(appliesSubcommand())
    }

    private const val HEADING_ARGUMENT = "heading"

    /** `/age applies <word>` — what a word list ordered by what words apply to lists under [HEADING_ARGUMENT]. */
    private fun appliesSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        reporting("applies") { reportFor ->
            Commands.argument(HEADING_ARGUMENT, StringArgumentType.word())
                .executes { context -> runApplies(context, reportFor(context)) }
        }

    /** How many words apply to the heading and whether it is one, with every authored one by name and the rest counted. */
    private fun runApplies(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val vocabulary = Vocabulary.of(context.source.server)
        val named = StringArgumentType.getString(context, HEADING_ARGUMENT)
        val heading = vocabulary.word(named) ?: return report.fail("No word called '$named'")
        val under = vocabulary.appliesTo.filterValues { heading.id in it }.keys
        val (authored, derived) = under.partition { vocabulary.word(it)?.let(vocabulary::isDerived) == false }
        val takes = heading.senses.flatMap { it.acceptances }.joinToString(" ") { it.concept.path }
        report.fact("heading", heading.id.toString()) { "${heading.id}: ${under.size} apply (${derived.size} derived)" }
        report.fact("derived", vocabulary.isDerived(heading)) { "  derived heading: ${vocabulary.isDerived(heading)}, takes: $takes" }
        report.only("authored", authored.map { it.path }.sorted())
        report.say { "  ${authored.map { it.path }.sorted().joinToString(" ")}" }
        report.finish()
        return SUCCESS
    }

    /** `/age tags <aspect> [tag]`. */
    private const val ASPECT_ARGUMENT = "aspect"

    /** The bar a carrier must clear to count as found by a word that bars on its tag. */
    private const val AN_ORDINARY_BAR = 0.3

    private const val REGISTRY_ARGUMENT = "registry"

    private const val TAGS_LITERAL = "tags"

    private const val TAG_ARGUMENT = "tag"

    private const val KIND_ARGUMENT = "kind"

    private const val COUNT_ARGUMENT = "count"

    /** More books than any check needs, and few enough that one answer stays a reasonable size. */
    private const val MOST_BOOKS_AT_ONCE = 1000

    /**
     * **Every dimension this server has**, ours and everyone else's.
     *
     * A book starts from a base dimension — one of vanilla's three today, because `AgeTemplate` names
     * their noise settings, biome sources and dimension types in code. Nothing about the mechanism is
     * vanilla-only: what a base supplies is a chunk generator and a dimension type, which a modded
     * dimension has as surely as the nether does.
     *
     * This is here so Scrivener can see what a server actually offers, ahead of anything being able
     * to use it. Reading the list is the cheap half; making a template out of one is the other half, and
     * it wants `AgeTemplate` to stop being an enum first.
     */
    private fun dimensionsSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        reporting("dimensions") { reportFor ->
            Commands.literal("all").executes { context -> runDimensions(context, reportFor(context)) }
        }

    private fun runDimensions(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val server = context.source.server
        val ours = AgeSavedData.get(server).ages.map { it.toString() }.toSet()
        val stems = server.registryAccess().lookupOrThrow(Registries.LEVEL_STEM)
        val ids = stems.listElementIds().map { it.identifier().toString() }.toList().sorted()
        report.fact("dimensions", ids.size) { "This server has ${ids.size} dimension(s):" }
        for (id in ids) {
            report.entry("dimension", mapOf("id" to id, "ours" to (id in ours))) {
                "  $id${if (id in ours) "  (an Age)" else ""}"
            }
        }
        report.finish()
        return SUCCESS
    }

    /**
     * **What a registry holds, and what its tags carry** — the other half of what only a running game
     * knows, and the one Scrivener needs to offer a list instead of a blank prompt.
     *
     * A pack's own placed features are datapack content and exist nowhere until a server has loaded them,
     * so a word that mints one could only ever be typed. Block tags are the same: `#minecraft:stone_ore_
     * replaceables` is a perfectly good pool for a formation to be made of and nothing offline can name it.
     *
     * General rather than one command per registry, because the next thing the tool wants to offer will be
     * a third registry and this already answers for it. Named the way a registry is — `minecraft:block`,
     * `minecraft:worldgen/placed_feature`.
     */
    private fun holdingsSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        reporting("holdings") { reportFor ->
            // **An id argument, not a string one.** Brigadier's unquoted word stops at a colon and a
            // slash, so `minecraft:worldgen/placed_feature` had to be typed in quotes to parse at all.
            Commands.argument(REGISTRY_ARGUMENT, IdentifierArgument.id())
                .suggests { context, builder ->
                    SharedSuggestionProvider.suggest(registryNames(context.source.server), builder)
                }
                .executes { context -> runHoldings(context, tags = false, report = reportFor(context)) }
                .then(
                    Commands.literal(TAGS_LITERAL)
                        .executes { context -> runHoldings(context, tags = true, report = reportFor(context)) },
                )
        }

    private fun registryNames(server: MinecraftServer): List<String> =
        server.registryAccess().listRegistryKeys().map { it.identifier().toString() }.sorted().toList()

    private fun runHoldings(context: CommandContext<CommandSourceStack>, tags: Boolean, report: Report): Int {
        val server = context.source.server
        val id = IdentifierArgument.getId(context, REGISTRY_ARGUMENT)
        val named = id.toString()
        val registry = server.registryAccess().lookup(ResourceKey.createRegistryKey<Any>(id)).orElse(null)
        if (registry == null) {
            context.source.sendFailure(Component.literal("No registry called '$named'"))
            return FAILURE
        }
        if (tags) {
            val carried = registry.listTags()
                .map { it.key().location().toString() to it.size() }
                .toList()
                .sortedBy { it.first }
            report.fact("tags", carried.size) { "$named has ${carried.size} tag(s):" }
            for ((tag, carriers) in carried) {
                report.entry("tag", mapOf("id" to tag, "carriers" to carriers)) { "  $tag  ($carriers)" }
            }
        } else {
            val ids = registry.listElementIds().map { it.identifier().toString() }.toList().sorted()
            report.fact("holdings", ids.size) { "$named holds ${ids.size}:" }
            for (held in ids) report.entry("holding", mapOf("id" to held)) { "  $held" }
        }
        report.finish()
        return SUCCESS
    }

    /**
     * **What each derivation rule alone puts into a set** — the half of the tag layer an offline corpus
     * cannot see.
     *
     * Registry tags are bound by a running game, so 84 of the 142 rules match nothing without one. The
     * Scrivener asks this once through `--refresh` and remembers the answer, which is what lets it show
     * what fills `ore` on a screen with no server behind it (`notes/the-tag-layer.md` §4).
     */
    private fun rulesSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        reporting("rules") { reportFor ->
            Commands.literal("all").executes { context -> runRules(context, report = reportFor(context)) }
        }

    private fun runRules(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val server = context.source.server
        val vocabulary = Vocabulary.of(server)
        val registries = server.registryAccess()
        val rules = DerivationRules.rulesIn(vocabulary.derivation)
        report.fact("rules", rules.size) { "${rules.size} rules:" }
        for (rule in rules) {
            val caught = DerivationRules.catches(registries, rule)
            report.entry(
                "rule",
                mapOf(
                    "id" to rule.id,
                    "aspect" to rule.aspect.page,
                    "reads" to rule.key,
                    "byTag" to rule.byTag,
                    "caught" to caught,
                ),
            ) { "  ${rule.id} — ${caught.size}" }
        }
        report.finish()
        return SUCCESS
    }

    /**
     * `/age tags <aspect> [tag]` — **what a vague word can actually find**, member by member.
     *
     * The instrument the tag pass needed and did not have (`notes/the-tag-layer.md` §7). Reading the rules
     * says what they were meant to claim; only asking a tag what carries it says what they do — and half
     * the layer is vanilla's own tags, which are bound on a server and nowhere else, so this is the one
     * place the whole picture exists.
     */
    private fun tagsSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        reporting("tags") { reportFor ->
            Commands.argument(ASPECT_ARGUMENT, StringArgumentType.word())
                .suggests { _, builder ->
                    SharedSuggestionProvider.suggest(Aspect.entries.map { it.page }, builder)
                }
                .executes { context -> runTags(context, tag = null, report = reportFor(context)) }
                .then(
                    Commands.argument(TAG_ARGUMENT, StringArgumentType.word())
                        .suggests { context, builder ->
                            SharedSuggestionProvider.suggest(
                                Vocabulary.of(context.source.server).carriedTags.sorted(),
                                builder,
                            )
                        }
                        .executes { context ->
                            runTags(context, StringArgumentType.getString(context, TAG_ARGUMENT), reportFor(context))
                        },
                )
        }

    /**
     * Every tag one aspect's members carry, or every member carrying one tag — the second being what a
     * hand-tuning pass reads.
     *
     * **Weights and all**, because a tag at a sixth and a tag at nine tenths are what the tiers tell apart,
     * and a member sitting just over a threshold is exactly the sort of thing worth seeing.
     */
    private fun runTags(context: CommandContext<CommandSourceStack>, tag: String?, report: Report): Int {
        val source = context.source
        val named = StringArgumentType.getString(context, ASPECT_ARGUMENT)
        val aspect = Aspect.byPage(named)
            ?: return report.fail("No aspect called '$named'. Try: ${Aspect.entries.joinToString(" ") { it.page }}")
        val vocabulary = Vocabulary.of(source.server)
        val reachable = vocabulary.availableToBroadWordsIn(aspect)
        report.fact("aspect", aspect.page) { "${aspect.page}: ${reachable.size} reachable by description." }
        if (tag == null) {
            val counted = reachable.flatMap { vocabulary.tagsOf(it).keys }.groupingBy { it }.eachCount()
            for ((carried, many) in counted.entries.sortedByDescending { it.value }) {
                report.entry("tags", mapOf("tag" to carried, "carriers" to many)) { "  $carried — $many" }
            }
            report.finish()
            return SUCCESS
        }
        val carrying = reachable.mapNotNull { preset ->
            vocabulary.tagsOf(preset)[tag]?.let { preset to it }
        }.sortedByDescending { it.second }
        // **Two numbers, because only one of them is what a word finds.** Anything above nothing is
        // carried; only what clears an ordinary bar is *reachable* by one, and a tail of tenth-weight
        // carriers otherwise reads as coverage it is not.
        val found = carrying.count { it.second >= AN_ORDINARY_BAR }
        report.fact("carriers", carrying.size) { "'$tag' is carried by ${carrying.size} of them:" }
        report.fact("found", found) { "  $found of those a bar of $AN_ORDINARY_BAR would keep." }
        for ((preset, weight) in carrying) {
            report.entry("carrying", mapOf("member" to preset.key, "weight" to weight)) {
                "  %-44s %.2f".format(preset.key, weight)
            }
        }
        report.finish()
        return SUCCESS
    }

    /** `/age book [<kind>] [<seed>]`, where leaving the kind out means a basic book. */
    private fun bookSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        FoundBookKind.entries.fold(bookSeeds(Commands.literal("book"), FoundBookKind.BASIC)) { command, kind ->
            command.then(bookSeeds(Commands.literal(kind.key), kind))
        }

    private fun bookSeeds(
        command: LiteralArgumentBuilder<CommandSourceStack>,
        kind: FoundBookKind,
    ): LiteralArgumentBuilder<CommandSourceStack> = command
        .executes { context -> runBook(context, kind, seed = context.source.level.gameTime) }
        .then(
            Commands.argument(SEED_ARGUMENT, LongArgumentType.longArg())
                .executes { context -> runBook(context, kind, LongArgumentType.getLong(context, SEED_ARGUMENT)) },
        )

    /**
     * `/age books <kind> <count>` — the `kind` of book at seeds one to `count`, each with what the Art made
     * of it. For the server's half of `BookCheck`, which is why it is a document first and prose second: a
     * pack's own worldgen is only words on a server, and books naming it can only be judged here.
     */
    private fun booksSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        reporting("books") { reportFor ->
            Commands.argument(KIND_ARGUMENT, StringArgumentType.word())
                .suggests { _, builder -> SharedSuggestionProvider.suggest(FoundBookKind.entries.map { it.key }, builder) }
                .then(
                    Commands.argument(COUNT_ARGUMENT, IntegerArgumentType.integer(1, MOST_BOOKS_AT_ONCE))
                        .executes { context -> runBooks(context, reportFor(context)) },
                )
        }

    private fun runBooks(context: CommandContext<CommandSourceStack>, report: Report): Int {
        val key = StringArgumentType.getString(context, KIND_ARGUMENT)
        val kind = FoundBookKind.entries.firstOrNull { it.key == key }
            ?: return report.fail("No kind of book called '$key'. Known: ${FoundBookKind.entries.joinToString(" ") { it.key }}")
        val vocabulary = Vocabulary.of(context.source.server)
        val count = IntegerArgumentType.getInteger(context, COUNT_ARGUMENT)
        val drafts = (1L..count).map { seed ->
            FoundBookDraft.drawn(vocabulary, kind, seed)
                ?: return report.fail("This pack ships no '${kind.grammar}' grammar, so the Art writes none")
        }
        report.fact("books", drafts.size) { "${drafts.size} ${kind.key} books:" }
        val server = context.source.server
        // The Age a found copy of each book builds: what it would earn, which must be nothing, and how dangerous it is.
        fun recipeOf(draft: FoundBookDraft): AgeRecipe? {
            val resolution = vocabulary.resolve(draft.pages, draft.seed)
            return AgeRecipe.written(server, resolution, draft.pages, draft.seed, authored = false)
        }
        for (draft in drafts) {
            val recipe = recipeOf(draft)
            val danger = recipe?.let { Danger.of(server, it) }
            val rewards = if (recipe != null && danger != null) Rewards.earnedBy(server, recipe, danger) else emptyList()
            val fields = mapOf(
                "seed" to draft.seed,
                "pages" to draft.pages,
                "unplaced" to draft.unplaced,
                "modifiers" to draft.modifiers,
                "has_an_age" to draft.hasAnAge,
                "resolved" to (draft.cost != null),
                "cost" to (draft.cost ?: 0),
                "instability" to (draft.instability?.index ?: 0),
                "flaws" to draft.instability?.flaws.orEmpty().map { it.toString() },
                "failure" to draft.failure,
                "rewards" to rewards,
                "danger" to (danger?.score ?: 0.0),
            )
            val earning = if (rewards.isEmpty()) "" else " — earns ${rewards.joinToString(", ")}"
            report.entry("book", fields) {
                "  ${draft.seed}: ${draft.pages.joinToString(" ")} — ${draft.instability ?: draft.failure}$earning"
            }
        }
        report.finish()
        return SUCCESS
    }

    private fun draftSubcommand(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("draft").then(
            Commands.argument(NAME_ARGUMENT, StringArgumentType.word())
                .executes { context -> runDraft(context, seed = context.source.level.gameTime) }
                .then(
                    Commands.argument(SEED_ARGUMENT, LongArgumentType.longArg())
                        .executes { context -> runDraft(context, LongArgumentType.getLong(context, SEED_ARGUMENT)) },
                ),
        )

    /**
     * `/age book [<kind>] [<seed>]` — a book the Art could have written, read back, and handed to whoever
     * asked if anyone did (Jonah, walk 2026-10-06): the found book itself, written as loot writes one and
     * carrying [seed], so binding it builds the Age the readout describes. From a console it is only read.
     */
    private fun runBook(context: CommandContext<CommandSourceStack>, kind: FoundBookKind, seed: Long): Int {
        val source = context.source
        val vocabulary = Vocabulary.of(source.server)
        val grammar = vocabulary.generation.grammar(kind.grammar)
        if (grammar == null) {
            source.sendFailure(
                Component.literal("This pack ships no '${kind.grammar}' grammar, so the Art writes none"),
            )
            return FAILURE
        }
        val pages = grammar.expand(Random(seed))
        source.sendSuccess({ Component.literal("${kind.key.replaceFirstChar(Char::uppercase)} book at seed $seed, ${pages.size} pages:") }, false)
        source.sendSuccess({ Component.literal("  ${pages.joinToString(" ")}") }, false)
        // Said back through the readout, so what it *means* is visible beside what it says — which is the
        // only way to judge whether a generated book is a good one.
        // A generation grammar that forgot the Age page has written something no player could bind, and
        // saying so here is the whole point of drafting against it.
        val written = vocabulary.written(pages, seed)
        val reading = if (vocabulary.spellsABook(pages)) Trace.of(written.reading, written.drawn).joinToString("\n") { "    $it" }
        else "nothing — this book has no Age page, so it is not a book"
        source.sendSuccess({ Component.literal("  reads as:\n$reading") }, false)
        // Said because an unstable book is meant to be flawed, and a coherent one is meant not to be.
        if (vocabulary.spellsABook(pages)) {
            val instability = written.resolution.instability
            source.sendSuccess({ Component.literal("  $instability") }, false)
            for (flaw in instability.flaws) source.sendSuccess({ Component.literal("    $flaw") }, false)
        }
        val player = source.player
        if (player == null) {
            source.sendSuccess({
                Component.literal("  write it with: /age write book$seed $seed ${pages.joinToString(" ")}")
            }, false)
            return SUCCESS
        }
        val book = ItemStack(AgeContent.DESCRIPTIVE_BOOK)
        FoundBook.write(book, source.server, seed, kind)
        book.set(AgeComponents.BOOK_SEED, seed)
        player.inventory.placeItemBackInInventory(book, Prediction.SERVER_ONLY)
        source.sendSuccess({ Component.literal("  handed to ${player.name.string}") }, false)
        return SUCCESS
    }

    /**
     * `/age draft <grammar> [<seed>]` — one expansion of a generation grammar, for authoring them against.
     * `/reload` picks a rewritten grammar up, so this is the whole edit loop.
     */
    private fun runDraft(context: CommandContext<CommandSourceStack>, seed: Long): Int {
        val source = context.source
        val name = StringArgumentType.getString(context, NAME_ARGUMENT)
        val vocabulary = Vocabulary.of(source.server)
        val grammar = vocabulary.generation.grammar(name)
        if (grammar == null) {
            val known = vocabulary.generation.names.joinToString(" ").ifEmpty { "none" }
            source.sendFailure(Component.literal("No generation grammar called '$name'. Known: $known"))
            return FAILURE
        }
        val produced = grammar.expand(Random(seed))
        source.sendSuccess({ Component.literal("'$name' at seed $seed, ${produced.size} terminals:") }, false)
        source.sendSuccess({ Component.literal("  ${produced.joinToString(" ")}") }, false)
        // A word grammar is meant to produce a book, so it is judged the way a book is: by what the parser
        // makes of it, not by whether the words look plausible in a row.
        if (grammar.terminals == TerminalKind.WORD) {
            val written = vocabulary.written(produced, seed)
            val reading = Trace.of(written.reading, written.drawn).joinToString("\n") { "    $it" }
            source.sendSuccess({ Component.literal("  reads as:\n$reading") }, false)
            val unplaced = written.reading.pages.filter { it.fate == Fate.Unknown || it.fate == Fate.Dangles }.map { it.written }
            if (unplaced.isNotEmpty()) {
                source.sendSuccess({
                    Component.literal("  unread: ${unplaced.joinToString(" ")}").withStyle(ChatFormatting.RED)
                }, false)
            }
        }
        return SUCCESS
    }

}
