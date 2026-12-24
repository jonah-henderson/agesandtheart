package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.worldgen.field.SeaFill
import co.voik.agesandtheart.worldgen.field.RegionMap
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.Identifier
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.roundToInt

/**
 * What fills the space the shape leaves — a sea of something, or nothing at all.
 *
 * An open catalogue (world model §2): a sea *is* a block, so this holds a registry id rather than an
 * enumeration, and any block in the pack resolves to a sea with no per-mod work.
 *
 * The aspect chooses the substance only; the height comes from the [Terrain], which is what lets any sea
 * be poured over any terrain and land at a sensible level. [DEPTH] is the writer's one lever over it.
 */
data class Sea(override val id: Identifier) : RegistryReference {
    override val aspect = Aspect.SEA

    override val registry = Registries.BLOCK

    /**
     * A sea of air is the shape standing in open air, with no height to steer. Answered from the id rather
     * than by resolving the block, so it needs no booted Minecraft — a recipe check and a datapack loader
     * both reach it without a game running.
     */
    val isEmpty: Boolean get() = id in EMPTY_IDS

    /**
     * What this sea is made of; air for a sea of nothing. A block the pack does not have resolves to air,
     * loudly — that is a content problem, and refusing to open the world over it would be worse.
     */
    fun substance(): BlockState = BuiltInRegistries.BLOCK.getOptional(Materials.laidAs(id))
        .map { block -> block.defaultBlockState() }
        .orElseGet {
            Constants.LOG.warn("An Age names '{}' as its sea, which no block in this pack is", id)
            Blocks.AIR.defaultBlockState()
        }

    /**
     * This sea poured to [waterline], the height being the terrain's to declare. A null waterline is a
     * shape standing in open air, and then nothing is filled whatever is named here.
     */
    fun over(waterline: Int?, options: Options, seed: Long): SeaFill {
        if (waterline == null || isEmpty) return SeaFill.NONE
        return SeaFill.of(substance(), level = waterline + raiseOverOurRock(options, seed))
    }

