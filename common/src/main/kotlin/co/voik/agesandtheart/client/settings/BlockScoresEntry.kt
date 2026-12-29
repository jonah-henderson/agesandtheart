package co.voik.agesandtheart.client.settings

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.age.richness.BlockWorths
import co.voik.agesandtheart.age.richness.RichnessTable
import me.shedaniel.clothconfig2.api.AbstractConfigListEntry
import me.shedaniel.clothconfig2.api.ConfigEntryBuilder
import me.shedaniel.clothconfig2.api.Requirement
import me.shedaniel.clothconfig2.gui.entries.MultiElementListEntry
import me.shedaniel.clothconfig2.gui.entries.NestedListListEntry
import net.minecraft.client.Minecraft
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.tags.TagKey
import java.util.Optional

/**
 * What an owner scores blocks for richness, as a list that entries are added to and removed from, each a field for what is
 * scored and one for its score (Jonah, 2026-12-28). The config keeps them as the lines [BlockWorths.readLine] reads.
 */
object BlockScoresEntry {

    /** One entry while it is on the screen. Cloth writes its fields into it as the screen saves, before the list is read. */
    private class Scored(var named: String, var score: Double) {
        fun asLine(): String = "${named.trim()} = $score"
    }

    /** [setting]'s entry, showing [lines]; [requirement], where there is one, holds every part of it from being changed. */
    fun of(
        entries: ConfigEntryBuilder,
        setting: Setting,
        lines: List<String>,
        tooltip: Array<Component>,
        requirement: Requirement?,
        saving: (List<String>) -> Unit,
    ): AbstractConfigListEntry<*> = NestedListListEntry<Scored, ScoredRow>(
        setting.name,
        scoredIn(lines),
        true,
        { Optional.of(tooltip) },
        { scored -> saving(scored.map(Scored::asLine)) },
        { scoredIn((setting.default() as List<*>).filterIsInstance<String>()) },
        entries.resetButtonKey,
        true,
        false,
    ) { scored, _ -> rowFor(entries, scored, requirement) }.apply { requirement?.let(::setRequirement) }

    private fun scoredIn(lines: List<String>): List<Scored> =
        lines.mapNotNull(BlockWorths::readLine).map { (named, score) -> Scored(named, score) }

    /** The row [scored] is changed on, or an empty one, opened to be filled in, where it was just added. */
    private fun rowFor(entries: ConfigEntryBuilder, scored: Scored?, requirement: Requirement?): ScoredRow {
        val held = scored ?: Scored(named = "", score = UNTIL_SCORED)
        val block = entries.startStrField(BLOCK, held.named)
            .setDefaultValue(held.named)
            .setErrorSupplier { named -> Optional.ofNullable(if (canBeScored(named)) null else NOT_A_BLOCK) }
            .setSaveConsumer { held.named = it }
            .build()
        val score = entries.startDoubleField(SCORE, held.score)
            .setDefaultValue(held.score)
            .setMin(0.0)
            .setSaveConsumer { held.score = it }
            .build()
        if (requirement != null) listOf(block, score).forEach { it.setRequirement(requirement) }
        return ScoredRow(held, block, score, isOpen = scored == null)
    }

    /** Whether [named] is one the config would read, and on the server this machine is, one that is there to be scored. */
    private fun canBeScored(named: String): Boolean {
        val (read, _) = BlockWorths.readLine(Scored(named, UNTIL_SCORED).asLine()) ?: return false
        val server = Minecraft.getInstance().singleplayerServer ?: return true
        return exists(read, RichnessTable.of(server))
    }

    private fun exists(named: String, table: RichnessTable): Boolean {
        val id = Identifier.tryParse(named.removePrefix(BlockWorths.TAG_MARK)) ?: return false
        if (named.startsWith(BlockWorths.TAG_MARK)) return BuiltInRegistries.BLOCK.get(TagKey.create(Registries.BLOCK, id)).isPresent
        return BlockWorths.materialNamed(named, table) != null || BuiltInRegistries.BLOCK.containsKey(id)
    }

    /** An entry's two fields under a heading that says both, as they stand. */
    private class ScoredRow(
        held: Scored,
        block: AbstractConfigListEntry<String>,
        score: AbstractConfigListEntry<Double>,
        isOpen: Boolean,
    ) : MultiElementListEntry<Scored>(Component.empty(), held, listOf(block, score), isOpen) {

        // Null while Cloth's constructor runs, which may ask for the heading before there are fields to read.
        private val block: AbstractConfigListEntry<String>? = block
        private val score: AbstractConfigListEntry<Double>? = score

        override fun getFieldName(): Component {
            val named = block?.value.orEmpty()
            return if (named.isBlank()) BLOCK else Component.literal("$named = ${score?.value}")
        }
    }

    private const val UNTIL_SCORED = 1.0

    private const val KEY = "config.${Constants.MOD_ID}.richness_scores"
    private val BLOCK: Component = Component.translatable("$KEY.block")
    private val SCORE: Component = Component.translatable("$KEY.score")
    private val NOT_A_BLOCK: Component = Component.translatable("$KEY.not_a_block")
}
