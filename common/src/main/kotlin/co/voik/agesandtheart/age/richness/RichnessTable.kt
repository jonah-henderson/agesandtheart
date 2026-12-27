package co.voik.agesandtheart.age.richness

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.datapack.PerReload
import co.voik.agesandtheart.datapack.ResourceParsing
import co.voik.agesandtheart.location
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.server.packs.resources.ResourceManager

/** What each block is worth to [Richness], and what each way a book uses it multiplies that by — one `art/richness.json`. */
data class RichnessTable(val materials: Map<String, Material>, val uses: Uses) {

    /** One material and every block that is it, each an id or a `#tag`. */
    data class Material(val score: Double, val blocks: List<String>) {
        companion object {
            val CODEC: Codec<Material> = RecordCodecBuilder.create { instance ->
                instance.group(
                    Codec.DOUBLE.fieldOf("score").forGetter(Material::score),
                    Codec.STRING.listOf().fieldOf("blocks").forGetter(Material::blocks),
                ).apply(instance, ::Material)
            }
        }
    }

    /** What a block scored one is worth, used each way. */
    data class Uses(val ground: Double, val built: Double, val named: Double, val boosted: Double, val least: Double) {
        companion object {
            val CODEC: Codec<Uses> = RecordCodecBuilder.create { instance ->
                instance.group(
                    Codec.DOUBLE.fieldOf("ground").forGetter(Uses::ground),
                    Codec.DOUBLE.fieldOf("built").forGetter(Uses::built),
                    Codec.DOUBLE.fieldOf("named").forGetter(Uses::named),
                    Codec.DOUBLE.fieldOf("boosted").forGetter(Uses::boosted),
                    Codec.DOUBLE.fieldOf("least").forGetter(Uses::least),
                ).apply(instance, ::Uses)
            }
        }
    }

    companion object {
        /** Nothing worth anything, where no pack ships a readable table. */
        private val NONE = RichnessTable(emptyMap(), Uses(0.0, 0.0, 0.0, 0.0, 0.0))

        private val CODEC: Codec<RichnessTable> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.unboundedMap(Codec.STRING, Material.CODEC).fieldOf("materials").forGetter(RichnessTable::materials),
                Uses.CODEC.fieldOf("uses").forGetter(RichnessTable::uses),
            ).apply(instance, ::RichnessTable)
        }

        private val FILE: Identifier = "art/richness.json".location()

        private val current = PerReload { server -> load(server.resourceManager) }

        fun of(server: MinecraftServer): RichnessTable = current.of(server)

        /** The table in [resources], the last pack to ship one winning outright. Usable offline. */
        fun load(resources: ResourceManager): RichnessTable {
            val problems = mutableListOf<String>()
            val table = resources.getResourceStack(FILE).asReversed()
                .firstNotNullOfOrNull { ResourceParsing.parse(it, FILE, CODEC, problems) }
            for (problem in problems) Constants.LOG.error("Richness table: {}", problem)
            return table ?: NONE
        }
    }
}
