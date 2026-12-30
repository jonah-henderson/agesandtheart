package co.voik.agesandtheart.generation

import co.voik.agesandtheart.age.cataclysm.Cataclysms
import co.voik.agesandtheart.age.cataclysm.Scorch
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.LightLayer
import co.voik.agesandtheart.worldgen.SeaBubbles
import co.voik.agesandtheart.worldgen.SurfacePits
import co.voik.agesandtheart.worldgen.Perforation
import net.minecraft.world.level.levelgen.structure.Structure
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.EntityType
import co.voik.agesandtheart.worldgen.DeepWrecks
import co.voik.agesandtheart.worldgen.Sastrugi
import net.minecraft.world.level.LevelReader
import co.voik.agesandtheart.age.aspect.Rung
import co.voik.agesandtheart.age.aspect.TreeFoliage
import co.voik.agesandtheart.age.consequence.StrangeGround
import co.voik.agesandtheart.worldgen.feature.FreeForAll
import co.voik.agesandtheart.worldgen.Dislocation
import co.voik.agesandtheart.worldgen.AgeNoiseChunk
import co.voik.agesandtheart.worldgen.DislocatedNoiseChunk
import co.voik.agesandtheart.age.aspect.Features
import co.voik.agesandtheart.age.aspect.Spawns
import co.voik.agesandtheart.age.phenomena.Deluge
import co.voik.agesandtheart.content.DeepWater
import co.voik.agesandtheart.content.PlasmaSea
import co.voik.agesandtheart.worldgen.field.SeaFill
import co.voik.agesandtheart.worldgen.field.Spans
import co.voik.agesandtheart.worldgen.field.SurfacingStrategy
import co.voik.agesandtheart.worldgen.field.RegionMap
import co.voik.agesandtheart.worldgen.feature.FlagTrees
import co.voik.agesandtheart.worldgen.feature.LandformTerritories
import co.voik.agesandtheart.worldgen.field.TerrainFill
import co.voik.agesandtheart.worldgen.field.TerrainField
import co.voik.agesandtheart.worldgen.field.WaterTable
import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.SectionPos
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece
import net.minecraft.world.level.levelgen.structure.StructurePiece
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager
import net.minecraft.world.level.levelgen.structure.StructureSpawnOverride
import net.minecraft.world.level.levelgen.structure.StructureStart
import net.minecraft.core.RegistryAccess
import net.minecraft.core.Holder
import net.minecraft.core.HolderLookup
import java.util.concurrent.ConcurrentHashMap
import net.minecraft.world.level.levelgen.placement.PlacedFeature
import co.voik.agesandtheart.worldgen.feature.TreeKinds
import net.minecraft.core.HolderSet
import net.minecraft.core.QuartPos
import net.minecraft.core.registries.Registries
import net.minecraft.core.registries.codec.RegistryCodecs
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ColumnPos
import net.minecraft.server.level.WorldGenRegion
import net.minecraft.tags.TagKey
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.attribute.EnvironmentAttributes
import net.minecraft.world.level.LevelHeightAccessor
import net.minecraft.world.level.NoiseColumn
import net.minecraft.world.level.StructureManager
import net.minecraft.world.level.biome.BiomeManager
import net.minecraft.world.level.biome.BiomeSource
import net.minecraft.world.level.biome.Biomes
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.ChunkAccess
import net.minecraft.world.level.chunk.ChunkGenerator
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState
import net.minecraft.world.level.chunk.ProtoChunk
import net.minecraft.world.level.levelgen.Aquifer
import net.minecraft.world.level.levelgen.Beardifier
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.LegacyRandomSource
import net.minecraft.world.level.WorldGenLevel
import net.minecraft.world.level.block.Block
import co.voik.agesandtheart.age.consequence.Consequence
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator
import net.minecraft.world.level.levelgen.NoiseChunk
import net.minecraft.world.level.levelgen.WorldGenerationContext
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume
import net.minecraft.world.level.levelgen.densityfunction.DensitySampler
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext
import net.minecraft.world.level.chunk.CarvingMask
import net.minecraft.core.Direction
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import net.minecraft.tags.BlockTags
import net.minecraft.tags.FluidTags
import net.minecraft.util.Util
import co.voik.agesandtheart.worldgen.DefaultBlockOnly
import co.voik.agesandtheart.worldgen.carver.OpenGround
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction
import net.minecraft.world.level.levelgen.RandomState
import net.minecraft.world.level.levelgen.RandomSupport
import net.minecraft.world.level.levelgen.material.rule.MaterialRule
import net.minecraft.world.level.levelgen.WorldgenRandom
import net.minecraft.world.level.levelgen.blending.Blender
import net.minecraft.world.level.levelgen.carver.WorldCarver
import net.minecraft.world.level.levelgen.structure.StructureSet
import java.util.Optional
import java.util.concurrent.CompletableFuture
import java.util.stream.Stream
import net.minecraft.world.level.biome.Biome
import net.minecraft.world.level.biome.BiomeGenerationSettings
import com.google.common.base.Suppliers
import net.minecraft.world.level.biome.FeatureSorter
import net.minecraft.util.random.WeightedList
import net.minecraft.world.entity.MobCategory
import net.minecraft.world.level.biome.MobSpawnSettings
import net.minecraft.resources.Identifier
import co.voik.agesandtheart.worldgen.AgeRock
import co.voik.agesandtheart.worldgen.FieldFill
import co.voik.agesandtheart.worldgen.MoltenLining
import co.voik.agesandtheart.worldgen.Overlay
import co.voik.agesandtheart.worldgen.TerrainAdaptation
import co.voik.agesandtheart.worldgen.VerticalWindow
import co.voik.agesandtheart.worldgen.settingsFor

/**
 * The generator every composed Age runs on: **vanilla's noise generator, with four deliberate exits.**
 * Everything else — the stages, the surface system, decoration, structures, mob spawning — is inherited.
 *
 * 1. The fill, in [buildTerrain], the only irreducible one. Our shapes are *analytic*: a [TerrainField] answers
 *    `(x, z) -> Spans` where a density function answers `(x, y, z) -> double` on an interpolated cell
 *    grid, and interpolation is what rounds off a `Box`'s faces.
 * 2. [getBaseHeight] and 3. [getBaseColumn] — the same decision from two more angles. These must *agree*
 *    with the fill, since structures and features place against them. **Which is why an [Overlay] is
 *    honoured by all three and not just the fill**: a cone raised only in the fill would have vanilla put
 *    the trees and the villages on the ground *inside* it.
 * 4. The carvers, also in [buildTerrain], because an Age's carvers come from its **recipe**, not its biome. Otherwise vanilla's
 *    own algorithm, with one substitution: the source of the list.
 *
 * Not an exit: dividing the world by territory goes through a custom `RegionRule`, vanilla's own
 * registered extension point. See `notes/terrain-architecture.md` for how the stages fit together.
 */
