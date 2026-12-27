package co.voik.agesandtheart.age.richness

import net.minecraft.resources.Identifier

/** What [block] counts as and is worth: every block of one material is the same thing, and a block of none is itself. */
data class Worth(val counted: String, val score: Double)

/**
 * What every block is worth on this server: the pack's materials, and over them what an owner scored in the
 * configuration, a block by its id before a tag before a whole material. [isTagged] says whether a block carries a tag.
 */
class BlockWorths(
    private val table: RichnessTable,
    private val scored: Map<String, Double> = emptyMap(),
    private val isTagged: (block: Identifier, tag: Identifier) -> Boolean = { _, _ -> false },
) {
    fun of(block: Identifier): Worth {
        val material = table.materials.entries.firstOrNull { (_, material) -> material.blocks.any { block.isNamedBy(it) } }
        val ofItself = scored[block.toString()]
        val ofATag = scored.entries.firstOrNull { (named, _) -> named.startsWith(TAG_MARK) && block.isNamedBy(named) }?.value
        val ofItsMaterial = material?.let { scored[it.key] ?: it.value.score }
        return Worth(material?.key ?: block.toString(), ofItself ?: ofATag ?: ofItsMaterial ?: NOTHING)
    }

    private fun Identifier.isNamedBy(named: String): Boolean {
        if (!named.startsWith(TAG_MARK)) return named == toString()
        val tag = Identifier.tryParse(named.removePrefix(TAG_MARK)) ?: return false
        return isTagged(this, tag)
    }

    companion object {
        const val TAG_MARK = "#"
        private const val SETS = "="
        private const val NOTHING = 0.0

        /** One configured line, `somemod:rare_ore = 500`, as what it names and its score, or null where it is not one. */
        fun readLine(line: String): Pair<String, Double>? {
            val named = line.substringBeforeLast(SETS, missingDelimiterValue = "").trim()
            val score = line.substringAfterLast(SETS).trim().toDoubleOrNull() ?: return null
            val isALine = Identifier.tryParse(named.removePrefix(TAG_MARK)) != null && named.isNotEmpty()
            return if (isALine && score.isFinite() && score >= NOTHING) named to score else null
        }

        /**
         * What [lines] score, by what each names. A material may be spelled as a block of vanilla's that does not exist
         * (`minecraft:iron`), which [table]'s material of that name is.
         */
        fun read(lines: List<String>, table: RichnessTable): Map<String, Double> = lines.mapNotNull(::readLine).toMap()
            .mapKeys { (named, _) -> named.removePrefix("minecraft:").takeIf { it in table.materials } ?: named }
    }
}
