package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.location
import co.voik.agesandtheart.worldgen.structure.StructureDensity
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement
import net.minecraft.core.Holder
import net.minecraft.core.HolderLookup
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.Identifier
import net.minecraft.server.MinecraftServer
import net.minecraft.tags.TagKey
import net.minecraft.world.level.levelgen.structure.BuiltinStructureSets
import net.minecraft.world.level.levelgen.structure.StructureSet as VanillaStructureSet

/**
 * What may be built here — **whatever vanilla would**, until a sentence says otherwise.
 *
 * No preset, for the same reason biomes have none: an Age does not pick one of two ways to be inhabited,
 * it starts from what the game builds and a sentence adjusts it. [BUILT] is where the writing happens,
 * naming a set asks for it, a rung says how many, and `only`/`except` are what trim.
 *
 * **That baseline is a behaviour change, made deliberately** (Jonah, 2026-08-04): habitation used to be
 * opt-in through a readiness prior on a `vanilla` preset, so an Age nobody spoke to about building was
 * usually empty. Now it is furnished by default and `untouched` is what empties it. Habitability (§7.6)
 * is expected to take the question back and change this again; what it needs first is a baseline that
 * does not depend on a draw.
 *
 * Naming a set is not the same as placing it: the generator's state builder drops any set whose structures
 * want a biome this Age cannot produce.
 */
object Structures {

    /**
     * Whether a village is its abandoned self — cobwebs, broken glass, zombie villagers. Held member by member, so
     * `deserted villages` abandons them; vanilla keeps abandoned pieces for villages and for nothing else.
     */
    val ABANDONED = Parameter.flag("abandoned", help = "Whether villages are found abandoned.")
        .perMember(MemberHonouring { member, _ -> member.key == VILLAGES })

    /**
     * Whether what the Age builds may stand in any biome and at any height — a taiga village on the plains, a trail
     * ruin out of the ground, an ancient city in the open — `incongruous structures`.
     */
    val INCONGRUOUS = Parameter.flag("incongruous", help = "Whether structures may stand in any biome and at any height.")

    /** Whether an incongruous Age's jigsaws are started at their drawn height, as before they were built and moved whole. */
    val FORMER_INCONGRUOUS_HEIGHTS = Parameter.flag(
        "former_incongruous_heights",
        help = "Whether jigsaws are started at their drawn height, as before they were built on the surface and moved whole.",
    )

    /**
     * How far from its own biomes a structure may stand — `varied structures`: in the biomes of a climate like its own
     * as well, a mansion in any cool forest, short of `incongruous` anywhere (`generation/LooserHomes`).
     */
    val VARIETY = Parameter.ranged(
        "variety",
        help = "How far from its own biomes a structure may stand.",
        landmarks = listOf(
            Parameter.Landmark(0.0, "only its own biomes", isVanilla = true),
            Parameter.Landmark(1.0, "any biome of a climate like its own"),
        ),
    )

    /**
     * The block a structure is built of in place of its own commonest one — `nether_bricks structures`,
     * `nether_bricks villages`. Shares its name with the surface's, since a block word sets that name.
     */
    val MATERIAL = Parameter.material("material", help = "The block the structures are built of.").perMember()

    /** Whether every whole block of what is built is [MATERIAL], and not its commonest alone: `all stone villages`. */
    val WHOLLY = Parameter.flag("wholly", help = "Whether the structures are built of their material throughout.").perMember()

    /**
     * How far apart what is built stands — `sparse villages` set wide and evenly apart, `clustered villages` close and
     * as near as they like to one another (R3, Jonah). Held member by member, as a structure set's own grid.
     */
    val SPACING = Parameter.ranged(
        "spacing",
        help = "How far apart the structures stand.",
        landmarks = listOf(
            Parameter.Landmark(-1.0, "huddled together"),
            Parameter.Landmark(0.0, "as vanilla spaces them", isVanilla = true),
            Parameter.Landmark(1.0, "far and evenly apart"),
        ),
    ).perMember()

