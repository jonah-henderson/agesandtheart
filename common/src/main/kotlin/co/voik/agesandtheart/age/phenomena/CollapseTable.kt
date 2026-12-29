package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.age.Ladder
import co.voik.agesandtheart.age.Manifestation
import co.voik.agesandtheart.age.SpendingSetting
import co.voik.agesandtheart.datapack.PerReload
import co.voik.agesandtheart.datapack.ResourceParsing
import co.voik.agesandtheart.location
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.server.MinecraftServer
import net.minecraft.server.packs.resources.ResourceManager

/**
 * What a collapsing Age's phenomena bring once they can get no worse — **datapack content** (`art/collapse.json`).
 *
 * [brings] is by what the Age rolled, each with what it may bring in order.
 */
data class CollapseTable(private val brings: Map<Manifestation, List<Manifestation>>) {

    /**
     * What [rolled] brings into an Age of [setting]: for each, the first on its list the Age has not [already] and
     * could show, by its ladder in [ladders].
     */
    fun broughtBy(
        rolled: Set<Manifestation>,
        already: Set<Manifestation>,
        setting: SpendingSetting,
        ladders: Map<Manifestation, Ladder>,
    ): Set<Manifestation> {
        fun ladderOf(manifestation: Manifestation) = ladders[manifestation] ?: Ladder.ordinaryFor(manifestation)
        val brought = mutableSetOf<Manifestation>()
        fun canCome(manifestation: Manifestation): Boolean {
            val here = already + brought
            val isKeptOut = here.any { it in ladderOf(manifestation).excludes || manifestation in ladderOf(it).excludes }
            return manifestation !in here && !isKeptOut && setting.has.containsAll(ladderOf(manifestation).needs)
        }
        for (one in rolled) brings[one]?.firstOrNull(::canCome)?.let(brought::add)
        return brought
    }

    companion object {
        private val NOTHING = CollapseTable(emptyMap())

        val CODEC: Codec<CollapseTable> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.unboundedMap(Manifestation.CODEC, Manifestation.CODEC.listOf()).fieldOf("brings").forGetter(CollapseTable::brings),
            ).apply(instance, ::CollapseTable)
        }

        private val FILE = "art/collapse.json".location()

        private val current = PerReload { server -> load(server.resourceManager) }

        fun of(server: MinecraftServer): CollapseTable = current.of(server)

        /** The table in [resources], or one that brings nothing where there is none that reads. Usable offline. */
        fun load(resources: ResourceManager): CollapseTable {
            val resource = resources.getResource(FILE).orElse(null) ?: return NOTHING
            val problems = mutableListOf<String>()
            val table = ResourceParsing.parse(resource, FILE, CODEC, problems) ?: NOTHING
            for (unread in table.brings.values.flatten().toSet() - Escalation.CLIMBS) {
                problems += "$FILE brings ${unread.key}, which does not climb with a collapse, so it never comes"
            }
            for (problem in problems) Constants.LOG.warn("Collapse table: {}", problem)
            return CollapseTable(table.brings.mapValues { (_, brought) -> brought.filter { it in Escalation.CLIMBS } })
        }
    }
}