class AgeChunkGenerator(
    private val biomes: BiomeSource,
    /** Who answers for the rock — the field tree, or vanilla's own router. See [AgeRock]. */
    val rock: AgeRock,
    private val writtenSea: SeaFill,
    private val surfaceRule: MaterialRule = SurfacingStrategy.SUPPRESSED,
    /**
     * What is cut back out of the rock, one set per carving — **and they all run**, except where a carving
     * asserting the rock is *uncut* holds the ground ([uncarvedTerritories]).
     *
     * The union is right between any two carvings that *cut* something. `solid` is the exception, carrying
     * no carvers and so being the union's identity rather than a member of it — which left "caves here,
     * solid ground there" unsayable.
     *
     * A carver is a stateful walk, so there is no column at which to ask whether it may cut; `carveOurGround`
     * asks at the walk's *origin*, the one position a walk has.
     */
    private val carvers: List<HolderSet<WorldCarver>> = listOf(HolderSet.direct()),
    /**
     * Which carving owns which ground — read by **carving and hydrology alike**, so that the caves and
     * the water standing in them belong to the same territory rather than to two maps that nearly agree.
     */
    private val underground: RegionMap = RegionMap.whole(),
    /**
     * Where water stands, **one table per carving** — hydrology divides on the same [underground] map as
     * the carving it belongs to. Empty means "a flat table at the sea's own level", derived below.
     */
    private val waterTables: List<WaterTable> = emptyList(),
    /**
     * Which structure sets this Age offers vanilla — a plain list rather than a `HolderSet`, because a
     * rescaled set ([co.voik.agesandtheart.worldgen.structure.StructureDensity]) is a *direct* holder no
     * registry has heard of, and `RegistryCodecs.homogeneousList` can only write keys.
     */
    private val structureSets: List<Holder<StructureSet>> = emptyList(),
    /**
     * Where this Age's **climate** comes from, or null for an Age that has none — which is what a
     * single-biome demo preset is. Only the climate half of the named router is taken; see
     * [co.voik.agesandtheart.worldgen.settingsFor].
     */
    private val climate: Holder<NoiseGeneratorSettings>? = null,
    /**
     * What the rock is made of — vanilla's `default_block`, per territory of the **terrain's** map. See
     * [TerrainFill] for why this is a fill rather than a surface rule.
     */
    private val fill: TerrainFill = TerrainFill.PLAIN,
    /** The band of world this Age generates into — see [VerticalWindow] for why it is per-Age. */
    private val window: VerticalWindow = VerticalWindow.DEFAULT,
    /**
     * What this Age places, as the function vanilla itself parameterises decoration with — see [Features].
     * Null leaves every biome's own list exactly as the pack wrote it.
     *
     * **Not serialised**, and it is the one input that is not. A settings function is code, where a recipe
     * holds data; the Age rebuilds it from its claims on every open, which is the same trip every other
     * aspect makes and the reason nothing here has to be a registry object.
     */
    places: ((Holder<Biome>) -> BiomeGenerationSettings)? = null,
    /**
     * What lives here, narrowing the weighted list vanilla resolved — see [Spawns]. Null leaves every
     * biome's own creatures exactly as the pack wrote them.
     *
     * **Not serialised**, like the feature policy beside it and for the same reason: a recipe holds data
     * and this is code, rebuilt from the Age's claims on every open.
     */
    private val lives: Spawns.Living? = null,
    /** What this Age lets turn up where it does not belong — see [Incongruity]. Not serialised, like [lives]. */
    val incongruity: Incongruity = Incongruity.NONE,
    /** Where a `varied structures` Age lets its structures stand, or null for their own biomes. Not serialised. */
    private val structureHomes: LooserHomes.Homes? = null,
    /** Where the book said its structures stand, or null where it did not. Not serialised, like [lives]. */
    val structurePlaces: StructurePlaces? = null,
    /** The place the book's `arrival` promises, or null where it promises none. Not serialised, like [lives]. */
    val arrivalPlace: ArrivalPlace? = null,
    /**
     * The biome vanilla's rock wears over its abyss, or null where it has none — it has one only where the book
     * asked for a deep sea, unlike a rock of ours, which has one wherever its sea is deep enough. Not serialised,
     * like [lives].
     */
    private val vanillasAbyss: Holder<Biome>? = null,
    /** Whether this Age's sea is water, which an abyss has to be — see `Sea.areWater`. Not serialised, like [lives]. */
    private val seaIsWater: Boolean = true,
    /**
     * Where the sea on vanilla's rock stands, or null where there is none: vanilla's own level moved by the book's
     * depth, or a sea laid under the End's void. Not serialised, like [lives].
     */
    private val vanillasSeaSurfaceY: Int? = null,
    /** What the book built this Age's structures of — see [StructureMaterials]. Not serialised, like [lives]. */
    private val structuresBuiltOf: StructureMaterials.Written = StructureMaterials.Written.NONE,
    /** How far each of its jigsaw structures sprawls ([JigsawSizes]). */
    private val jigsawSizes: Map<Structure, Double> = emptyMap(),
    /** How high each of its structures stands against the ground ([StructureHeights]). */
    private val structureHeights: Map<Structure, Double> = emptyMap(),
    /** What the book grew this Age's trees with in place of their leaves. Not serialised, like [lives]. */
    val treesGrownWith: TreeFoliage = TreeFoliage.NONE,
    /** How much of the rock the features build above the ground crumbles — see [CrumbledFeatures]. Not serialised. */
    private val featuresCrumbled: Double = 0.0,
    /** What the features build of rock above the ground is holed by — `porous features` — or null. */
    private val featuresHoled: Perforation? = null,
    /** The pits the ground is pocked with — `porous surface` — or null. */
    private val surfacePitted: SurfacePits? = null,
    /** The bubbles of air the sea holds — `porous sea` — or null. */
    private val seaBubbled: SeaBubbles? = null,
    /** The blocks the book banned, which no chunk of the Age is generated holding — see [BannedBlocks]. */
    private val banned: Set<Block> = emptySet(),
    /** What every solid block of the Age is laid as, or null for an Age of many. Not serialised, like [lives]. */
    private val wholly: WholeBlocks.Age? = null,
    /** Whether no new living thing may be made in this Age by anything at all — see [StruckCreatures]. */
    val nothingLives: Boolean = false,
    /** How many times its vanilla cap each spawn pass holds here, a pass left out holding vanilla's — see [SpawnCaps]. */
    val spawnCaps: Map<MobCategory, Double> = emptyMap(),
    /**
     * What this Age's instability bought (design §5.0) — **one object, because the four figures in it
     * change together or not at all**, and a generator that took them loose could be handed half an update.
     *
     * **On the generator because a chunk generated late must come out as torn as its neighbours**, which is
     * §5.4's derived-clock escape: a chunk that has never existed has no blocks to be legible from, so the
     * generator and the fast-forward read the same function rather than one of them inferring.
     *
     * Named apart from the [consequence] property it seeds, which is the mutable one: this is what was true
     * at open, and that is what is true now.
     */
    bought: Consequence = Consequence.NONE,
    /**
     * Shape of ours laid over whatever rock this Age wears — see [Overlay].
     *
     * **Only the vanilla-rock path reads it here.** A landform of ours has already folded the same object
     * into its own field tree, where it costs nothing; this is the other half of that bargain, and what
     * stops a word like `volcano` being accepted and then ignored.
     */
    val overlay: Overlay = Overlay.NONE,

    /**
     * Where vanilla's fill reads its density from somewhere else. Only for vanilla's rock: a field of ours
     * carries the same [Dislocation] inside its tree.
     */
    private val dislocation: Dislocation = Dislocation.NONE,
    /** The column the Age's landform asks a link to arrive on, or null for footing near the origin. Not serialised, like [lives]. */
    val landformArrival: ColumnPos? = null,
    /** Which landform's territory each column is in, or null for an Age of one. Not serialised, like [lives]. */
    private val landformTerritories: RegionMap? = null,
    /** The bearing the wind bends trees towards on each territory it bends them on ([FlagTrees]). Not serialised, like [lives]. */
    private val treesBentTowards: Map<Int, Double> = emptyMap(),
    /** The ridges the wind cuts the snow into, or null for none. Not serialised, like [lives]. */
    private val snowCutBy: Sastrugi? = null,
) : NoiseBasedChunkGenerator(
    biomes,
    when (rock) {
        is AgeRock.Vanillas -> rock.settings
        is AgeRock.Ours -> Holder.direct(settingsFor(writtenSea, surfaceRule, climate, fill, window, rock.landform, rock.hollows))
    },
), LandformTerritories {

    override fun territoryAt(blockX: Int, blockZ: Int): Int = landformTerritories?.memberAt(blockX, blockZ) ?: 0

    /** The bearing the wind bends a tree at a column towards, or null for none — see [FlagTrees]. */
    val windBendingTrees: ((Int, Int) -> Double?)? =
        if (treesBentTowards.isEmpty()) null else { x, z -> treesBentTowards[territoryAt(x, z)] }


    /**
     * How far under the level it was written with this Age's sea currently stands, in blocks.
     *
     * **Zero for every Age but a drowning one**, and zero again until one begins — the phenomenon carries an
     * Age *above* the sea its recipe names rather than up to it (design §5.2), so the written sea is the
     * floor and this is how far over it the water now stands.
     *
     * `var`, and volatile, for the reason [overlay] is: a generator is built once when its Age is opened
     * and lives as long as the dimension does, so anything a phenomenon changes about it has to be settable
     * afterwards. [Deluge] sets it from the Age's counter on every tick of `Happenings`.
     */
    @Volatile
    private var risenBy: Int = 0

    @Volatile
    private var standingSea: SeaFill = writtenSea

    /**
     * The sea as it stands **now** — which is the written one in every Age that is not drowning.
     *
     * Everything that generates ground reads this rather than the written sea, so a chunk made halfway
     * through a deluge comes out at the level the rest of the Age is at. That coherence is the whole reason
     * §5.4 allows the deluge a stored number at all: a chunk generated three thousand blocks out has to
     * flood to the same line as the one you are standing in, and no sampler could promise that.
     */
    val seaFill: SeaFill get() = standingSea

    /**
     * The surface of the sea as it was written, or null where the Age has none — **vanilla's rock's own sea
     * where the Age wears vanilla's rock**, which pours its sea itself and declares no waterline of ours —
     * worked out where the Age is assembled, since a rock that pours none may still have a sea laid under it.
     */
    val writtenSeaSurfaceY: Int? get() = writtenSea.surfaceY ?: vanillasSeaSurfaceY

    /** Where the sea stands now, risen by whatever has drowned the Age, or null where there is none. */
    val standingSeaSurfaceY: Int? get() = seaFill.surfaceY ?: writtenSeaSurfaceY?.plus(risenBy)

    /** What the sea is made of, or null where there is none. */
    val seaBlock: BlockState? get() = if (seaFill.surfaceY != null) seaFill.representative else vanillasSea?.takeIf { vanillasSeaSurfaceY != null }

    /** The fluid vanilla's rock pours its sea of, or null for a rock of ours or one that pours nothing. */
    private val vanillasSea: BlockState?
        get() = generatorSettings().value().defaultFluid().takeIf { rock is AgeRock.Vanillas && !it.isAir }

    /**
     * Stand the sea [blocks] over what was written.
     *
     * Cached rather than copied per call: this is read once per column of every chunk generated, and a
     * `data class` copy there would allocate through the floor.
     */
    fun standAbove(blocks: Int) {
        val wanted = blocks.coerceAtLeast(0)
        if (wanted == risenBy) return
        risenBy = wanted
        // A sea of NONE has `Int.MIN_VALUE` for a level — a sentinel, not a height — and moving a sentinel
        // is how you get an Age with a sea at minus two billion.
        standingSea = if (wanted == 0 || writtenSea.surfaceY == null) {
            writtenSea
        } else {
            writtenSea.raisedBy(wanted)
        }
    }

    /** The rock a cave system was cut out of, or null where there is none — see [AgeRock.Ours.hollows]. */
    val hollows: TerrainField? get() = (rock as? AgeRock.Ours)?.hollows

    /**
     * The preliminary surface vanilla's surface system is told at this column — read from the router as
     * `NoiseChunk` reads it, so this is the number the frozen-ocean icebergs stop at. See
     * [co.voik.agesandtheart.worldgen.PreliminarySurface].
     */
    fun preliminarySurfaceAt(worldX: Int, worldZ: Int): Int {
        // Always one of ours, and its own sampler: `routerFor` puts a `PreliminarySurface` in this slot
        // for every Age, so there is no compile context to build in order to read it.
        val surface = generatorSettings().value().noiseRouter().chunkSurfaceLevel() as DensitySampler
        return Math.floor(surface.sampleValue(SamplerContext.EMPTY_UNCACHED, worldX, 0, worldZ).toDouble()).toInt()
    }

    /** The surface the aquifer reads, which is the one vanilla's surface system reads — as vanilla's aquifer does. */
    private fun surfaceForTheAquifer(): WaterTable.SurfaceAt = WaterTable.SurfaceAt(::preliminarySurfaceAt)

    /**
     * This Age's water table over [field], built fresh for whoever asks.
     *
     * **Fresh every time, and that is not an economy to make**: the object memoises a column and tracks
     * whether the water it has just placed still has to settle, so the fill and the carving each need their
     * own and neither may share one between chunk workers.
     *
     * Spelled once because it was spelled twice, identically, in the two places that need it — six
     * arguments apiece, where one drifting in one of them would be silent.
     */
    private fun aquiferFor(randomState: RandomState, field: TerrainField) =
        WaterTable.aquiferFor(tables, field, surfaceForTheAquifer(), deepDarkIn(randomState), writtenSea, underground)

    /**
     * Whether a point lies in deep dark, which vanilla's aquifer never floods. Vanilla asks its erosion and
     * depth; our depth is our own, so this asks the biome those two would have chosen.
     */
    private fun deepDarkIn(randomState: RandomState): WaterTable.DeepDarkAt = WaterTable.DeepDarkAt { worldX, worldY, worldZ ->
        biomeSource.createUncachedResolver(randomState).getNoiseBiome(
            QuartPos.fromBlock(worldX),
            QuartPos.fromBlock(worldY),
            QuartPos.fromBlock(worldZ),
        ).`is`(Biomes.DEEP_DARK)
    }

    /**
     * What this Age's instability bought — **`var`, and volatile, because it can be rewritten under a
     * generator that already exists** (Jonah, 2026-08-09, walked: collapse reported a radius and generated
     * nothing).
     *
     * A generator is built once when its Age is opened and lives as long as the dimension does, so anything
     * captured in the constructor is what was true at *open*. `/age instability` rewrites the recipe — which every
     * report reads, and which is right on the next open — but decoration kept reading the stale copy, so an
     * Age would say it had stood a month and generate as though it were new.
     *
     * Volatile rather than read from the recipe per chunk: decoration runs on chunk-generation threads, and
     * `AgeSavedData` is a plain map on the overworld's storage that has no business being touched from one.
     * One reference written on the server thread and read on the workers is the whole of what is needed —
     * and it is one reference rather than four fields precisely so a reader cannot catch half an update.
     */
    @Volatile
    var consequence: Consequence = bought
        private set

    /** Tell a running Age that what it is has changed, so generation stops answering from the old one. */
    fun rewriteConsequence(to: Consequence) {
        consequence = to
    }

    init {
        // **The seam vanilla offers, and both halves of it.** `ChunkGenerator` takes this function in its
        // two-argument constructor; `NoiseBasedChunkGenerator` calls the one-argument form, so the fields
        // are widened and assigned here instead.
        //
        // Both, because the constructor captures the **parameter** rather than the field when it builds
        // `featuresPerStep`. Assigning only the getter moves what decoration looks up and leaves the
        // sorted list it looks up *in* built from the biome defaults — and that list is indexed by
        // identity, so a feature this Age added comes back as -1 in the middle of generation.
        val grows = if (incongruity.features) {
            FreeForAll.over(places ?: { biome -> biome.value().generationSettings }, biomeSource.possibleBiomes())
        } else {
            places
        }
        grows?.let { settings ->
            generationSettingsGetter = java.util.function.Function(settings)
            featuresPerStep = Suppliers.memoize {
                FeatureSorter.buildFeaturesPerStep(
                    biomeSource.possibleBiomes().toList(),
                    { biome -> settings(biome).features() },
                    true,
                )
            }
        }
    }

    /**
     * The creatures this Age offers vanilla, narrowed by whatever the sentence said.
     *
     * **A plain override, and the whole seam.** `super` resolves a structure's own spawn overrides before
     * the biome's, so narrowing *its* answer means one sentence covers a fortress and the open field alike
     * — and it needs no widener, unlike the feature seam beside it.
     */
    /** Every creature of every kind every biome here offers — what an `incongruous inhabitants` Age's chunks are made with. */
    private val madeAnywhere: WeightedList<MobSpawnSettings.SpawnerData> by lazy { IncongruousSpawns.madeAnywhere(offeredAnywhere) }

    /** What every biome of this Age offers, per pass — the menu everywhere in an `incongruous inhabitants` Age. */
    private val offeredAnywhere: Map<MobCategory, WeightedList<MobSpawnSettings.SpawnerData>> by lazy {
        MobCategory.entries.associateWith { IncongruousSpawns.offeredAnywhere(biomeSource.possibleBiomes(), it) }
    }

    /** Whether this Age's book asks for [type] in herds, which come where and as the farm animals do. */
    fun herds(type: EntityType<*>): Boolean = lives?.herds(BuiltInRegistries.ENTITY_TYPE.getKey(type)) == true

    /** How thickly this Age's book asks for [creature] at [at] — see [Spawns.Living.rungOf]. */
    fun rungOf(creature: Identifier, level: LevelReader, at: BlockPos): Double {
        val living = lives ?: return Rung.ORDINARY
        return living.rungOf(creature, level.getBiome(at).unwrapKey().orElse(null)?.identifier())
    }

    override fun getMobsAt(
        level: Level,
        structures: StructureManager,
        category: MobCategory,
        at: BlockPos,
    ): WeightedList<MobSpawnSettings.SpawnerData> {
        if (isDeadUnderTheSky(level, at)) return WeightedList.of()
        val offered = if (!incongruity.spawns) super.getMobsAt(level, structures, category, at) else {
            val everywhere = offeredAnywhere.getValue(category)
            structureSpawnsAt(structures, category, at)?.let { IncongruousSpawns.halfAndHalf(it, everywhere) } ?: everywhere
        }
        val living = lives ?: return offered
        // The biome off the level rather than handed in: 26.3 passes the level, which is also what
        // retired the widener line that used to reach one through the structure manager.
        val biome = level.getBiome(at)
        return living.at(
            biome.unwrapKey().orElse(null)?.identifier(),
            category,
            Spawns.Situation(
                at = at,
                skyIsOpen = skyIsOpenAt(structures, at),
                brightness = level.getMaxLocalRawBrightness(at),
            ),
            offered,
        )
    }

    /**
     * Whether [at] is out under the sky of an Age an end has struck (design §5.3): nothing new comes to the surface
     * of a dead world, by the same daylight the scorch burns by ([Scorch.IN_DAYLIGHT]). Deep enough below, life goes on.
     */
    private fun isDeadUnderTheSky(level: Level, at: BlockPos): Boolean {
        val server = level as? ServerLevel ?: return false
        val hasEnded = Ages.recipeOf(server)?.let { Cataclysms.hasEnded(server.server, it, server.gameTime) } == true
        return hasEnded && server.getBrightness(LightLayer.SKY, at) >= Scorch.IN_DAYLIGHT
    }

    /** What a structure standing at [at] spawns in place of its biome's, as vanilla resolves it, or null where none does. */
    private fun structureSpawnsAt(
        structures: StructureManager,
        category: MobCategory,
        at: BlockPos,
    ): WeightedList<MobSpawnSettings.SpawnerData>? {
        for ((structure, starts) in structures.getAllStructuresAt(at)) {
            val override = structure.spawnOverrides()[category] ?: continue
            val byPiece = override.boundingBox() == StructureSpawnOverride.BoundingBoxType.PIECE
            var holds = false
            structures.fillStartsForStructure(structure, starts) { start ->
                val inside = if (byPiece) structures.structureHasPieceAt(at, start) else start.boundingBox.isInside(at)
                if (inside) holds = true
            }
            if (holds) return override.spawns()
        }
        return null
    }

    /**
     * Whether an attempt at [at] is happening out under the sky rather than inside the rock — the gate for
     * the creatures vanilla never spawns and so never wrote a placement rule for (see `Spawning`).
     *
     * Asked of the Age's **own field** where there is one: the shape already knows where its ground stops,
     * and it is the same answer `getBaseHeight` gives a structure.
     *
     * **An Age wearing vanilla's rock asks the level instead, and must.** Answering `true` there made the
     * gate inert for every book that named no landform — which is every book the template's rock reaches —
     * so a written dragon was offered inside the rock as readily as over it. The level is the structure
     * manager's, which is the only route to one from here. Leaves are not rock, so the forest floor is open.
     */
    private fun skyIsOpenAt(structures: StructureManager, at: BlockPos): Boolean {
        rock as? AgeRock.Ours
            ?: return at.y >= structures.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.x, at.z)
        // Until the field's own answer is in, the world's surface stands in: what an Age on vanilla's rock asks.
        val highestRock = openSky.highestSolidYAt(at.x, at.z) {
            structures.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.x, at.z) - 1
        } ?: return true
        return at.y > highestRock
    }

    /**
     * The field's own answer to [skyIsOpenAt], remembered — see [OpenSkyHeights] for why the spawner needs
     * a cache of its own and why it could not be the one generation already has.
     */
    private val openSky: OpenSkyHeights by lazy { OpenSkyHeights((rock as AgeRock.Ours).field) }

    override fun codec(): MapCodec<out ChunkGenerator> = CODEC

    // A sea level of Int.MIN_VALUE means "no sea" (SeaFill.NONE); the machinery below wants a
    // real height, and for a void sea the value is inert anyway since nothing ever fills.
    private val seaLevel = writtenSea.level.coerceAtLeast(window.minY)

    /**
     * The topmost block the sea itself occupies — vanilla's own convention, where `seaLevel` is the level
     * water is poured *below*. What `DeepWater.seaAt` measures its unbroken span down from.
     */
    private val seaSurfaceY get() = seaFill.surfaceY ?: window.minY

    /**
     * The plane under which this Age's water is abyss — see `DeepWater.lineIn`.
     *
     * Below `window.minY` where the Age has no sea worth the name, which is the same as "never".
     */
    private val abyssLine get() = abyssPlane ?: (window.minY - 1)

    /**
     * The plane under which this Age's water is abyss, or null where it has none: under its sea, on a rock of ours
     * or on vanilla's where the book asked for a deep sea.
     */
    val abyssPlane: Int?
        get() {
            val mayHaveOne = (rock is AgeRock.Ours && seaIsWater) || vanillasAbyss != null
            val onVanillasRock = rock is AgeRock.Vanillas
            return if (mayHaveOne) standingSeaSurfaceY?.let { DeepWater.lineBelow(it, onVanillasRock) } else null
        }

    /**
     * Whether this column genuinely has an abyss over it — **the sea's own water standing at the line**.
     *
     * **The plane alone was not the rule, and taking it for one put deep water in ordinary Ages** (Jonah,
     * walked 2026-09-10). `abyssLine` is the waterline less eighty, which for a sea at the usual height is
     * somewhere around y=-18 — so every flooded cave below that came out abyssal, and anything waterlogged
     * down there came out holding deep water. A patch of glow lichen on a cave ceiling then poured a column
     * of it into the dark.
     *
     * The line says *where* an abyss would be and this says *whether there is one*: the sea has to reach
     * this column at that depth, which is exactly the eighty blocks of water the rule claims. It keeps the
     * walked finding it was written for — an aquifer pocket under a real sea floor is still abyss, because
     * the sea stands over that column at the line even though the pocket itself is sealed.
     */
    fun abyssReachesAt(chunk: ChunkAccess, worldX: Int, worldZ: Int): Boolean {
        val ours = rock as? AgeRock.Ours ?: return vanillasSeaReachesTheLine(chunk, worldX, worldZ)
        return isAbyssal(
            ours,
            worldX,
            worldZ,
            rockHere = ours.field.columnSpans(worldX, worldZ),
            seaFillsTheLine = {
                seaFill.fillsAt(
                    abyssLine,
                    seaFill.levelAt(worldX, worldZ),
                    seaFill.drynessAt(worldX, worldZ),
                    seaFill.wetnessAt(worldX, worldZ),
                )
            },
            biomeAtTheLine = { biomeAtTheLineIn(chunk, worldX, worldZ) },
        )
    }

    /**
     * The same question on vanilla's rock, which has no shape of ours to ask: whether the sea floor lies below the
     * line. Vanilla fills every open column under its sea level, so the sea then stands at the line, and a cave
     * sealed under rock does not count, its floor being the rock over it.
     */
    private fun vanillasSeaReachesTheLine(chunk: ChunkAccess, worldX: Int, worldZ: Int): Boolean {
        if (standingSeaSurfaceY == null) return false
        val floor = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, worldX and CHUNK_MASK, worldZ and CHUNK_MASK)
        return floor < abyssLine
    }

    /** The biome at the abyss line, off a chunk whose biomes are already laid. */
    private fun biomeAtTheLineIn(chunk: ChunkAccess, worldX: Int, worldZ: Int): Holder<Biome> =
        chunk.getNoiseBiome(QuartPos.fromBlock(worldX), QuartPos.fromBlock(abyssLine), QuartPos.fromBlock(worldZ))

    /**
     * **The one statement of whether a column is abyssal**, for the settling tick and [getBaseColumn] alike,
     * so the blocks a heightmap query is answered with are the blocks that were laid. `FieldFill` asks the
     * same three things of its own snapshot of the sea.
     *
     * The rock has to stop short of the line, the sea has to stand at it, and [abyssBelongsIn] has to agree —
     * in that order, cheapest first, which is why the last two arrive as lambdas.
     */
    private inline fun isAbyssal(
        ours: AgeRock.Ours,
        worldX: Int,
        worldZ: Int,
        rockHere: Spans,
        seaFillsTheLine: () -> Boolean,
        biomeAtTheLine: () -> Holder<Biome>,
    ): Boolean {
        if (rockHere.contains(abyssLine)) return false
        if (!seaFillsTheLine()) return false
        return abyssBelongsIn(biomeAtTheLine(), ours, worldX, worldZ)
    }

    /**
     * **Whether this column is somewhere an abyss may stand at all**, which is the question the plane and
     * the water table together could not answer.
     *
     * The plane says *where* deep water would be and the table says *whether* any stands there. Neither can
     * tell the floor of a trench from a flooded cavern — the default table is flat, so every space the shape
     * cut below the waterline is wet, and the plane is one Y for the whole Age. In an Age with caves that
     * plane slices straight through the cave system and lays a horizontal sheet of deep water across
     * everything it meets, eighty blocks under a sea that is nowhere near (Jonah, walking V3, 2026-09-11:
     * *"the caves are just playing havoc with it"*).
     *
     * Two tests, and the first is the one that does the work:
     *
     * - **The column has to be seabed.** If this Age's own ground stands *above* the waterline here, you are
     *   under land and not under sea, and nothing below you is abyss however deep it goes. This keeps the
     *   walked finding it has to keep — a sealed aquifer pocket under a real sea floor is still abyss, since
     *   the ground there is below the waterline — while refusing every cave under a hill.
     * - **And the biome has to allow it** (`#agesandtheart:no_abyss`). Weaker, and deliberately kept as the
     *   tunable half: a pack adding a cave biome should be able to keep the abyss out without touching code.
     *   Asked at the abyss line rather than at the surface, because the biome that matters is the one down
     *   where the water would be.
     *
     * A cavern of ours the sea was let into under solid rock ([AgeRock.Ours.abyssUnderRock]) needs neither.
     *
     * [biomeAtTheLine] is the biome at the abyss line. The fill and the settling tick read it off the chunk,
     * which is safe there: `BIOMES` runs before `NOISE`, so the biomes are settled by the time either asks.
     */
    private fun abyssBelongsIn(biomeAtTheLine: Holder<Biome>, ours: AgeRock.Ours, worldX: Int, worldZ: Int): Boolean {
        val isInAFloodedCavern = ours.abyssUnderRock?.columnSpans(worldX, worldZ)?.contains(abyssLine) == true
        if (isInAFloodedCavern) return true
        // **The biome first, because it is an array read and the other is a whole field tree.** This runs
        // per column of the fill, and the landform of a volcanic Age is the most expensive thing in it.
        if (biomeAtTheLine.`is`(DeepWater.NO_ABYSS)) return false
        // The land rather than the whole rock, as `getBaseHeight` reads it: a lid over a sealed Age is not
        // a sea floor, and reading it here would call every column of such an Age dry land.
        val ground = ours.landform.columnSpans(worldX, worldZ).highestSolidY
        return ground == null || ground < (seaFill.surfaceYAt(worldX, worldZ) ?: window.minY)
    }

    /**
     * The settings handed to the superclass, read back rather than kept twice — see
     * [co.voik.agesandtheart.worldgen.settingsFor]. Vanilla
     * reads the same object, so `getSeaLevel`/`getMinY`/`getGenDepth` need no overrides here.
     */
    private val generationSettings: NoiseGeneratorSettings = generatorSettings().value()

    /**
     * **Fill, then this Age's own relief, then the surface, then the carvers** — vanilla's own order with
     * one insertion, which is the whole reason this is overridden rather than inherited.
     *
     * 26.3 collapsed `fillFromNoise`, `buildSurface` and `applyCarvers` into this one call and made the
     * pipeline inside it private. The [Overlay] has to land between the fill and the surfacing: surfaced
     * after being raised, a cone comes out with the biome's own grass or snow or netherrack on it, and
     * surfaced before, it comes out as bare rock (stamp 33, walked). A feature could not do it either —
     * it may write only one chunk past its own, and it would arrive after the surface was decided.
     *
     * `doFill` and `generateCarvers` are widened for this. Reimplementing vanilla's fill was the
     * alternative and was declined: it drifts every version, and drift inside the terrain fill is
     * invisible until somebody walks it.
     */
    override fun buildTerrain(
        chunk: ChunkAccess,
        blender: Blender,
        randomState: RandomState,
        structureManager: StructureManager,
        biomeManager: BiomeManager,
        region: WorldGenRegion?,
        biomes: MutableSet<Holder<Biome>>,
    ): CompletableFuture<ChunkAccess> = CompletableFuture.supplyAsync({
        noiseChunkFor(chunk, randomState, structureManager).use { noiseChunk ->
            val ours = rock as? AgeRock.Ours
            if (ours == null) doFill(noiseChunk, chunk) else fillOurGround(ours, chunk, randomState, structureManager)
            // Only where the rock is vanilla's: an Age of ours folds its overlay into the field tree, and lays its
            // own rock mingled as it fills.
            if (ours == null) {
                layOverlayInto(chunk, noiseChunk.aquifer() as? OverlaidWaterTable)
                mingleVanillasRockIn(chunk)
            }
            val empty = emptyColumnsOf(chunk)
            randomState.surfaceSystem().buildSurface(
                randomState,
                biomeManager,
                WorldGenerationContext(this, chunk.heightAccessorForGeneration),
                chunk,
                noiseChunk,
                DefaultBlockOnly(surfacedBy, chunk, generationSettings.defaultBlock.block),
                biomes,
            )
            clearWhatTheSurfaceStoodIn(chunk, empty)
            if (ours == null) {
                region?.let { generateCarvers(chunk, blender, noiseChunk, randomState, biomeManager, it, surfacedBy) }
                raiseVanillasSeaToWhereItStands(chunk)
                layTheAbyssOverVanillasRock(chunk)
            } else {
                region?.let { carveOurGround(ours, chunk, randomState, biomeManager, noiseChunk, it) }
            }
            mendTheArrivalsSeaIn(chunk)
            // Before the features, so nothing grows or stands on a sea that was ground until now.
            PlasmaSea.consume(this, chunk)
        }
        chunk
    }, Util.backgroundExecutor())

    /** The basin of a sea laid for the book's `arrival`, closed again wherever a cave opened it, so it keeps its water. */
    private fun mendTheArrivalsSeaIn(chunk: ChunkAccess) {
        val basin = arrivalPlace?.ground?.takeIf { it.seaAt != null } ?: return
        val at = BlockPos.MutableBlockPos()
        val rock = generationSettings.defaultBlock
        for (column in 0..<CHUNK_COLUMNS) {
            val x = chunk.pos.minBlockX + column % CHUNK_WIDTH
            val z = chunk.pos.minBlockZ + column / CHUNK_WIDTH
            basin.overlay.at(x, z).forEachBlock(rock) { y, laid ->
                val here = chunk.getBlockState(at.set(x, y, z))
                val wasOpened = if (laid == rock) here.isAir || !here.fluidState.isEmpty else here.isAir
                if (wasOpened && !laid.isAir) chunk.setBlockState(at, laid)
            }
        }
    }

    /**
     * **Vanilla's rock pours its sea at the level its settings say, so a deluge's rise is laid here**, over every
     * column whose ground stands under where the sea now does — as a rock of ours pours it there to begin with.
     * Left to `Deluge.raise`, every new chunk in view came up the whole height one updated block at a time, which
     * stalled the server for seconds on arriving in a drowned Age. Set without updates, as vanilla's fill sets its
     * own sea.
     */
    private fun raiseVanillasSeaToWhereItStands(chunk: ChunkAccess) {
        if (risenBy <= 0) return
        val sea = seaBlock ?: return
        val standing = standingSeaSurfaceY ?: return
        val at = BlockPos.MutableBlockPos()
        val originX = chunk.pos.minBlockX
        val originZ = chunk.pos.minBlockZ
        val laid = ArrayList<BlockPos>()
        for (column in 0..<CHUNK_COLUMNS) {
            val localX = column % CHUNK_WIDTH
            val localZ = column / CHUNK_WIDTH
            // A chunk's height is the top block itself, where a level's is the space over it.
            val top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, localX, localZ)
            for (y in (top + 1)..minOf(standing, chunk.maxY)) {
                at.set(originX + localX, y, originZ + localZ)
                if (!chunk.getBlockState(at).isAir) continue
                chunk.setBlockState(at, sea)
                laid += at.immutable()
            }
        }
        // **And where it meets air beside it, a fluid update when the chunk is up**, as vanilla's own fill asks one
        // for an aquifer: the sea is laid over each column's top only, so the room under a ledge is still dry until
        // the water flows into it. Inside this chunk only, which is all a chunk being generated may read.
        for (risen in laid) {
            val hasAirBeside = Direction.Plane.HORIZONTAL.any { side ->
                val beside = risen.relative(side)
                val isInThisChunk = (beside.x shr SECTION_SHIFT) == chunk.pos.x() && (beside.z shr SECTION_SHIFT) == chunk.pos.z()
                isInThisChunk && chunk.getBlockState(beside).isAir
            }
            if (hasAirBeside) chunk.markPosForPostProcessing(risen)
        }
    }

    /**
     * **Vanilla's rock pours ordinary water, so its abyss is laid here**, before anything is decorated: the vents
     * stand only in deep water and the whalefall only in the abyss biome, and the settling after decoration came
     * too late for both. A rock of ours lays both as it fills.
     *
     * The biome goes into the chunk rather than coming from the biome source, because the abyss stops at the sea
     * bed and this is the first moment vanilla's is known. A cell is abyss where it starts above the bed and at or
     * under the line, which is [co.voik.agesandtheart.worldgen.biome.BiomeBand]'s rule on a rock of ours; the cell holding the bed keeps its own biome,
     * so the floor is surfaced and its ores placed as vanilla's.
     */
    private fun layTheAbyssOverVanillasRock(chunk: ChunkAccess) {
        val abyss = vanillasAbyss ?: return
        val line = abyssPlane ?: return
        if (line < chunk.minY) return
        DeepWater.takeInTheAbyss(chunk, line) { x, z -> vanillasSeaReachesTheLine(chunk, x, z) }
        chunk.fillBiomesFromNoise { quartX, quartY, quartZ ->
            val blockX = QuartPos.toBlock(quartX)
            val blockY = QuartPos.toBlock(quartY)
            val blockZ = QuartPos.toBlock(quartZ)
            val firstAboveTheBed = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, blockX and CHUNK_MASK, blockZ and CHUNK_MASK)
            val isOpenAbyss = blockY in firstAboveTheBed..line && vanillasSeaReachesTheLine(chunk, blockX, blockZ)
            if (isOpenAbyss) abyss else chunk.getNoiseBiome(quartX, quartY, quartZ)
        }
    }

    /**
     * The columns of [chunk] the fill left holding nothing at all — the void under an island, or beside one —
     * as `x + z * 16` in chunk-local coordinates.
     */
    private fun emptyColumnsOf(chunk: ChunkAccess): List<Int> =
        (0..<CHUNK_COLUMNS).filter { column ->
            val height = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, column % CHUNK_WIDTH, column / CHUNK_WIDTH)
            height <= chunk.minY
        }

    /**
     * Takes back whatever the surface pass stood up in a column the fill left empty.
     *
     * **One thing puts it there**: vanilla's eroded-badlands hoodoos scan down a column for the world's rock
     * and fill every air block until they find some, so over the void they run from the island's height to
     * the bottom of the world. No surface rule has anything else to lay in a column with nothing in it, so
     * emptying it again is exact rather than a guess at which blocks were the pillar.
     */
    private fun clearWhatTheSurfaceStoodIn(chunk: ChunkAccess, empty: List<Int>) {
        if (empty.isEmpty()) return
        val air = Blocks.AIR.defaultBlockState()
        val position = BlockPos.MutableBlockPos()
        for (column in empty) {
            val localX = column % CHUNK_WIDTH
            val localZ = column / CHUNK_WIDTH
            val top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, localX, localZ)
            for (y in chunk.minY..top) {
                position.set(localX, y, localZ)
                if (!chunk.getBlockState(position).isAir) chunk.setBlockState(position, air)
            }
        }
    }

    /**
     * Vanilla's structure starts, **settled where their land hangs over the void**.
     *
     * Vanilla places a surface piece on the heightmap under it, and over a column with nothing in it that is
     * the bottom of the world: a village beside an island left its town centre and houses lying on the
     * floor of the void. So a start standing over the void is dropped, and a start on the ground keeps what
     * it can of what reaches past the edge — see [settledOverTheVoid]. Asked through this generator's own
     * [getBaseHeight] and [getBaseColumn], so it holds for vanilla's rock as for ours, and changes nothing
     * where there is ground.
     */
    override fun createStructures(
        registryAccess: RegistryAccess,
        state: ChunkGeneratorStructureState,
        structureManager: StructureManager,
        centerChunk: ChunkAccess,
        structureTemplateManager: StructureTemplateManager,
        level: ResourceKey<Level>,
    ) {
        val started = StructurePlaces.starting(structurePlaces) {
            StrangeGround.startingStructures(consequence) {
                DeepWrecks.starting(biomeSource.possibleBiomes()) {
                    JigsawSizes.starting(jigsawSizes) {
                        LooserHomes.starting(structureHomes) {
                            if (incongruity.structures) {
                                IncongruousStructures.starting(state.levelSeed, biomeSource.possibleBiomes(), incongruity.formerHeights) {
                                    super.createStructures(registryAccess, state, structureManager, centerChunk, structureTemplateManager, level)
                                }
                            } else {
                                super.createStructures(registryAccess, state, structureManager, centerChunk, structureTemplateManager, level)
                            }
                        }
                    }
                }
            }
        }
        for ((structure, start) in centerChunk.allStarts) {
            if (!start.isValid) continue
            val misplacedInTheAbyss = DeepWrecks.standsInTheAbyss(structure) && !isOverTheAbyss(start, centerChunk, state.randomState())
            val floats = !started.wasPut(structure) && floatsOnTheSea(start, centerChunk, state.randomState())
            if (misplacedInTheAbyss || floats) {
                centerChunk.setStartForStructure(structure, StructureStart.INVALID_START)
                continue
            }
            // Moved to its height last, so the sea and the void judge it where vanilla built it: a height a book set it
            // at, or where an incongruous Age drew it.
            val overGround = settledOverTheVoid(start, centerChunk, state.randomState())
            val settled = if (started.standsOnTheGround(structure)) stoodOnTheGround(overGround, centerChunk, state.randomState()) else overGround
            val booked = StructureHeights.moved(settled, structureHeights)
            val movedWhole = incongruity.structures && !incongruity.formerHeights
            val placed = if (booked !== settled || !movedWhole) booked else IncongruousStructures.moved(
                settled,
                state.levelSeed,
                surfaceAt = { x, z -> getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, centerChunk, state.randomState()) },
                seaFloorAt = { x, z -> getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, centerChunk, state.randomState()) },
            )
            if (placed !== start) centerChunk.setStartForStructure(structure, placed)
        }
    }

    /** Whether [structure] may stand off the ground here, moved by the book or by an incongruous Age. */
    fun raisesOffTheGround(structure: Structure): Boolean = incongruity.structures || structure in structureHeights

    /**
     * [start], built at a height of its own, moved whole to stand on the land under it: its floor on the ground at its
     * middle. One over water is where it was built to stand, and is left.
     */
    private fun stoodOnTheGround(start: StructureStart, chunk: ChunkAccess, randomState: RandomState): StructureStart {
        if (!start.isValid) return start
        val box = start.boundingBox
        val surface = getBaseHeight(box.center.x, box.center.z, Heightmap.Types.WORLD_SURFACE_WG, chunk, randomState)
        val bed = getBaseHeight(box.center.x, box.center.z, Heightmap.Types.OCEAN_FLOOR_WG, chunk, randomState)
        val isOverWater = bed < surface
        if (isOverWater) return start
        val by = surface - 1 - box.minY()
        for (piece in start.pieces) piece.move(0, by, 0)
        return StructureStart(start.structure, start.chunkPos, start.references, PiecesContainer(start.pieces))
    }

    /**
     * **Whether [start] was set down on the sea rather than the ground** (Jonah, 2026-10-19): ground under the sea, the
     * structure standing clear of it, and reaching up to the sea's surface. A raised sea is the surface a structure
     * that stands on the land is measured to, water not being air, so in a deep sea villages, libraries and beached
     * wrecks were built floating on the drowned land. A wreck or a ruin on the bed, and a monument, which stands at a
     * fixed height and builds its own foundation down to the bed, are none of these. An `incongruous structures` Age
     * means its structures to stand anywhere, the sky included, so it keeps them.
     */
    private fun floatsOnTheSea(start: StructureStart, chunk: ChunkAccess, randomState: RandomState): Boolean {
        if (incongruity.structures) return false
        val surface = standingSeaSurfaceY ?: return false
        // The start's own piece — a village's centre, a library — so a coastal town whose outskirts reach the water stays.
        val box = start.pieces.firstOrNull()?.boundingBox ?: return false
        val bed = getBaseHeight(box.center.x, box.center.z, Heightmap.Types.OCEAN_FLOOR_WG, chunk, randomState) - 1
        val isOverTheSea = bed < surface
        val standsClearOfTheBed = box.minY() > bed + SETTLES_INTO_THE_BED
        val reachesTheSurface = box.maxY() >= surface - SETTLES_INTO_THE_BED
        return isOverTheSea && standsClearOfTheBed && reachesTheSurface
    }

    /** Whether [start]'s chunk has its sea bed under the abyss's line, as the abyss's own structures need. */
    private fun isOverTheAbyss(start: StructureStart, chunk: ChunkAccess, randomState: RandomState): Boolean {
        val line = abyssPlane ?: return false
        val firstAboveTheBed = getBaseHeight(
            start.chunkPos.middleBlockX, start.chunkPos.middleBlockZ, Heightmap.Types.OCEAN_FLOOR_WG, chunk, randomState,
        )
        return firstAboveTheBed - 1 < line
    }

    /**
     * [start] with its pieces over the void dealt with, or [start] itself where none is.
     *
     * - **The start's own piece over the void** drops the whole structure: there is no ground to build from.
     * - **A rigid piece** — a house — is carried up to the nearest ground within [SUPPORT_REACH] of it, so it
     *   projects out from the island's edge at the island's height, and the structure's beard pads rock
     *   under it as it would on a hillside. Where there is no ground that near, it goes.
     * - **A terrain-matching piece** — a street — goes, being laid block by block onto whatever is under it,
     *   and over the void that is nothing.
     */
    private fun settledOverTheVoid(start: StructureStart, chunk: ChunkAccess, randomState: RandomState): StructureStart {
        fun groundAt(x: Int, z: Int): Int? =
            getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, chunk, randomState).takeIf { it > chunk.minY }
        fun nothingInTheColumnUpTo(top: Int, x: Int, z: Int): Boolean {
            val column = getBaseColumn(x, z, chunk, randomState)
            return (chunk.minY..top).all { column.getBlock(it).isAir }
        }
        // Under an island as well as beside one: a ruined portal whose corners find no rock is walked down
        // to the floor of the void, under a centre that still has the island over it.
        fun standsOverTheVoid(piece: StructurePiece): Boolean {
            val box = piece.boundingBox
            val centre = box.center
            val ground = groundAt(centre.x, centre.z) ?: return true
            val standsOnTheTopOfItsColumn = ground <= box.maxY()
            return !standsOnTheTopOfItsColumn && nothingInTheColumnUpTo(box.maxY(), centre.x, centre.z)
        }
        val pieces = start.pieces
        val anchor = pieces.firstOrNull() ?: return start
        if (standsOverTheVoid(anchor)) return StructureStart.INVALID_START
        val overTheVoid = pieces.filter(::standsOverTheVoid)
        if (overTheVoid.isEmpty()) return start
        val kept = pieces.mapNotNull { piece ->
            if (piece !in overTheVoid) piece else carriedToTheEdge(piece, ::groundAt)
        }
        return StructureStart(start.structure, start.chunkPos, start.references, PiecesContainer(kept))
    }

    /** [piece] moved up to the ground nearest it, or null where it should not be built — see [settledOverTheVoid]. */
    private fun carriedToTheEdge(piece: StructurePiece, groundAt: (Int, Int) -> Int?): StructurePiece? {
        val poolPiece = piece as? PoolElementStructurePiece
        val isLaidOnTheGround = poolPiece?.element?.projection == StructureTemplatePool.Projection.TERRAIN_MATCHING
        if (isLaidOnTheGround) return null
        val box = piece.boundingBox
        val centre = box.center
        val reached = box.inflatedBy(SUPPORT_REACH, 0, SUPPORT_REACH)
        val around = listOf(
            reached.minX() to reached.minZ(), reached.maxX() to reached.minZ(),
            reached.minX() to reached.maxZ(), reached.maxX() to reached.maxZ(),
            centre.x to reached.minZ(), centre.x to reached.maxZ(),
            reached.minX() to centre.z, reached.maxX() to centre.z,
        )
        fun distanceFromCentre(column: Pair<Int, Int>) =
            (column.first - centre.x).toLong().let { it * it } + (column.second - centre.z).toLong().let { it * it }
        val nearest = around.sortedBy(::distanceFromCentre)
            .firstNotNullOfOrNull { (x, z) -> groundAt(x, z) } ?: return null
        // The piece's floor stands its ground-level delta above its box, and belongs on the ground's surface.
        val floorAboveBox = poolPiece?.groundLevelDelta ?: ORDINARY_GROUND_LEVEL_DELTA
        piece.move(0, nearest - floorAboveBox - box.minY(), 0)
        return piece
    }

    /** The field tree's own fill — [FieldFill], which knows nothing of density functions. */
    private fun fillOurGround(
        ours: AgeRock.Ours,
        chunk: ChunkAccess,
        randomState: RandomState,
        structureManager: StructureManager,
    ) {
        // Null in almost every chunk, which is what makes asking it per block affordable.
        val adaptation = TerrainAdaptation.around(structureManager, chunk.pos)
        // **One reading of the sea for the whole chunk** — see [FieldFill], which is built around it.
        // `ColumnBand` already took a single reading for everything it answers, so this finishes what that
        // started rather than striking a new bargain.
        val standing = seaFill
        FieldFill(
            rock = ours,
            fill = fill,
            window = window,
            sea = standing,
            abyssLine = standing.surfaceY?.let(DeepWater::lineBelow) ?: (window.minY - 1),
            // One per chunk, because the object carries a column memo — the same reason carving mints its own.
            water = aquiferFor(randomState, ours.field),
            adaptation = adaptation,
            rockTopLaid = openSky::remember,
            // Reaches back for the *live* sea rather than the snapshot, which is what it did before the fill
            // moved out of here. [FieldFill]'s note says why that is left alone rather than tidied.
            abyssBelongsHere = { at, worldX, worldZ ->
                abyssBelongsIn(biomeAtTheLineIn(at, worldX, worldZ), ours, worldX, worldZ)
            },
        ).fillInto(chunk)
    }

    // --- Surface height contract: honest answers so structures/features land on the terrain. ---

    /**
     * Write this Age's [Overlay] into a chunk vanilla has just filled.
     *
     * **The column is done in one pass, top-level order: raise, hollow, pour.** Raising first means a
     * caldera can be cut out of the cone that was only just built, and pouring last means a lake stands in
     * whatever the other two left — which is the same order [Overlay.foldedInto] composes the fields in, so
     * the two paths cannot come to disagree.
     *
     * **Written through the chunk rather than the level**, as `Collapse.carveInto` is and for the same
     * reason: this runs while the chunk is still being built, where the neighbour and lighting bookkeeping
     * `setBlock` carries has nothing to do.
     *
     * **Vanilla's carvers run after this and may cut straight through a cone**, which is accepted (Jonah,
     * 2026-09-11): a volcano with a cave through it is a volcano with a cave through it.
     */
    /** The overlay written into vanilla's rock, its underground settled into [waterTable] as it is cut. */
    private fun layOverlayInto(chunk: ChunkAccess, waterTable: OverlaidWaterTable?) {
        if (overlay.isEmpty) return
        val rockHere = generationSettings.defaultBlock
        val oceanFloor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG)
        val worldSurface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG)
        val cursor = BlockPos.MutableBlockPos()
        val lowest = chunk.minY
        val highest = chunk.minY + chunk.height - 1
        // **A band with a column of margin, as the field path keeps**, and for the one reason that needs
        // it: lining a body of lava asks what stands *beside* a block as well as over it, and the columns
        // past a chunk's edge are outside it. One extra ring is 68 columns on 256 — see [MoltenLining].
        val around = Array(LINING_SIDE * LINING_SIDE) { index ->
            val bandX = index / LINING_SIDE
            val bandZ = index % LINING_SIDE
            overlay.at(
                chunk.pos.minBlockX + bandX - LINING_MARGIN,
                chunk.pos.minBlockZ + bandZ - LINING_MARGIN,
            )
        }
        fun columnAt(localX: Int, localZ: Int) =
            around[(localX + LINING_MARGIN) * LINING_SIDE + (localZ + LINING_MARGIN)]

        for (localX in 0..<BLOCKS_PER_SECTION) {
            for (localZ in 0..<BLOCKS_PER_SECTION) {
                val worldX = chunk.pos.minBlockX + localX
                val worldZ = chunk.pos.minBlockZ + localZ
                val column = columnAt(localX, localZ)
                if (column.saysNothing) continue
                val beside = listOf(
                    columnAt(localX - 1, localZ), columnAt(localX + 1, localZ),
                    columnAt(localX, localZ - 1), columnAt(localX, localZ + 1),
                )
                column.forEachBlock(rockHere) { y, state ->
                    if (y in lowest..highest) {
                        // The same rule the field path keeps, so a cone on vanilla's rock holds its lava in
                        // the same obsidian a cone on ours does.
                        val laid = if (state != rockHere) state else MoltenLining.rockAt(
                            moltenAbove = MoltenLining.isMolten(column.blockAt(y + 1, rockHere)),
                            moltenBeside = beside.any { MoltenLining.isMolten(it.blockAt(y, rockHere)) },
                            otherwise = state,
                        )
                        cursor.set(worldX, y, worldZ)
                        chunk.setBlockState(cursor, laid)
                        // Both heightmaps are re-derived by walking the chunk back down where a write
                        // *removes* ground, so cutting a caldera lowers the surface rather than leaving
                        // the cone's old summit standing in a structure's way. Told what was **laid**
                        // rather than what was asked for: the two agree today, obsidian being as solid as
                        // stone, and a lining that was ever anything else would silently disagree.
                        oceanFloor.update(localX, y, localZ, laid)
                        worldSurface.update(localX, y, localZ, laid)
                    }
                }
            }
        }
        cutBeneathTheGroundIn(chunk, oceanFloor, cursor, waterTable)
    }

    /**
     * The overlay's underground, cut into each column [Overlay.CRUST] under its own ground or seabed as vanilla's
     * fill and the overlay above left it — after both, so it is measured from the ground actually standing.
     */
    private fun cutBeneathTheGroundIn(
        chunk: ChunkAccess,
        oceanFloor: Heightmap,
        cursor: BlockPos.MutableBlockPos,
        waterTable: OverlaidWaterTable?,
    ) {
        if (overlay.beneath == null) return
        waterTable?.settleGround { localX, localZ -> oceanFloor.getFirstAvailable(localX, localZ) - 1 }
        val rockHere = generationSettings.defaultBlock
        val lowest = chunk.minY
        for (localX in 0..<BLOCKS_PER_SECTION) {
            for (localZ in 0..<BLOCKS_PER_SECTION) {
                val worldX = chunk.pos.minBlockX + localX
                val worldZ = chunk.pos.minBlockZ + localZ
                val groundTop = oceanFloor.getFirstAvailable(localX, localZ) - 1
                val column = overlay.beneathAt(worldX, worldZ, groundTop) ?: continue
                column.forEachBlock(rockHere) { y, state ->
                    if (y >= lowest) chunk.setBlockState(cursor.set(worldX, y, worldZ), state)
                }
            }
        }
    }

    /**
     * Vanilla's rock laid as the Age's own mingled rock: vanilla fills with one block, [fill]'s first, and this
     * puts the mixture in its place, as our own fill lays it. Before the surface, so the skin still goes on top.
     * A section that never held the block is passed over off its palette.
     */
    private fun mingleVanillasRockIn(chunk: ChunkAccess) {
        if (fill.blocks.none { it.size > 1 }) return
        val laidByVanilla = generationSettings.defaultBlock
        val cursor = BlockPos.MutableBlockPos()
        for ((index, section) in chunk.sections.withIndex()) {
            if (section.hasOnlyAir() || !section.maybeHas { it == laidByVanilla }) continue
            val bottomY = SectionPos.sectionToBlockCoord(chunk.minSectionY + index)
            for (y in 0..<BLOCKS_PER_SECTION) for (z in 0..<BLOCKS_PER_SECTION) for (x in 0..<BLOCKS_PER_SECTION) {
                if (section.getBlockState(x, y, z) != laidByVanilla) continue
                val worldX = chunk.pos.minBlockX + x
                val worldY = bottomY + y
                val worldZ = chunk.pos.minBlockZ + z
                section.setBlockState(x, y, z, fill.blockAt(worldX, worldY, worldZ), false)
            }
        }
    }

    /**
     * The first Y *above* the topmost block this column has that [type] counts as ground. Structures place
     * against this and nothing else, so it is answered exactly rather than approximated. Which blocks
     * count is [type]'s business and is asked rather than guessed — getting it wrong puts a shipwreck on
     * the seabed and a village underwater.
     *
     * Two load-bearing details: spans reach far outside any real world (`Spans.HIGHEST_Y`), so the answer
     * is **clamped** to the height the caller has; and a column holding nothing answers the world's floor
     * rather than the sea level, which for a void sea was `Int.MIN_VALUE` and overflowed.
     */
    override fun getBaseHeight(x: Int, z: Int, type: Heightmap.Types, level: LevelHeightAccessor, randomState: RandomState): Int {
        val ours = rock as? AgeRock.Ours ?: return overlaidBaseHeight(x, z, type, level, randomState)
        val counts = type.isOpaque()
        // One below the world, so a column with nothing this query counts simply answers the floor.
        val nothing = level.minY - 1
        // The land rather than the whole rock: a lid over a sealed Age is not somewhere to stand, and
        // reading it here would answer "the top of the world" for every column (see [AgeRock.Ours.ground]).
        val landform = ours.landform.columnSpans(x, z).highestSolidY
        val levelHere = seaFill.levelAt(x, z)
        // The wall holding a higher sea back from a lower one is rock to its top, which is this sea's surface.
        val wallTop = seaFill.surfaceYAt(x, z)?.takeIf { seaFill.isWalledAt(x, z, it, levelHere) }
        val rockTop = if (counts.test(fill.representative)) maxOf(landform ?: nothing, wallTop ?: nothing) else nothing
        // A river stands over the waterline, so its own surface is what a structure has to be told about.
        val mediumTop = if (!counts.test(seaFill.blockAt(x, z))) nothing else {
            maxOf(seaFill.surfaceYAt(x, z) ?: nothing, seaFill.wetnessAt(x, z).highestSolidY ?: nothing)
        }
        // And so does a lake the shape carries, which is made of something else and asks on its own behalf.
        val carriedTop = seaFill.carriedSurfaceY(x, z) { counts.test(it) } ?: nothing
        return (maxOf(rockTop, maxOf(mediumTop, carriedTop)) + 1).coerceIn(level.minY, level.maxY + 1)
    }

    /** Vanilla's height with nothing of ours laid over it. */
    internal fun vanillasHeight(x: Int, z: Int, type: Heightmap.Types, level: LevelHeightAccessor, randomState: RandomState): Int =
        super.getBaseHeight(x, z, type, level, randomState)

    /**
     * Vanilla's own height, **with the overlay laid over it** — the second of the three exits that have to
     * agree about a cone (see [Overlay.Column]).
     *
     * Answered against vanilla's real column rather than the overlay alone, because the overlay only knows
     * what *it* put here: the ground a cone stands on is vanilla's, and so is the ground under a chamber
     * the overlay hollowed. Composing the two is the only way to get "the top of the mountain" rather than
     * "the top of the mountain, or the field under it, whichever we happened to ask".
     *
     * **The cheap case is the overwhelmingly common one.** An overlay whose highest opinion lies below the
     * ground vanilla already reported cannot have moved the surface, so it returns vanilla's answer without
     * building a column — which is every column of every Age that named no feature, and every column of a
     * volcanic one but the few hundred round a cone.
     */
    private fun overlaidBaseHeight(
        x: Int,
        z: Int,
        type: Heightmap.Types,
        level: LevelHeightAccessor,
        randomState: RandomState,
    ): Int {
        val vanillaHeight = super.getBaseHeight(x, z, type, level, randomState)
        if (overlay.isEmpty) return vanillaHeight
        val column = overlay.at(x, z)
        val overlayTop = column.topmostY ?: return vanillaHeight
        // `vanillaHeight` is one *above* the topmost block it counts, so the overlay is clear of the
        // surface only when it stops below that block — not merely below the height.
        if (overlayTop < vanillaHeight - 1) return vanillaHeight
        val counts = type.isOpaque()
        val rockHere = generationSettings.defaultBlock
        val vanilla = super.getBaseColumn(x, z, level, randomState)
        val from = minOf(level.maxY, maxOf(overlayTop, vanillaHeight - 1))
        for (y in from downTo level.minY) {
            if (counts.test(column.blockAt(y, rockHere) ?: vanilla.getBlock(y))) return y + 1
        }
        // What vanilla answers for a column holding nothing this query counts.
        return level.minY
    }

    override fun getBaseColumn(x: Int, z: Int, level: LevelHeightAccessor, randomState: RandomState): NoiseColumn {
        val ours = rock as? AgeRock.Ours ?: return overlaidBaseColumn(x, z, level, randomState)
        val spans = ours.field.columnSpans(x, z)
        val sea = seaFill.blockAt(x, z)
        val dryness = seaFill.drynessAt(x, z)
        val wetness = seaFill.wetnessAt(x, z)
        val bodies = seaFill.carriedAt(x, z)
        val levelHere = seaFill.levelAt(x, z)
        // The same abyss the chunk fill lays, so a heightmap query and the blocks agree.
        val abyssal = isAbyssal(
            ours,
            x,
            z,
            rockHere = spans,
            seaFillsTheLine = { seaFill.fillsAt(abyssLine, levelHere, dryness, wetness) },
            biomeAtTheLine = {
                biomeSource.createUncachedResolver(randomState).getNoiseBiome(
                    QuartPos.fromBlock(x),
                    QuartPos.fromBlock(abyssLine),
                    QuartPos.fromBlock(z),
                )
            },
        )
        val hollowed = ours.hollows?.columnSpans(x, z) ?: Spans.EMPTY
        val water by lazy { aquiferFor(randomState, ours.field) }
        fun isOpenToTheSky(y: Int) = spans.highestSolidY?.let { y > it } ?: true
        fun isSea(y: Int) = !spans.contains(y) && seaFill.carriedAt(y, bodies) == null &&
            seaFill.fillsAt(y, levelHere, dryness, wetness) && (!hollowed.contains(y) || isOpenToTheSky(y))
        val column = Array(window.height) { index ->
            val y = window.minY + index
            when {
                spans.contains(y) -> fill.blockAt(x, y, z)
                // The same wall the chunk fill lays, so the column and the blocks agree.
                seaFill.carriedAt(y, bodies) == null && seaFill.fillsAt(y, levelHere, dryness, wetness) &&
                    seaFill.isWalledAt(x, z, y, levelHere) -> fill.blockAt(x, y, z)
                // A cave under the rock's top is the water table's, as [FieldFill] lays it; the sea held back
                // from beside it is not asked, which would take four more columns.
                seaFill.carriedAt(y, bodies) == null && hollowed.contains(y) && !isSea(y) -> {
                    val answer = water.computeSubstance(x, y, z, HOLLOW_DENSITY)
                    val heldBack = answer == null || (answer.isAir && isSea(y + 1))
                    if (heldBack) fill.blockAt(x, y, z) else answer
                }
                else -> {
                    val open = seaFill.carriedAt(y, bodies) ?: if (seaFill.fillsAt(y, levelHere, dryness, wetness)) sea else AIR
                    if (abyssal) DeepWater.seaAt(y, abyssLine, open) else open
                }
            }
        }
        return NoiseColumn(window.minY, column)
    }

    /**
     * And the third exit: vanilla's column with the overlay written through it.
     *
     * Rebuilt over the *level's* range rather than vanilla's own, which is the same range and is the one
     * thing reachable from here — `NoiseColumn` hands back air for any Y outside itself, so the two agree
     * where they overlap and nothing is invented where they do not.
     */
    private fun overlaidBaseColumn(x: Int, z: Int, level: LevelHeightAccessor, randomState: RandomState): NoiseColumn {
        val vanilla = super.getBaseColumn(x, z, level, randomState)
        if (overlay.isEmpty) return vanilla
        val column = overlay.at(x, z)
        if (column.saysNothing) return vanilla
        val rockHere = generationSettings.defaultBlock
        val blocks = Array(level.height) { index ->
            val y = level.minY + index
            column.blockAt(y, rockHere) ?: vanilla.getBlock(y)
        }
        return NoiseColumn(level.minY, blocks)
    }

    /**
     * Where water stands in this Age's rock. Defaults to a flat table at the sea's own level — flooded
     * below, dry above — which an Age can replace with a wandering one for dry deep caves and perched
     * pockets. It mints a fresh aquifer per carving pass, since that object carries state.
     */
    private val tables: List<WaterTable> = waterTables.ifEmpty { listOf(WaterTable.matching(writtenSea, seaLevel)) }

    /**
     * Every carving's carvers together — the union described on [carvers]. Built once and **in composition
     * order**, because a carver is seeded by its *index* in the list it runs from, so a stable order is
     * what keeps an Age reproducible. `distinct()` so a carver named twice runs once, rather than twice at
     * different seeds, which would double its density.
     */
    private val carving: List<Holder<WorldCarver>> by lazy {
        carvers.flatMap { perSubsurface -> perSubsurface.toList() }.distinct()
    }

    /**
     * The territories where **nothing starts a walk** — the carving that cut nothing anywhere. §3.2's line,
     * read one level down: `caves` and `porous` assert something *exists* underground and so accumulate,
     * where `solid` asserts an absence, which cannot accumulate and so contends for ground.
     *
     * Inferred rather than declared, and exactly: a carving that cuts nothing *is* one asserting the rock
     * is uncut, so a datapack's carving lands on the right side without saying anything.
     */
    private val uncarvedTerritories: Set<Int> by lazy {
        carvers.indices.filter { territory -> carvers[territory].size() == 0 }.toSet()
    }

    /**
     * What the `NoiseChunk`'s aquifer fills with. On vanilla's rock that aquifer is the real one and this is
     * vanilla's own sea and lava — our sea is never declared over vanilla's terrain, so reading it poured air.
     * On ours the aquifer is disabled and unused; carving uses its own.
     */
    private val ambientFluid: Aquifer.FluidPicker = when (rock) {
        is AgeRock.Vanillas -> createFluidPicker(generationSettings)
        is AgeRock.Ours -> Aquifer.FluidPicker { x, _, z -> Aquifer.FluidStatus(seaLevel, writtenSea.blockAt(x, z)) }
    }

    /**
     * The rule the fill is surfaced and carved by: vanilla's own on vanilla's rock — its skin, and in 26.3
     * its ore veins too — and the Surface aspect's on ours. [surfaceRule] is only ever the latter.
     */
    private val surfacedBy: MaterialRule = when (rock) {
        is AgeRock.Vanillas -> generationSettings.materialRule().value()
        is AgeRock.Ours -> surfaceRule
    }

    /**
     * The water table vanilla's rock is filled and carved against: told the overlay's underground where there is one
     * ([OverlaidWaterTable]), vanilla's own otherwise. A rock of ours lays the overlay in its own fields and fill.
     */
    private fun waterTableIn(chunk: ChunkAccess): AgeNoiseChunk.WaterTableOver {
        val isUnderVanillasRock = rock !is AgeRock.Ours && overlay.beneath != null
        if (!isUnderVanillasRock) return AgeNoiseChunk.VANILLAS_OWN
        return AgeNoiseChunk.WaterTableOver { vanillas, surfaceAt ->
            OverlaidWaterTable(vanillas, overlay, chunk.pos.minBlockX, chunk.pos.minBlockZ, surfaceAt)
        }
    }

    /**
     * One per `buildTerrain`, closed when it is done — 26.3 stopped caching these on the chunk and made
     * them `AutoCloseable`, the samplers inside holding buffers worth giving back.
     */
    private fun noiseChunkFor(chunk: ChunkAccess, randomState: RandomState, structureManager: StructureManager): NoiseChunk {
        val settings = generationSettings.noiseSettings().clampToHeightAccessor(chunk.heightAccessorForGeneration)
        // The real beardifier rather than the inert marker: it is public, and it is what will
        // let structures flatten the ground around themselves once they are switched on.
        val beardifier = Beardifier.forStructuresInChunk(structureManager, chunk.pos)
        // Vanilla's own `chunkVolume`, which is private and is this: the chunk, as deep as the
        // settings say, anchored at its corner.
        val volume = DensityVolume(
            BLOCKS_ACROSS_A_CHUNK, settings.height(), BLOCKS_ACROSS_A_CHUNK,
            chunk.pos.minBlockX, settings.minY(), chunk.pos.minBlockZ,
        )
        val isReadFromElsewhere = dislocation.touchesChunkAt(chunk.pos.minBlockX, chunk.pos.minBlockZ)
        val waterTable = waterTableIn(chunk)
        return if (isReadFromElsewhere) {
            DislocatedNoiseChunk(randomState, beardifier, generationSettings, ambientFluid, Blender.empty(), volume, dislocation, waterTable)
        } else {
            AgeNoiseChunk(randomState, beardifier, generationSettings, ambientFluid, Blender.empty(), volume, waterTable)
        }
    }

    /**
     * Cuts caves and canyons out of the shape the field laid down. Carvers are stateful random walks across
     * a chunk *neighbourhood*, which is the winding, non-columnar form the analytic span contract cannot
     * express. Reads its carvers from the Age's recipe rather than from the biome.
     *
     * **Whether anything may start a walk is decided at the walk's origin**, the source chunk, rather than
     * per column (see [carvers]). Two consequences, both wanted:
     *
     * - A tunnel starting outside keeps going across the boundary, up to [CARVE_REACH_CHUNKS] chunks, so
     *   uncut ground meets carved as a gradient rather than a wall.
     * - Ground much narrower than that reach is swamped by what bleeds into it — 400-block territories
     *   against a reach of 128, so an even division reads clearly and a scarce one fades.
     */
    private fun carveOurGround(
        ours: AgeRock.Ours,
        chunk: ChunkAccess,
        randomState: RandomState,
        biomeManager: BiomeManager,
        noiseChunk: NoiseChunk,
        level: WorldGenRegion,
    ) {
        if (carving.isEmpty()) return
        val seed = level.seed

        // A biome manager reading this Age's own source rather than the level's, which the mask's own
        // application asks per position to decide what a cut block becomes.
        val carvingBiomes = biomeManager.withDifferentSource(
            biomes.createResolver(randomState.createClimateSampler(SamplerContext.EMPTY_UNCACHED)),
        )
        val context = WorldGenerationContext(this, chunk.heightAccessorForGeneration)
        // Ours to make and ours to apply: 26.3 has a carver write into a mask and lets the generator
        // decide afterwards what each marked block becomes. Vanilla's own application reads the aquifer
        // the NoiseChunk built, which for us is the disabled one — see [openGroundOf].
        // **`(minY, maxY)`, inclusive — it took `(height, minY)` before 26.3.** Two ints, so the swap
        // compiled and threw only when a chunk was actually carved: the mask sized itself
        // `maxY - minY + 1` = `-64 - 384 + 1` and asked for a BitSet of -114432 bits. What made it hard to
        // see is where the throw went — see `DelayedCrashMixin`.
        val carvingMask = CarvingMask(window.minY, window.highestBlockY)
        // Fresh per pass: it caches a column and tracks whether the water it just placed needs to
        // settle, so it must not be shared between chunk workers.
        val aquifer = aquiferFor(randomState, ours.field)
        // Seeded per *source* chunk rather than per target, so one cave system crosses chunk borders
        // identically however the chunks happen to be generated. The reach matches vanilla's.
        val random = WorldgenRandom(LegacyRandomSource(RandomSupport.generateUniqueSeed()))

        for (offsetX in -CARVE_REACH_CHUNKS..CARVE_REACH_CHUNKS) {
            for (offsetZ in -CARVE_REACH_CHUNKS..CARVE_REACH_CHUNKS) {
                val source = ChunkPos(chunk.pos.x + offsetX, chunk.pos.z + offsetZ)
                // The source chunk's centre decides, so a chunk is wholly inside or outside the uncut
                // ground. [RegionMap.memberAt] has already frayed that boundary by the Age's seam.
                val territory = underground.memberAt(source.middleBlockX, source.middleBlockZ)
                if (territory in uncarvedTerritories) continue
                carving.forEachIndexed { index, carver ->
                    random.setLargeFeatureSeed(seed + index, source.x, source.z)
                    if (carver.value().isStartChunk(random)) {
                        carver.value().carve(context, random, chunk.pos, source, openGroundOf(chunk, carvingMask))
                    }
                }
            }
        }
        applyOurCarvingMask(chunk, carvingMask, aquifer, randomState, noiseChunk, context, carvingBiomes::getBiome)
        MoltenLining.markLavaOpenedIn(chunk)
    }

    /**
     * The mask, plus the one question 26.3 took away from a carver: whether there is rock here at all.
     *
     * A carver is handed a write-only output now, so the air test that used to be made against the
     * `ChunkAccess` has nowhere to be asked from — and [co.voik.agesandtheart.worldgen.carver.Porosity]
     * runs the whole world column, most of which is sky. See [OpenGround].
     */
    private fun openGroundOf(chunk: ChunkAccess, mask: CarvingMask): OpenGround {
        val cursor = BlockPos.MutableBlockPos()
        return object : OpenGround {
            override fun carve(localX: Int, worldY: Int, localZ: Int) = mask.carve(localX, worldY, localZ)
            override fun minY(): Int = mask.minY()
            override fun maxY(): Int = mask.maxY()
            override fun holdsRockAt(worldX: Int, worldY: Int, worldZ: Int): Boolean =
                !chunk.getBlockState(cursor.set(worldX, worldY, worldZ)).isAir
        }
    }

    /**
     * What a carved block becomes — **vanilla's own `applyCarvingMask`, transcribed, with our aquifer in
     * place of the one the `NoiseChunk` holds.**
     *
     * That substitution is the whole reason it is transcribed rather than called. 26.3 moved the choice of
     * block out of the carver and into the generator, and vanilla's copy reads `noiseChunk.aquifer()` —
     * which for us is the disabled one, since the settings carry no `Aquifer.Config` on purpose. Handing it
     * the bare aquifer would lose the decorator that lets water the shape poured answer first, and a carver
     * cutting into a river would stop finding the river.
     *
     * The rest is vanilla's line for line, but that a block already air is left alone, and including the
     * part that is easy to miss: a cut that takes a
     * grass block or mycelium re-dresses the dirt beneath it, which is what stops a carved hillside
     * showing a band of bare earth along its lip.
     */
    private fun applyOurCarvingMask(
        chunk: ChunkAccess,
        mask: CarvingMask,
        aquifer: Aquifer,
        randomState: RandomState,
        noiseChunk: NoiseChunk,
        context: WorldGenerationContext,
        biomeAt: (BlockPos) -> Holder<Biome>,
    ) {
        if (mask.isEmpty()) return
        val here = BlockPos.MutableBlockPos()
        val below = BlockPos.MutableBlockPos()
        val holdsALakeBack = LakeHolding()
        // What the carve opened under the waterline, for [floodFromTheSea] once the walk is done.
        val openedUnderTheSea = LongOpenHashSet()
        mask.visit { localX, localZ, lowY, highY ->
            val worldX = chunk.pos.getBlockX(localX)
            val worldZ = chunk.pos.getBlockZ(localZ)
            val levelHere = seaFill.levelAt(worldX, worldZ)
            val waterline = seaFill.surfaceYAt(worldX, worldZ)
            // Downward, as vanilla's own walk is: the aquifer's column cache is built top down.
            for (worldY in highY downTo lowY) {
            here.set(worldX, worldY, worldZ)
            val standing = chunk.getBlockState(here)
            // Where the carver ran through space the fill already left open, there was nothing to cut. Vanilla
            // asks its aquifer even here, which is harmless when that aquifer is what opened the space; ours
            // does not know a chamber or a hollow is dry, and would pour a tunnel of water through the air.
            //
            // **Nor through anything holding a fluid** (Jonah, walked 2026-10-01: "carver holes in the middle
            // of the ocean"). A carver path climbing out of the sea bed ran on up through the sea itself, the
            // aquifer answered air for the sea's own blocks, and the hole stood open to the sky with the sea
            // walled round it. Vanilla's carvers never replace a fluid, and neither does this now.
            // **Nor through the wall between two seas**, which a cave would breach and the higher sea pour through.
            val holdsASeaBack = seaFill.isWalledAt(worldX, worldZ, worldY, levelHere)
            // **Nor through rock a lake of the land's stands on or against** (Jonah, walk 2026-10-06): a
            // carve under a chamber's lake, or through the hill rising out of it, left the water standing
            // on air. The sea's own floods in instead — see [floodFromTheSea].
            val keepsALakeIn = holdsALakeBack.at(worldX, worldY, worldZ)
            if (!standing.isAir && standing.fluidState.isEmpty && !standing.`is`(BlockTags.UNCARVABLE) &&
                !holdsASeaBack && !keepsALakeIn
            ) {
                val wasTurf = standing.`is`(Blocks.GRASS_BLOCK) || standing.`is`(Blocks.MYCELIUM)
                val cut = aquifer.computeSubstance(worldX, worldY, worldZ, NO_CAVE_DENSITY)
                if (cut != null) {
                    chunk.setBlockState(here, cut)
                    if (cut.isAir && waterline != null && worldY <= waterline) openedUnderTheSea.add(here.asLong())
                    if (aquifer.shouldScheduleFluidUpdate() && !cut.fluidState.isEmpty) {
                        chunk.markPosForPostProcessing(here)
                    }
                    if (wasTurf && chunk.getBlockState(below.setWithOffset(here, Direction.DOWN)).`is`(Blocks.DIRT)) {
                        // Deprecated in vanilla with no replacement, and vanilla still calls it.
                        @Suppress("DEPRECATION")
                        randomState.surfaceSystem().topMaterial(
                            surfaceRule,
                            randomState,
                            context,
                            biomeAt,
                            chunk,
                            noiseChunk.cachingSamplers(),
                            below,
                            !cut.fluidState.isEmpty,
                        ).ifPresent { dressed -> chunk.setBlockState(below, dressed) }
                    }
                }
            }
            }
        }
        floodFromTheSea(chunk, openedUnderTheSea)
    }

    /**
     * Whether a block holds back water the land carries of its own — a chamber's lake, a river, a crater's
     * pool — standing directly over it or beside it.
     *
     * **Asked of the fields, not of the blocks**, so it answers the same whichever chunk was built first: a
     * lake in the next chunk over is as visible as one in this. Read once per column and remembered, and
     * a column with no such water anywhere costs nothing more than finding that out.
     */
    private inner class LakeHolding {
        private val columns = HashMap<Long, Column>()

        private inner class Column(val rock: Spans, val wet: Spans, val bodies: List<Spans>) {
            fun holdsWaterAt(y: Int): Boolean =
                !rock.contains(y) && (wet.contains(y) || seaFill.carriedAt(y, bodies) != null)
        }

        private fun columnAt(x: Int, z: Int): Column? = columns.getOrPut(BlockPos.asLong(x, 0, z)) {
            val wet = seaFill.wetnessAt(x, z)
            val bodies = seaFill.carriedAt(x, z)
            val ours = rock as? AgeRock.Ours
            val nothingStands = wet.ranges.isEmpty() && bodies.all { it.ranges.isEmpty() }
            if (ours == null || nothingStands) Column(Spans.EMPTY, Spans.EMPTY, emptyList())
            else Column(ours.field.columnSpans(x, z), wet, bodies)
        }

        fun at(x: Int, y: Int, z: Int): Boolean {
            fun standsAt(atX: Int, atY: Int, atZ: Int) = columnAt(atX, atZ)?.holdsWaterAt(atY) == true
            return standsAt(x, y + 1, z) || standsAt(x - 1, y, z) || standsAt(x + 1, y, z) ||
                standsAt(x, y, z - 1) || standsAt(x, y, z + 1)
        }
    }

    /**
     * **A carve that opens onto the sea, under the waterline, is the sea's** — flooded from every face it
     * shares with standing water, through whatever else the same carve opened, as water finds its level.
     *
     * The aquifer answers dry along a shore, for the reason [FieldFill] gives open hollows to the sea: it reads
     * "under the sea" off a surface smoothed over sixteen blocks, which there stands over the water. So a
     * carve up under a shallow sea floor left the sea's last block standing on nothing, and one through the
     * beach's edge left the sea standing as a wall against a dry pit (Jonah, walked 2026-10-01, twice). Only
     * what *this carve* opened is flooded, so a cave the fill left dry stays dry, and a cut that never touches
     * the sea is still the aquifer's.
     *
     * Within the chunk, since a neighbour's blocks are not this pass's; a flooded block on the chunk's edge
     * is marked for post-processing, so the water finds its own way across on load. Water only: lava a carver
     * opens is told to move rather than poured after (`decisions.md`, 2026-09-11).
     */
    private fun floodFromTheSea(chunk: ChunkAccess, opened: LongOpenHashSet) {
        if (opened.isEmpty()) return
        val minX = chunk.pos.minBlockX
        val minZ = chunk.pos.minBlockZ
        fun inChunk(x: Int, z: Int) = x - minX in 0..<CHUNK_WIDTH && z - minZ in 0..<CHUNK_WIDTH
        val at = BlockPos.MutableBlockPos()
        fun waterAt(x: Int, y: Int, z: Int): BlockState? {
            if (!inChunk(x, z)) return null
            val fluid = chunk.getBlockState(at.set(x, y, z)).fluidState
            return if (fluid.`is`(FluidTags.WATER) && fluid.isSource) fluid.createLegacyBlock() else null
        }
        val reaching = ArrayDeque<Pair<Long, BlockState>>()
        // Unboxed: `for` over a fastutil set calls the boxing `next()`.
        val each = opened.iterator()
        while (each.hasNext()) {
            val packed = each.nextLong()
            val x = BlockPos.getX(packed)
            val y = BlockPos.getY(packed)
            val z = BlockPos.getZ(packed)
            val water = Direction.entries.firstNotNullOfOrNull { side ->
                if (side == Direction.DOWN) null else waterAt(x + side.stepX, y + side.stepY, z + side.stepZ)
            } ?: continue
            reaching.add(packed to water)
        }
        while (reaching.isNotEmpty()) {
            val (packed, water) = reaching.removeFirst()
            if (!opened.remove(packed)) continue
            at.set(packed)
            chunk.setBlockState(at, water)
            val x = at.x
            val y = at.y
            val z = at.z
            if (x == minX || z == minZ || x == minX + CHUNK_WIDTH - 1 || z == minZ + CHUNK_WIDTH - 1) {
                chunk.markPosForPostProcessing(at)
            }
            for (side in Direction.entries) {
                // Water does not climb: what lies over a flooded block floods only if it reaches the sea itself.
                if (side == Direction.UP) continue
                val next = BlockPos.asLong(x + side.stepX, y + side.stepY, z + side.stepZ)
                if (next in opened) reaching.add(next to water)
            }
        }
    }

    /**
     * Which structures may be placed in this Age — named by its own recipe, and empty by default, since
     * vanilla would otherwise put villages in a field of pyramids.
     *
     * Two branches, and what decides is whether the Age rescaled a set's density. `createForNormal` reads
     * the registry and seeds the concentric rings from the world seed; `createForFlat` takes explicit
     * holders but pins that seed to zero. A rescaled set is a direct holder no lookup can show
     * ([co.voik.agesandtheart.worldgen.structure.StructureDensity]), so it has to take the second branch
     * and gets vanilla's superflat ring bearings.
     */
    override fun createState(
        structureSetLookup: HolderLookup<StructureSet>,
        randomState: RandomState,
        seed: Long,
    ): ChunkGeneratorStructureState {
        arrivalPlace?.standsIn(this, randomState, seed, LevelHeightAccessor.create(window.minY, window.height))
        // Registered means "came out of the registry untouched". Anything we rescaled is a direct holder.
        val everyOneIsRegistered = structureSets.all { it.kind() == Holder.Kind.REFERENCE }
        // An incongruous Age, or one whose book says where its structures stand, keeps every set, whatever biomes it
        // grows — see [StructuresAnywhere].
        val standAnywhere = incongruity.structures || structurePlaces != null
        val seenBy = if (standAnywhere) StructuresAnywhere(biomes, structureSets) else biomes
        if (everyOneIsRegistered) {
            return ChunkGeneratorStructureState.createForNormal(
                randomState,
                seed,
                getOrigin(randomState),
                seenBy,
                structureSetLookup.restrictedTo(structureSets),
            )
        }
        return ChunkGeneratorStructureState.createForFlat(
            randomState, seed, getOrigin(randomState), seenBy, structureSets.stream(),
        )
    }

    /**
     * Vanilla's decoration, and then whatever this Age's instability tore open (design §5.1).
     *
     * **After the features, not before.** A wound is not part of the world's furniture — it is what the
     * Age could not hold — so it goes in last, over whatever grew there, the way the tear in Riven sits in
     * a room somebody built rather than in a space left for it.
     *
     * Seeded off the chunk so an Age rebuilds identically on every open: this runs per chunk, and a chunk
     * generated today and the same chunk generated next year must agree about whether it holds one.
     */
    /** The logs of the trees each placed feature a book named grows, read once per feature for the generator's life. */
    private val treeLogsByFeature = ConcurrentHashMap<String, Set<Block>>()

    private fun treeLogsOf(member: String, placedFeatures: HolderLookup.RegistryLookup<PlacedFeature>): Set<Block> =
        treeLogsByFeature.computeIfAbsent(member) {
            val id = Identifier.tryParse(member) ?: return@computeIfAbsent emptySet()
            placedFeatures.get(ResourceKey.create(Registries.PLACED_FEATURE, id)).map(TreeKinds::logsOf).orElse(emptySet())
        }

    override fun applyBiomeDecoration(level: WorldGenLevel, chunk: ChunkAccess, structures: StructureManager) {
        val placedFeatures = level.registryAccess().lookupOrThrow(Registries.PLACED_FEATURE)
        surfacePitted?.pitInto(chunk)
        seaBubbled?.bubbleInto(chunk)
        CrumbledFeatures.decorating(featuresCrumbled, level.seed) {
            PorousFeatures.decorating(featuresHoled) {
                val logsOf = { member: String -> treeLogsOf(member, placedFeatures) }
                StrangeGround.decorating(consequence, treesGrownWith, level.seed, { placedFeatures.getKey(it)?.toString() }, logsOf) {
                    StructureMaterials.building(structuresBuiltOf, level.registryAccess()) {
                        IncongruousSpawns.settling(incongruity.spawns, { offeredAnywhere }, level.seed) {
                            FlagTrees.sweeping(windBendingTrees) { super.applyBiomeDecoration(level, chunk, structures) }
                        }
                    }
                }
            }
        }
        snowCutBy?.cutInto(chunk)
        // **The abyss is put right first, and before the early return below.** A structure brings its own
        // ordinary water — an ocean monument most of all — and vegetation grows in that water in this same
        // stage, so there is nowhere to stand between the two. See `DeepWater.settleTheAbyss`.
        DeepWater.settleTheAbyss(level, chunk, abyssLine) { x, z -> abyssReachesAt(chunk, x, z) }
        // And what sank into it carries more for the dive — see [DeepWrecks].
        DeepWrecks.enrich(chunk, abyssLine) { x, z -> abyssReachesAt(chunk, x, z) }
        // And then whatever the Age's instability bought, which is the register's own pass rather than
        // this hook's: the order those steps run in is a fact about §5, not about chunk generation.
        consequence.writeInto(level, chunk)
        clearWhatFellToTheFloor(chunk)
        // And again last, for what structures and the features put at the sea's level or under it.
        PlasmaSea.consume(this, chunk)
        // Last of all, so nothing laid after can put back what the book banned.
        BannedBlocks.sweep(level, chunk, banned)
    }

    /** Lays [chunk], decorated and all its neighbours with it, wholly of what the book said: `all stone age`. */
    fun layWholly(chunk: ChunkAccess) {
        wholly?.lay(chunk)
    }

    /**
     * Takes up anything lying on the floor of the void with nothing over it — a street's edge laid over an
     * empty column, which terrain matching drapes onto the bottom of the world.
     *
     * **Exact rather than a guess**: in a column with ground there is always something higher, so only a
     * column holding nothing but a few blocks at the floor can match, and in an Age with ground beneath all
     * of its land no column ever does.
     */
    private fun clearWhatFellToTheFloor(chunk: ChunkAccess) {
        val air = Blocks.AIR.defaultBlockState()
        val position = BlockPos.MutableBlockPos()
        for (column in 0..<CHUNK_COLUMNS) {
            val localX = column % CHUNK_WIDTH
            val localZ = column / CHUNK_WIDTH
            val firstFree = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, localX, localZ)
            val holdsOnlyWhatFell = firstFree > chunk.minY && firstFree <= chunk.minY + FALLEN_BAND
            if (!holdsOnlyWhatFell) continue
            for (y in chunk.minY..firstFree) {
                position.set(localX, y, localZ)
                chunk.setBlockState(position, air)
            }
        }
    }

    /**
     * The animals a chunk is made with — [ChunkGenerationSpawns], vanilla's pass over the Age's own list.
     *
     * **Ours wherever vanilla's cannot see the Age.** Vanilla's reads the biome's list straight off the
     * environment rather than through [getMobsAt], so the whole of `Spawns.LIVES` was invisible to it —
     * `deserted` left five horses standing where the chunk was made, and `cats everywhere` filled the cap
     * with vanilla's animals before a cat could come. And where the shape is ours vanilla's runs not at all:
     * its settings switch it off ([co.voik.agesandtheart.worldgen.settingsFor]), since it would consult a
     * [NoiseChunk] our shapes never build, and an Age of our own rock was made with no animals in it.
     *
     * Vanilla's rock that said nothing of what lives here keeps vanilla's own pass, and its settings, which
     * say whether that world populates a fresh chunk.
     */
    override fun spawnOriginalMobs(level: WorldGenRegion) {
        val isOurShape = rock is AgeRock.Ours
        val living = lives
        if (!isOurShape && living == null && !incongruity.spawns) return super.spawnOriginalMobs(level)
        // Deprecated in vanilla with no replacement, and vanilla still calls it.
        @Suppress("DEPRECATION")
        if (!isOurShape && generatorSettings().value().disableMobGeneration()) return
        val center = level.center
        val random = WorldgenRandom(LegacyRandomSource(RandomSupport.generateUniqueSeed()))
        random.setDecorationSeed(level.seed, center.minBlockX, center.minBlockZ)
        ChunkGenerationSpawns.spawn(level, creaturesMadeWith(level, living), random, anywhere = incongruity.spawns, herded = ::herds)
    }

    /**
     * The creatures a chunk is made with: the biome's list with the sentence applied, as the runtime
     * spawner offers them, or the biome's alone where [living] is null — asked the way vanilla's own pass
     * asks, at the chunk's centre.
     *
     * **26.3 moved a biome's spawners off the biome** and onto `NATURAL_MOB_SPAWNS`, an environment
     * attribute like the sky's colour or the fog's. Read positionally here because that is what the
     * attribute is — a layer may answer differently at two places in one biome.
     *
     * The situation is the surface in daylight because that is what this pass places — animals, out in the
     * open, before there is any lighting to ask about.
     */
    private fun creaturesMadeWith(
        level: WorldGenRegion,
        living: Spawns.Living?,
    ): WeightedList<MobSpawnSettings.SpawnerData> {
        val at = level.center.worldPosition.atY(level.maxY)
        // An incongruous Age is made with every creature any of its biomes offers, of every kind: fish on the
        // hillside and monsters standing in the sun from the moment the ground exists.
        val offered = if (incongruity.spawns) madeAnywhere else level.environmentAttributes()
            .getValue(EnvironmentAttributes.NATURAL_MOB_SPAWNS, at)
            .getMobsToSpawn(MobCategory.CREATURE)
        if (living == null) return offered
        return living.at(
            level.getBiome(at).unwrapKey().orElse(null)?.identifier(),
            MobCategory.CREATURE,
            Spawns.Situation(at = at, skyIsOpen = true, brightness = FULLY_LIT),
            offered,
        )
    }

    /** The superclass renders noise-router values in F3, which describe terrain a field Age does not have. */
    override fun addDebugScreenInfo(
        info: MutableList<String>,
        randomState: RandomState,
        pos: BlockPos,
        samplers: SamplerContext,
    ) {
        if (rock !is AgeRock.Ours) super.addDebugScreenInfo(info, randomState, pos, samplers)
    }

    // getGenDepth / getSeaLevel / getMinY are deliberately NOT overridden: the superclass answers all three
    // from `generatorSettings()`, which is ours (see `worldgen.settingsFor`). That makes `getSeaLevel` return the
    // *coerced* sea level, so a void sea answers the world floor rather than `Int.MIN_VALUE`.

    companion object {
        private const val CHUNK_WIDTH = 16

        /** How far a structure standing on the sea bed may sit above it, or a floating one below the surface. */
        private const val SETTLES_INTO_THE_BED = 3

        /** A block's chunk coordinate is its own shifted down by this. */
        private const val SECTION_SHIFT = 4
        private const val CHUNK_COLUMNS = CHUNK_WIDTH * CHUNK_WIDTH

        /** How far past a piece hanging over the void there may be ground for it to be carried to. */
        private const val SUPPORT_REACH = 8

        /** Vanilla's own for a pool element that does not say: its floor stands a block above its box. */
        private const val ORDINARY_GROUND_LEVEL_DELTA = 1

        /** How near the floor of the void a block has to lie, with nothing over it, to count as fallen. */
        private const val FALLEN_BAND = 4

        /** What a place is taken as when there is no level to ask — nothing is refused for its light. */
        private const val FULLY_LIT = 15

        // Declared before CODEC, and it must be: a companion initialises top to bottom, so CODEC reading
        // this from below would read a null.
        // One set per territory. It was a map keyed by `GenerationStep.Carving` until vanilla collapsed
        // its two carving passes into one; only the air half was ever populated, so nothing was lost.
        private val CARVER_SETS: Codec<HolderSet<WorldCarver>> =
            RegistryCodecs.holderSet(Registries.CARVER)

        val CODEC: MapCodec<AgeChunkGenerator> = RecordCodecBuilder.mapCodec { instance ->
            instance.group(
                BiomeSource.CODEC.fieldOf("biome_source").forGetter { it.biomes },
                AgeRock.MAP_CODEC.forGetter { it.rock },
                SeaFill.CODEC.forGetter { it.writtenSea },
                // Optional so field Ages serialised before palettes existed still load.
                MaterialRule.DIRECT_CODEC.optionalFieldOf("surface_rule", SurfacingStrategy.SUPPRESSED)
                    .forGetter { it.surfaceRule },
                // One carver set per carving, since carving is set-valued.
                CARVER_SETS.listOf()
                    .optionalFieldOf("carvers", listOf(HolderSet.direct())).forGetter { it.carvers },
                RegionMap.MAP_CODEC.codec().optionalFieldOf("underground", RegionMap.whole())
                    .forGetter { it.underground },
                // Absent means "a flat table at the sea's own level", derived at construction. A list, since
                // hydrology divides with the carving it belongs to.
                WaterTable.CODEC.codec().listOf()
                    .optionalFieldOf("water_table", emptyList()).forGetter { it.waterTables },
                // `StructureSet.CODEC` rather than a homogeneous list: this writes a key for one of
                // vanilla's and the whole set inline for one of ours, which a registry list cannot do.
                StructureSet.CODEC.listOf()
                    .optionalFieldOf("structure_sets", emptyList())
                    .forGetter { it.structureSets },
                // Absent for a one-biome Age, which has no climate to describe.
                NoiseGeneratorSettings.CODEC.optionalFieldOf("climate")
                    .forGetter { Optional.ofNullable(it.climate) },
                TerrainFill.CODEC.optionalFieldOf("terrain_fill", TerrainFill.PLAIN).forGetter { it.fill },
                // Absent means the layout every Age had before the band became a choice — see [VerticalWindow].
                VerticalWindow.CODEC.optionalFieldOf("window", VerticalWindow.DEFAULT).forGetter { it.window },
                // The same four optional keys, written by the object they belong to — see
                // [Consequence.MAP_CODEC]. Names, defaults and order are unchanged, so an Age serialised
                // before this reads back identically.
                Consequence.MAP_CODEC.forGetter { it.consequence },
                // Absent for every Age that asked for no shape of ours over its rock.
                Overlay.CODEC.codec().optionalFieldOf("overlay", Overlay.NONE).forGetter { it.overlay },
            ).apply(instance) { biomes, rock, seaFill, rule, carvers, underground, tables, structures, climate,
                                fill, window, bought, overlay ->
                AgeChunkGenerator(
                    biomes, rock, seaFill, rule, carvers, underground, tables, structures,
                    climate.orElse(null), fill, window,
                    bought = bought,
                    overlay = overlay,
                )
            }
        }

        /** Half a chunk, so a chunk is judged by its middle rather than its corner. */
        private const val BLOCKS_PER_SECTION = 16

        /** One column of margin all round, which is what asking "what is beside this" costs. */
        private const val LINING_MARGIN = 1
        private const val LINING_SIDE = BLOCKS_PER_SECTION + 2 * LINING_MARGIN

        // Carvers reach this many chunks out, so a cave system crosses borders. Vanilla's own figure.
        private const val CARVE_REACH_CHUNKS = 8

        private const val BLOCKS_ACROSS_A_CHUNK = 16

        /** A world column's offset within its chunk, as a mask. */
        private const val CHUNK_MASK = BLOCKS_ACROSS_A_CHUNK - 1

        /** What a carved block's density reads as: a cut is open, whatever the shape said. */
        private const val NO_CAVE_DENSITY = 0.0

        /** What the aquifer is told of a cave the field left open, as [FieldFill] tells it. */
        private const val HOLLOW_DENSITY = -1.0

        // What the field lays down before the palette repaints it.
        private val AIR: BlockState = Blocks.AIR.defaultBlockState()
    }
}

/**
 * The same lookup, showing only the sets in [allowed] — what lets an Age name its structures without
 * giving up vanilla's own state builder. Tags pass through untouched, nothing consulting them here.
 */
private fun HolderLookup<StructureSet>.restrictedTo(allowed: List<Holder<StructureSet>>): HolderLookup<StructureSet> {
    val whole = this
    return object : HolderLookup<StructureSet> {
        override fun listElements(): Stream<Holder.Reference<StructureSet>> =
            whole.listElements().filter { it in allowed }

        override fun listTags(): Stream<HolderSet.Named<StructureSet>> = whole.listTags()

        override fun get(key: ResourceKey<StructureSet>): Optional<Holder.Reference<StructureSet>> =
            whole.get(key).filter { it in allowed }

        override fun get(tag: TagKey<StructureSet>): Optional<HolderSet.Named<StructureSet>> = whole.get(tag)
    }
}