    companion object {
        /**
         * The three the mod refers to by name. Spelled out rather than read from [Blocks], which
         * initialises a large slice of the game — a `Sea` must be constructible without a booted Minecraft.
         */
        val NONE = Sea(Identifier.withDefaultNamespace("air"))

        /** Every way the game spells nothing, all of which mean a shape standing in open air. */
        private val EMPTY_IDS = setOf("air", "cave_air", "void_air")
            .map(Identifier::withDefaultNamespace)
            .toSet()

        /** An ordinary sea. */
        val WATER = Sea(Identifier.withDefaultNamespace("water"))

        /** A sea of lava — survivable only from a distance. */
        val LAVA = Sea(Identifier.withDefaultNamespace("lava"))

        /** Plasma's (design §7.1.2): it consumes everything at its level and under it, and burns what is near. */
        val PLASMA = Sea(Identifier.fromNamespaceAndPath(Constants.MOD_ID, "plasma"))

        /**
         * Names for "no sea at all", the one value an id cannot spell for itself — every other sea is
         * written as a block and arrives through [named] unaided.
         */
        private val NAMES_FOR_NOTHING: Map<String, Sea> = mapOf("none" to NONE, "void" to NONE)

        /**
         * The sea a recipe means by [key] — a registry id, or one of the words for having none. Null only
         * for a key that is neither, which is malformed rather than missing content.
         */
        fun named(key: String): Sea? =
            NAMES_FOR_NOTHING[key] ?: Identifier.tryParse(key)?.let(::Sea)

        /**
         * Several seas poured, each filling its own territory of [map]. The substance divides on the sea's
         * map and the height on the terrain's: [waterline] is the Age's one number, and [waterlines] each
         * terrain territory's own on [terrainMap], null where that landform has no sea. Where those differ
         * the fill keeps them apart with a wall. A sea of nothing contributes air, leaving genuine open space
         * on one side of the seam.
         */
        fun pour(
            seas: List<Sea>,
            waterline: Int?,
            options: Options,
            map: RegionMap,
            seed: Long,
            waterlines: List<Int?> = listOf(waterline),
            terrainMap: RegionMap = RegionMap.whole(),
        ): SeaFill {
            if (waterline == null || seas.all { it.isEmpty }) return SeaFill.NONE
            val shift = raiseOverOurRock(options, seed)
            val levels = waterlines.map { it?.plus(shift) ?: SeaFill.NO_SEA }
            return SeaFill(
                seas.map { it.substance() },
                waterline + shift,
                map,
                territories = SeaFill.Territories(terrainMap, levels).takeIf { levels.distinct().size > 1 },
            )
        }

        /**
         * How far the sea stands above or below the level the terrain left it.
         *
         * **The aspect's own**, though a sea of nothing has no level worth raising: air can hold a depth
         * perfectly well, and the result is simply invisible. A word that wants a *deep* sea and not an empty
         * one says so by pushing the `empty` tag away.
         */
        /**
         * How much of the sea is bubbles of held air — `porous sea` ([co.voik.agesandtheart.worldgen.SeaBubbles]). Only
         * an aimed word turns it.
         */
        val POROSITY = Parameter.ranged(
            "porosity",
            help = "How much of the sea is bubbles of air held in the water.",
            landmarks = listOf(
                Parameter.Landmark(-1.0, "whole"),
                Parameter.Landmark(0.0, "whole"),
                Parameter.Landmark(1.0, "an eighth bubbles"),
            ),
        ).onlyWhenAimed()

        val DEPTH = Parameter.ranged(
            "depth",
            help = "How far above or below its usual level the sea stands.",
            landmarks = listOf(
                Parameter.Landmark(-1.0, "96 blocks down — drained to the basins"),
                Parameter.Landmark(-0.5, "12 down"),
                Parameter.Landmark(0.0, "its usual level"),
                Parameter.Landmark(0.5, "12 up"),
                Parameter.Landmark(1.0, "96 blocks up — an abyss over drowned land"),
            ),
        )

        /**
         * Whether the sea climbs while somebody is in the Age, as a deluge's does, with none of the deluge's rain:
         * `rising sea`. It climbs as far and as fast as an unwritten deluge's, and is the deluge's where both are written.
         */
        val CLIMBING = Parameter.flag("climbing", help = "Whether the sea climbs, without the rain a deluge brings.")

        /**
         * How far the ends of the range reach — see [depthShift] for why this is not the whole story.
         *
         * **96 rather than the 12 this used to be**, because design §7.1.2's deep sea needs a water column
         * past what deep water insists on (`DeepWater.DEEPEST_VANILLA_SEA`) and a twelve-block nudge
         * cannot get near it. The old constant's comment — "enough to redraw a coastline without drowning
         * or stranding what the terrain built" — was right about what the *middle* of this range is for,
         * and the curve below is what keeps it true there.
         */
        private const val DEEPEST_SHIFT = 96

        /**
         * The steer, curved so one parameter can do two jobs.
         *
         * **Cubic, and the exponent is chosen rather than picked**: it puts `±0.5` at ±12 blocks *exactly*
         * — the whole of what this lever used to be, landmark and all — while `±1.0` reaches ±96 and can
         * drown or drain a world. So the fine coastal trim survives in the middle of the range where every
         * word that wants a nudge sits, and only a word reaching for an end gets an abyss.
         *
         * Nothing quantises on the way in: [Options.steer] draws uniformly inside whatever span the word
         * wrote, so a curve here costs nothing anywhere else.
         */
        fun depthShift(options: Options, seed: Long): Int {
            val depth = options.steer(DEPTH, seed) ?: return AS_THE_TERRAIN_LEFT_IT
            val share = depth / Span.NATURAL_MOST
            return (share * share * share * DEEPEST_SHIFT).roundToInt()
        }

        private const val AS_THE_TERRAIN_LEFT_IT = 0

        /**
         * Whether [seas] are water, every one of them that pours anything — what a deluge raises and an abyss is made
         * of (Jonah, 2026-10-19). A deluge of lava wants rain of its own first, so until then a sea of anything else,
         * or of water and something else, has neither.
         */
        fun areWater(seas: List<Sea>): Boolean {
            val poured = seas.filterNot(Sea::isEmpty)
            return poured.isNotEmpty() && poured.all { it == WATER }
        }

        /** The least raise `deep` writes (`art/word/deep.json`, 0.85 on the cubic), in blocks over the terrain's waterline. */
        const val ABYSSAL_RAISE = 59

        /** Whether a deep sea is as it was before generator 32. Set on every Age with a depth written before then. */
        val FORMER_DEPTHS = Parameter.flag(
            "former_depths",
            help = "Whether a deep sea stands only as far up as its depth drew, over land with a sea of its own, and has no trenches.",
        )

        /**
         * How far over its landforms a deep sea stands, on a rock of ours: [DEEP_RAISE] however much of the dial it was
         * written at, so that every one puts its sea floor in the abyss (`:common:abyss`).
         */
        fun raiseOverOurRock(options: Options, seed: Long): Int {
            val written = depthShift(options, seed)
            return if (isDeep(options, seed)) maxOf(written, DEEP_RAISE) else written
        }

        /** Whether a sea is written deep enough to be made one: an abyss under it, a sea in land that has none, and trenches in its floor. */
        fun isDeep(options: Options, seed: Long): Boolean =
            depthShift(options, seed) >= ABYSSAL_RAISE && !options.isTrue(FORMER_DEPTHS)

        private const val DEEP_RAISE = 90

        /**
         * The raise a book's depth puts on vanilla's own sea, which is less than on a rock of ours: vanilla's land is
         * low and wide, and the whole of `deep`'s raise left 2% of it standing. Two thirds of it puts `deep` at +40 to
         * +61, which leaves 7% to 2% of vanilla's land as islands (`:common:vanillasea`). A lowered sea is as written.
         */
        fun raiseOnVanillasRock(shift: Int): Int =
            if (shift > 0) (shift * VANILLAS_SHARE_OF_A_RAISE).roundToInt() else shift

        private const val VANILLAS_LEAST_ABYSSAL_RAISE = 40

        private const val VANILLAS_SHARE_OF_A_RAISE = VANILLAS_LEAST_ABYSSAL_RAISE.toDouble() / ABYSSAL_RAISE
    }
}