    /**
     * How far a jigsaw structure sprawls — its depth in pieces, never the structure scaled (R4, Jonah) — so only a set
     * building by jigsaw honours it, and only an aimed word turns it: `colossal villages`, never a `colossal age`'s.
     */
    val SIZE = Parameter.ranged(
        "size",
        help = "How far a village, bastion, trial chamber or other jigsaw structure sprawls.",
        landmarks = listOf(
            Parameter.Landmark(-1.0, "half as many pieces deep"),
            Parameter.Landmark(0.0, "as vanilla lays it", isVanilla = true),
            Parameter.Landmark(1.0, "twice as many pieces deep"),
        ),
    ).perMember(MemberHonouring { member, registries -> buildsByJigsaw(member.key, registries) }).onlyWhenAimed()

    private fun buildsByJigsaw(set: String, registries: HolderLookup.Provider): Boolean {
        val id = Identifier.tryParse(set) ?: return false
        val found = registries.lookupOrThrow(Registries.STRUCTURE_SET).get(ResourceKey.create(Registries.STRUCTURE_SET, id))
        return found.map { it.value().structures().any { entry -> entry.structure().value() is JigsawStructure } }.orElse(false)
    }

    /**
     * How high a jigsaw structure stands against the ground: under it below nought, as deep as forty blocks at the
     * whole of it and patchily where shallow — and over it above, twenty-four up to sixty-four. Only a set building by jigsaw honours it (see
     * [co.voik.agesandtheart.generation.StructureHeights]), and only an aimed word turns it, so a `buried` Age buries
     * its features and leaves its villages standing.
     */
    val HEIGHT = Parameter.ranged(
        "height",
        help = "How far under or over the ground a village or other jigsaw structure stands.",
        landmarks = listOf(
            Parameter.Landmark(-1.0, "buried forty blocks down"),
            Parameter.Landmark(-0.05, "now and then a block or two sunk"),
            Parameter.Landmark(0.0, "where vanilla stands them", isVanilla = true),
            Parameter.Landmark(1.0, "high over the ground"),
        ),
    ).perMember(MemberHonouring { member, registries -> buildsByJigsaw(member.key, registries) }).onlyWhenAimed()

    /**
     * How far what is built has crumbled — `eroded villages` (R5, Jonah) — up to two blocks in five gone, never what
     * holds something. Only an aimed word turns it, so an eroded Age leaves its structures whole.
     */
    val CRUMBLE = Parameter.ranged(
        "crumble",
        help = "How far the structures have crumbled away.",
        landmarks = listOf(
            Parameter.Landmark(-1.0, "whole"),
            Parameter.Landmark(0.0, "whole"),
            Parameter.Landmark(1.0, "two blocks in five gone"),
        ),
    ).perMember().onlyWhenAimed()

    /**
     * Whether what is built has burned — `ashen structures` (R5, Jonah): logs gone to basalt, wood to blackstone where
     * blackstone has the shape, and the rest of what burns gone. Only an aimed word turns it.
     */
    val CHARRED = Parameter.flag("charred", help = "Whether the structures have burned.").perMember().onlyWhenAimed()

    /**
     * How much of what is built is round holes — `porous villages` — through walls and floors, never through what holds
     * something. Only an aimed word turns it.
     */
    val POROSITY = Parameter.ranged(
        "porosity",
        help = "How much of what is built is round holes.",
        landmarks = listOf(
            Parameter.Landmark(-1.0, "whole"),
            Parameter.Landmark(0.0, "whole"),
            Parameter.Landmark(1.0, "a third holes"),
        ),
    ).perMember().onlyWhenAimed()

    /** The structure set vanilla's villages are, which is what [ABANDONED] is asked of. */
    const val VILLAGES = "minecraft:villages"

    /** Every Age has these, whatever its sentence said — see [escapeHatch]. */
    private val STAR_FISSURE: Identifier = "star_fissure".location()

    /**
     * **Built here rather than shipped as a `structure_set`, and that is not a style choice.** A structure
     * set in the registry applies to *every* dimension whose generator does not name its own — so shipping
     * one tore star fissures across the player's overworld and handed them a free teleport home from it.
     * Walked, found at 422 blocks from spawn, and this is the fix.
     *
     * A direct holder no registry has heard of is exactly what `StructureDensity` already produces and what
     * `AgeChunkGenerator.createState` branches on, so an Age takes it and nothing else can.
     */
    private val FISSURE_PLACEMENT = RandomSpreadStructurePlacement(
        FISSURES_APART,
        FISSURES_NO_CLOSER,
        RandomSpreadType.LINEAR,
        FISSURE_SALT,
    )

    /** Rare enough to be a find, close enough to be a promise — about seven hundred blocks apart. */
    private const val FISSURES_APART = 48
    private const val FISSURES_NO_CLOSER = 20
    private const val FISSURE_SALT = 90210

    /**
     * The sets vanilla may consider here, steered by whatever the sentence said. Three steps, ordered so
     * the outcome is independent of the writer's word order: `only` (or [Pool.NOTHING]) drops the base,
     * everything named joins at its density, then `except` strikes out.
     */
    fun structureSets(
        server: MinecraftServer,
        options: Options,
        standing: List<ResourceKey<VanillaStructureSet>> = OVERWORLD_STRUCTURE_SETS,
        /**
         * What the *world* asks for more of, by set id and by how many times as often — the abyss wanting
         * wrecks on its floor, and anything later with the same shape of claim.
         *
         * **Applied only where the writer said nothing about that set**, which is the precedence that
         * matters: a sentence naming a density is a person deciding, and a rule derived from the shape of
         * the world must not talk over one.
         */
        thickened: Map<Identifier, Double> = emptyMap(),
        /**
         * Whether to leave [BUILT_UNDERGROUND] out of [standing] — for an Age with no ground beneath some of
         * its land, where a set built at a fixed depth would hang in the void. A set the writer names is
         * still built; the pen never refuses.
         */
        withoutWhatIsBuiltUnderground: Boolean = false,
        /** What draws where in its span a set's [SPACING] falls, so an Age rebuilds the same. */
        salt: Long = 0L,
    ): List<Holder<VanillaStructureSet>> {
        val sets = server.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET)
        val asked = options.skewOn(BUILT)
        val seated = LinkedHashMap<Identifier, Holder<VanillaStructureSet>>()
        // Sets a writer named, which [thickened] may not talk over.
        val spokenFor = HashSet<Identifier>()
        if (!asked.startsFromNothing) {
            for (key in standing) {
                val set = sets.get(key).orElse(null) ?: continue
                if (withoutWhatIsBuiltUnderground && set.`is`(BUILT_UNDERGROUND)) continue
                seated[key.identifier()] = set
            }
        }
        for (claim in asked.wanted) {
            val named = claim.id ?: continue
            if (named == STAR_FISSURE) continue
            // **A description only reweighs what is built here already** — see [Claim.onlyWhereItGrows].
            if (claim.onlyWhereItGrows && named !in seated) continue
            val found = sets.get(ResourceKey.create(Registries.STRUCTURE_SET, named)).orElse(null)
            if (found == null) {
                Constants.LOG.warn("An Age asked to build '{}', which is no structure set in this pack", named)
                continue
            }
            seated[named] = StructureDensity.applied(server, found, claim.density)
            spokenFor += named
        }
        for ((id, factor) in thickened) {
            if (id in spokenFor) continue
            seated[id]?.let { seated[id] = StructureDensity.applied(server, it, factor) }
        }
        for (struck in asked.struck) {
            Identifier.tryParse(struck)?.let(seated::remove)
        }
        for ((id, set) in seated) {
            val apart = options.steer(SPACING, salt, member = id.toString()) ?: continue
            seated[id] = StructureDensity.spaced(server, set, apart)
        }
        val isSealed = STAR_FISSURE.toString() in asked.struck
        val fissures = asked.wanted.firstOrNull { it.id == STAR_FISSURE }?.density
        return seated.values.toList() + if (isSealed) emptyList() else escapeHatch(server, fissures)
    }

    /**
     * The star fissures, added **after everything a writer said** and never removed by it (design §7.8).
     *
     * This looks like a special case and is the opposite of one: `only`, `except` and `nothing` all reach
     * this list, so a sentence saying "no structures" would otherwise delete the one way out of the Age it
     * was describing. An escape hatch a writer can accidentally close is not an escape hatch, and closing it
     * *deliberately* is a late-game word rather than a side effect of saying something about villages.
     *
     * Not `seated`: only `star_fissure` reaches it, a late-game word (Jonah, 2026-11-11). `no star_fissure` seals the
     * Age, and a rung on it (`teeming star_fissure`) makes them [density] times as common, as on any set.
     */
    private fun escapeHatch(server: MinecraftServer, density: Double?): List<Holder<VanillaStructureSet>> {
        val structures = server.registryAccess().lookupOrThrow(Registries.STRUCTURE)
        val key = ResourceKey.create(Registries.STRUCTURE, STAR_FISSURE)
        val tear = structures.get(key).orElse(null)
        if (tear == null) {
            Constants.LOG.error("The pack ships no '{}', so this Age has no way out of it", STAR_FISSURE)
            return emptyList()
        }
        val hatch = Holder.direct(VanillaStructureSet(tear, FISSURE_PLACEMENT))
        return listOf(density?.let { StructureDensity.applied(server, hatch, it) } ?: hatch)
    }

    /**
     * What is built here — populative, with `only`/`except` to narrow and a rung to say how many
     * (§3.2, [Claim]). Its values are structure *sets*. Named `built` to avoid `structures.structures`.
     *
     * A mention is worth the **ordinary** amount of a set, unlike a biome's: a set is opt-in, so naming
     * one asks for a thing that was not there rather than for more of a thing that was. And it may be
     * emptied, a world nobody ever built in being a world (`leastKept`), where every column must have
     * some biome whatever a word thinks of it.
     */
    /** Sets vanilla builds deep in the rock at fixed heights — `#agesandtheart:built_underground`. */
    val BUILT_UNDERGROUND: TagKey<VanillaStructureSet> = TagKey.create(Registries.STRUCTURE_SET, "built_underground".location())

    val BUILT = Pool(
        "built",
        // `built=nothing` drops the base whatever vanilla adds to it later, and a word striking out every
        // set the Art can reach resolves to it rather than to a list of exclusions as long as the pack.
        emptiedBy = Pool.NOTHING,
        help = "Which structures are built here.",
    )

    /** The pack's own set the overworld builds, and so an Age as well. */
    private val LOST_LIBRARIES: ResourceKey<VanillaStructureSet> =
        ResourceKey.create(Registries.STRUCTURE_SET, "lost_library".location())

    /**
     * The base an Age starts from: what the overworld builds. Nether and end sets are left out because no
     * overworld biome could admit them — an Age reaches them by naming them *and* the biomes that would have them.
     */
    val OVERWORLD_STRUCTURE_SETS = listOf(
        BuiltinStructureSets.VILLAGES,
        BuiltinStructureSets.DESERT_PYRAMIDS,
        BuiltinStructureSets.IGLOOS,
        BuiltinStructureSets.JUNGLE_TEMPLES,
        BuiltinStructureSets.SWAMP_HUTS,
        BuiltinStructureSets.PILLAGER_OUTPOSTS,
        BuiltinStructureSets.OCEAN_MONUMENTS,
        BuiltinStructureSets.WOODLAND_MANSIONS,
        BuiltinStructureSets.BURIED_TREASURES,
        BuiltinStructureSets.MINESHAFTS,
        BuiltinStructureSets.RUINED_PORTALS,
        BuiltinStructureSets.SHIPWRECKS,
        BuiltinStructureSets.OCEAN_RUINS,
        BuiltinStructureSets.ANCIENT_CITIES,
        BuiltinStructureSets.STRONGHOLDS,
        BuiltinStructureSets.TRAIL_RUINS,
        BuiltinStructureSets.TRIAL_CHAMBERS,
        LOST_LIBRARIES,
    )
}
