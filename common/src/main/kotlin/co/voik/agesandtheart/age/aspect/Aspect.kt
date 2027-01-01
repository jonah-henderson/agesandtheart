package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.worldgen.biome.ClimateAxis
import net.minecraft.core.Registry
import net.minecraft.resources.ResourceKey
import net.minecraft.util.StringRepresentable

/**
 * Every parameter in the world whose value is a block, by name — see [Parameter.material].
 *
 * Lazy rather than eager: each preset enum names [Aspect] in its own initialiser, so building this while
 * `Aspect` is still loading would leave the two classes waiting on each other.
 */
val MATERIAL_PARAMETERS: Set<String> by lazy {
    Aspect.entries
        .flatMap { it.understood }
        .filter { it.material }
        .map { it.name }
        .toSet()
}

/**
 * Every parameter name that is a **range** wherever it is understood — the ones a word bends rather than
 * decides when it does not narrow (`spannedIn` in `age/resolution/Steering.kt`). Lazy for [MATERIAL_PARAMETERS]' reason.
 */
val RANGED_PARAMETERS: Set<String> by lazy {
    Aspect.entries
        .flatMap { it.understood }
        .groupBy { it.name }
        .filterValues { sharing -> sharing.all { it.holds == Holds.RANGE } }
        .keys
}

/** What an aspect that cannot divide has, there being nothing to be companionable with. */
private const val NO_APPETITE = 0.0

/**
 * The parts an Age is assembled from — one preset each, chosen independently (world model §2).
 *
 * **A new aspect is appended, never inserted.** [co.voik.agesandtheart.age.AgeCharacter.mapFor] and
 * [co.voik.agesandtheart.age.resolution.Resolving] both stride their seeds on `ordinal`, so inserting one would
 * silently move the territories and draws of every Age already written.
 */
enum class Aspect(
    val key: String,
    /**
     * **What this aspect's own answer holds** (`the-world-model.md` §2), or [Holds.NOTHING] where it has
     * none of its own and is a group of properties and nothing else — a surface and the air are simply
     * where their properties were left.
     *
     * A preset and a referent were never two things: one is a closed catalogue and the other an open one,
     * which [open] answers on its own, so both are [Holds.CATALOGUE].
     */
    val holds: Holds = Holds.NOTHING,
    /**
     * Whether this aspect's value is a registry object rather than a preset written in Kotlin —
     * which decides whether §8's derived vocabulary can reach the aspect at all.
     *
     * Stated rather than derived from [holds], and that is the open-against-closed half of a catalogue: a
     * sea's value *is* a block and a biome's members are registry entries, where a terrain's shapes and a
     * phenomenon's processes are bundles we wrote.
     */
    val open: Boolean = false,
    /**
     * Whether an answer here may be **laid across the map** rather than held everywhere at once (§2).
     *
     * A spatial population satisfies a contradiction by holding each claim somewhere; a singular one has
     * nowhere to put a second answer, so one is displaced and charged for (§8). It needs two things a plain
     * population does not, and `Spread` is both: how much ground each member covers, and what the boundary
     * between them looks like.
     *
     * Two claims, not one: a sky *cannot* divide (a world has one sky over it), where structures *need not*
     * (vanilla places each set against the whole dimension, its biome predicates doing the rest). Biomes
     * never divide, one climate table spanning the world however many terrains carve it up; the surface
     * *could* follow the terrain's division and does not yet; the air divides by **biome** rather than by
     * territory, which is a scope the grammar has and the composition does not (`in <biome>`, world model §3); and
     * phenomena are **sited rather than divided** (§5.2) — a process happens at a place and spreads from
     * it, which is not a territory with a boundary however much it sounds like one.
     */
    val spatial: Boolean = false,
    /**
     * Whether this part of the world is **made of** something, and so admits a material where a term is
     * wanted — `land of blackstone`, `a sea of ice`.
     *
     * Being made of a substance is shared, which is why a block is its own page class rather than a term
     * per aspect: the *section* decides whether `ice` means a sea or a stone.
     */
    val madeOfSomething: Boolean = false,
    /**
     * How readily this aspect takes on a second preset the sentence merely happened to like as well — the
     * harmonious division, as opposed to the one settling a contradiction.
     *
     * Terrain is the most reluctant because nothing interpolates between a floating island and a plain;
     * they meet at a seam, and a world full of seams reads as broken rather than varied. Anything that
     * cannot divide has none by construction, and a climate's second territory only ever arrives from a
     * fracture, which is charged by definition.
     */
    val appetiteForCompany: Double = NO_APPETITE,
    /**
     * Whether an answer nobody narrowed is drawn only between the **readiest** member and what some word
     * leans towards, rather than among every member — so a sea nobody asked for is water, and a magma sea
     * needs a word that wants one.
     */
    val keepsItsReadiestUnasked: Boolean = false,
    /**
     * What a **writer** calls this part of the world, where that differs from [key].
     *
     * **Pack content and commands are pages; saves are keys.** A word file's `aspects`, a
     * `preset_tags/<page>.json`, a `derivation/<page>.json` and `/age compose` are all read by people or
     * re-read from the pack on every load, so a better word may replace them at the cost of editing what
     * ships. [key] is what an Age is *recorded* under — the `options` and `spread` map keys a save holds —
     * and must not move once an Age has been written with it.
     *
     * `terrain` became `landmass`, `carvers` became `rock` and `spawns` became `inhabitants` for readability, and
     * each rename was a save-format change until the two were separated.
     */
    page: String? = null,
) : StringRepresentable {
    /** The shape of the rock. */
    TERRAIN("terrain", Holds.CATALOGUE, spatial = true, madeOfSomething = true, appetiteForCompany = 0.12,
        page = "landmass"),

    /** What fills the space the shape leaves — sea, lava, nothing. */
    SEA("sea", Holds.CATALOGUE, open = true, spatial = true, madeOfSomething = true, appetiteForCompany = 0.18,
        keepsItsReadiestUnasked = true),

    /**
     * What has been cut back out of the rock, and where water stands in what was cut.
     *
     * **Said `rock` rather than `depths`**, because a carver runs wherever there is stone to cut and not
     * only below: the four answers here — solid, porous, caved, flooded — are what the stone itself is
     * like, where [UNDERGROUND] is a place built beneath it.
     */
    CARVERS("carvers", Holds.CATALOGUE, spatial = true, appetiteForCompany = 0.25, page = "rock"),

    /**
     * What is built into the rock beneath the surface — nothing, Minecraft's own noise caves, or halls.
     *
     * **Not spatial, where [CARVERS] is.** A carve pattern can hold one stretch of country and another
     * pattern the next, but an underground claims a *band* of the world (`Roofed`), and an Age has one set
     * of heights however many territories divide its rock.
     */
    UNDERGROUND("underground", Holds.CATALOGUE, appetiteForCompany = 0.2),

    /** Which biomes it grows. */
    BIOMES("biomes", Holds.WEIGHTED_SET, open = true),

    /** The vault itself: what colour it is, what cloud hangs in it, how much light it lets down. */
    SKY("sky"),

    /** What may be built here. */
    STRUCTURES("structures", Holds.WEIGHTED_SET, open = true, madeOfSomething = true),

    /** The coordinates its biomes are looked up at — how hot it is, and how wet. */
    CLIMATE("climate", Holds.POPULATION, spatial = true),

    /** What the ground wears over whatever it is made of. */
    SURFACE("surface", madeOfSomething = true),

    /** What grows and forms in it: ores, flora, lakes, springs. */
    FEATURES("features", Holds.WEIGHTED_SET, open = true),

    /** What lives in it. */
    SPAWNS("spawns", Holds.WEIGHTED_SET, open = true, page = "inhabitants"),

    /**
     * What the air looks like and does — its fog, its tint, what hangs in it.
     *
     * **Its page shadows the block `minecraft:air`**, which is the one name collision the aspect list has.
     * The page wins, deliberately: a writer saying `air` means the part of the world far more often than
     * they mean the block, and the block is still reachable by its full id — every derived word answers to
     * that as well as to its bare path.
     */
    AIR("air"),

    /** What being *in* the water is like. Its own part of the world, where the sea is which fluid. */
    WATERS("waters"),

    /** What falls out of the air. */
    WEATHER("weather"),

    /** Each star this world goes round. */
    SUN("sun", Holds.POPULATION),

    /** Each thing that circles it. */
    MOON("moon", Holds.POPULATION),

    /** The field behind it all. */
    STARS("stars"),

    /**
     * What the grass of this world is coloured.
     *
     * **Its own aspect, and separate from [LEAVES] on purpose.** Nobody saying "purple grass" means the
     * leaves as well, so one word for both would be wrong far more often than it was convenient. A writer
     * who wants the whole world recoloured says both.
     *
     * **Sited, which is most of what it is for.** `purple grass in swamp` is the interesting sentence, and
     * it costs nothing here: the parameter is `perBiome`, and `Atmosphere.cornersOf` already gathers every
     * biome any confined clause named.
     *
     * A level cannot repaint a biome — it borrows the registry's, and repainting `minecraft:forest` would
     * repaint the overworld's too — so this crosses on the look and is answered per level. See
     * `co.voik.ephemeris.client.GroundTints`.
     */
    GRASS("grass"),

    /** What its leaves are coloured, and its litter and dead brush with them. See [GRASS]. */
    LEAVES("leaves"),

    /**
     * The curtain that stands in it on some nights.
     *
     * **Its own aspect rather than a corner of the vault**, for the same reason the stars have one: it is a
     * separate thing overhead, and a writer aiming a clause at it — `red and green aurora` — must be able to
     * say the colours are the *curtain's* and not the sky's. `Vocabulary.aimingPages` mints the page, which
     * is also why there is no `art/word/aurora.json`: an aspect already is its page, and naming it
     * asks for one.
     *
     * **Describing it asserts it, and so does naming it.** It holds nothing, so no clause can mint a member the way a
     * clause mints a sun; what it has is parameters, and anything set on one — or the bare page — is a writer saying the Age has an aurora. See
     * [AuroraAspect.auroraIn].
     */
    AURORA("aurora"),

    /**
     * The bow that stands opposite the Age's light when the weather makes one.
     *
     * **Its own aspect for the aurora's reason**: a writer aiming a clause at it — `red and yellow rainbow`
     * — must be able to say the colours are the *bow's* and not the sky's. `DerivedWords.aspectPages` mints
     * the page, which is why there is no `art/word/rainbow.json`; naming it asks for one, and said of anything whose
     * colours may turn (`rainbow sky`) it means them turning instead.
     *
     * **Describing it asserts it, and so does naming it**, likewise. It holds nothing, so no clause can mint a
     * member the way a clause mints a sun; what it has is parameters, and anything set on one — or the bare
     * page — is a writer saying the Age has bows. See [RainbowAspect.rainbowIn].
     *
     * **Almost nothing about where it goes is written here**, which is the whole of what makes it cheap: a
     * bow is a circle about the point opposite whatever lights it, so an Age with two suns has two of them
     * and one whose sun climbs past the arc's own radius has none at midday. Neither is a case anything
     * here or in Ephemeris was taught.
     */
    RAINBOW("rainbow"),

    /**
     * What *happens* here: storms, meteors, a rising sea (design §5.2).
     *
     * The one aspect a sentence fills *and* consequences arrive at: a meteor storm you wrote is a hazard
     * you prepared for, and one you did not write is the Age telling you something is wrong (§7.7).
     */
    PHENOMENA("phenomena", Holds.WEIGHTED_SET),

    /**
     * What the clouds over this world are coloured.
     *
     * **Its own aspect rather than a second colour on the vault** (Jonah, 2026-08-31). The sky and the
     * clouds in it are two things a writer means separately — *blue sky, green clouds* has to be sayable —
     * and while they shared an aspect neither could be `colour`, so both had to be named outright in every
     * colour word. The same argument that gave the grass and the leaves one each.
     *
     * **Appended rather than slotted beside [SKY]**, which the note at the top of this file requires: the
     * seeds stride on `ordinal`, so an aspect inserted anywhere but the end moves the draws of every Age
     * already written.
     */
    CLOUD("cloud", page = "clouds"),

    /**
     * How hard the world pulls things down — its own part of the world, since nothing else it holds bears on
     * it. Appended, for [CLOUD]'s reason.
     */
    GRAVITY("gravity"),

    /**
     * The Age's own rings, arching overhead and never moving ([PlanetaryRingsAspect]). Its own aspect for the
     * aurora's reason, and appended for [CLOUD]'s. Two words, since `rings` is the stone formation.
     */
    PLANETARY_RINGS("planetary_rings"),
    ;

    /** What a writer calls this part of the world — [key] where no other name was given. */
    val page: String = page ?: key

    /**
     * Every preset for this aspect written in Kotlin — the whole pool for a closed aspect, and none of it
     * for an open one, whose pool is data. **Ask the vocabulary rather than this** unless you mean the
     * authored ones specifically: an open aspect answers `emptyList()` and would resolve to nothing.
     *
     * A computed `when` rather than a stored list, because each of these enums names [Aspect] in its own
     * initialiser and an eager list would have the two classes waiting on each other.
     */
    val authored: List<AuthoredPreset>
        get() = when (this) {
            TERRAIN -> Terrain.entries
            CARVERS -> Carvers.entries
            UNDERGROUND -> Underground.entries
            // Nothing to choose between: a climate and a surface are where their parameters were left, and a
            // biome or a structure set is weighed rather than chosen. See [parameters] and [Holds.WEIGHTED_SET].
            PHENOMENA -> Phenomenon.entries
            SEA, SKY, BIOMES, STRUCTURES, CLIMATE, SURFACE, FEATURES, SPAWNS, AIR, WATERS, WEATHER,
            SUN, MOON, STARS, GRASS, LEAVES, CLOUD, AURORA, RAINBOW, GRAVITY, PLANETARY_RINGS,
            -> emptyList()
        }

    /**
     * Parameters belonging to the **aspect itself** rather than to a preset — empty for every aspect whose
     * answer is a preset, since there the preset owns its own parameters.
     *
     * This is what an aspect with no candidates has instead. `Climate` was an enum of one member existing
     * only to hold these, which made a parameter bag wear a preset's clothes and made the composition
     * count its territories by counting a preset it always had exactly one of.
     */
    val parameters: List<Parameter>
        get() = when (this) {
            // Water boiling away is what a temperature does, not what the air is like.
            CLIMATE -> ClimateAxis.entries.map { it.parameter } + Atmosphere.EVAPORATION + Parameter.cast()
            // A biome's population is the aspect's [pool] rather than a setting; `footing` says how it
            // is *worn*, not which.
            BIOMES -> listOf(Biomes.FOOTING, Biomes.SIZE)
            SURFACE -> listOf(Surface.MATERIAL, Surface.BARE, Surface.POROSITY)
            FEATURES -> listOf(
                Features.SIZE, Features.ORE_SIZE, Features.THICKNESS, Features.HEIGHT, Features.UNIFORM, Features.BARE,
                Features.FALLEN, Features.FOLIAGE, Features.WHOLLY, Features.INCONGRUOUS, Features.CRUMBLE, Features.POROSITY, Features.DEPTH, Features.TALLNESS, Features.ALTITUDE,
                Features.ARRANGEMENT, Features.SPACING, Features.COLOUR,
            )
            AIR -> listOf(
                Atmosphere.WORLD, Atmosphere.FOG, Atmosphere.TINT, Atmosphere.MOTES, Atmosphere.HAZE, Atmosphere.DRAINED, Atmosphere.WIND, Atmosphere.FROM, Atmosphere.FORMER_UNCUT_SNOW,
                Prism.COLOURS_CYCLING, Prism.LIGHT_COLOUR_CYCLING, Prism.COLOUR_CYCLE_PACE,
            )
            WATERS -> listOf(Atmosphere.MURK, Atmosphere.WATERCOLOUR, Fishing.TREASURE, Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE)
            WEATHER -> listOf(Atmosphere.RAINFALL, Atmosphere.THUNDER, Atmosphere.RAINPACE)
            SUN -> listOf(
                SkyBodies.ABSENT, SkyBodies.BODYSIZE, SkyBodies.SUNCOLOUR, SkyBodies.RISING, SkyBodies.SETTING, SkyBodies.PATH,
                SkyBodies.HORIZON, SkyBodies.STILL, SkyBodies.BODYPACE, SkyBodies.BODYLIGHT, Parameter.cast(), Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE,
            )
            MOON -> listOf(
                SkyBodies.ABSENT, SkyBodies.BODYSIZE, SkyBodies.MOONCOLOUR, SkyBodies.RISING, SkyBodies.SETTING, SkyBodies.PATH, SkyBodies.PULL,
                SkyBodies.HORIZON, SkyBodies.STILL, SkyBodies.BODYPACE, SkyBodies.UNLIT, SkyBodies.BODYLIGHT, EclipsingMoons.FREQUENCY, Parameter.cast(),
                Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE,
            )
            STARS -> listOf(
                SkyBodies.STARS, SkyBodies.STARGLOW, SkyBodies.STARCOLOUR, Atmosphere.FADES, Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE,
                SkyBodies.STARPACE, SkyBodies.STARS_STILL, SkyBodies.STARSIZE,
            )
            GRASS -> listOf(Atmosphere.GRASSCOLOUR, Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE)
            LEAVES -> listOf(Atmosphere.LEAFCOLOUR, Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE)
            AURORA -> listOf(
                AuroraAspect.AURORACOLOUR,
                AuroraAspect.AURORAGLOW,
                AuroraAspect.AURORASIZE,
                AuroraAspect.AURORAALTITUDE,
                AuroraAspect.AURORAFREQUENCY,
                AuroraAspect.AURORAWARMTH,
                Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE,
            )
            RAINBOW -> listOf(
                RainbowAspect.RAINBOWCOLOUR,
                RainbowAspect.RAINBOWGLOW,
                RainbowAspect.RAINBOWSIZE,
                RainbowAspect.RAINBOWFREQUENCY,
                RainbowAspect.RAINBOWRAIN,
            )
            // `sealed` picks the Age's dimension type, so it sits here rather than on `Atmosphere`: it is
            // chosen when the Age is *made* and baked into a pre-authored file, where every atmosphere dial
            // is laid over a level that is already open — which is also why it cannot be confined to a biome.
            SKY -> listOf(
                Atmosphere.SKY,
                Atmosphere.FADES,
                Sky.WORLD,
                Sky.SEALED,
                Sky.TORN,
                Drift.SHIFTING,
                Drift.PACE,
                Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE,
            )
            CLOUD -> listOf(
                Atmosphere.CLOUD, Atmosphere.CEILING, Atmosphere.CLOUDS_ABSENT, Atmosphere.CLOUDPACE, Atmosphere.CLOUDS_STILL,
                Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE, CloudShape.COVER, CloudShape.CLUMPING, CloudShape.TORN, CloudShape.SIZE, CloudShape.POROSITY,
            )
            GRAVITY -> listOf(Gravity.PULL)
            PLANETARY_RINGS -> listOf(
                PlanetaryRingsAspect.PRESENT,
                PlanetaryRingsAspect.RINGSCOLOUR,
                PlanetaryRingsAspect.RINGSGLOW,
                PlanetaryRingsAspect.RINGSSIZE,
                PlanetaryRingsAspect.RINGSALTITUDE,
                PlanetaryRingsAspect.RINGSDENSITY,
                Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE,
            )
            SEA -> listOf(Sea.DEPTH, Sea.CLIMBING, Sea.POROSITY, Sea.FORMER_DEPTHS)
            // What holds of every landform and every creature, whichever is seated or lives there.
            TERRAIN -> listOf(
                Terrain.TORN, Terrain.POROSITY, Terrain.INCONGRUOUS, Terrain.FORMER_SIZES, Terrain.VARIETY, Terrain.FORMER_LAND, Terrain.PATCHWORK,
                Terrain.FORMER_WEAR, Terrain.FORMER_LAYOUT, Terrain.FORMER_UNSAID_WEAR, Terrain.FORMER_CAVES, Terrain.FORMER_EASING,
                Terrain.FORMER_ISLANDS, Terrain.FORMER_ISLAND_WEAR, Terrain.FORMER_BARE_WINDSWEPT, Terrain.FORMER_UNSPACED_SHAPES,
                Terrain.FORMER_WATER_EASING,
            )
            SPAWNS -> listOf(
                Spawns.STILL, Spawns.CHARGED, Spawns.WOOL, Spawns.HERD, Spawns.PACE, Spawns.STRENGTH, Spawns.SIZE, Spawns.INCONGRUOUS,
                Spawns.CAPS, Spawns.NONE_BELOW, Spawns.VARIETY, Spawns.COLOUR, Spawns.DISPOSITION,
            )
            STRUCTURES -> listOf(Structures.ABANDONED, Structures.INCONGRUOUS, Structures.MATERIAL, Structures.WHOLLY, Structures.SPACING, Structures.SIZE, Structures.HEIGHT, Structures.CRUMBLE, Structures.CHARRED, Structures.POROSITY, Structures.VARIETY,
                Structures.FORMER_INCONGRUOUS_HEIGHTS)
            UNDERGROUND -> listOf(Underground.DEPTH, Underground.VEINS, Underground.FORMER_NOISE_CAVES)
            // Each phenomenon carries the dials it has (`Phenomenon.parameters`), since an inferno has no "how often"
            // and only the overgrowth grows. **But its colours turning**, which a bare `prismatic` says of every
            // phenomenon at once, and only those that have colours to turn heed.
            PHENOMENA -> listOf(Prism.COLOURS_CYCLING, Prism.COLOUR_CYCLE_PACE, Phenomena.COMPASSES_SPIN)
            CARVERS -> emptyList()
        }

    /**
     * **Every parameter this aspect understands** — its own, and those its presets carry.
     *
     * Written out in four places before this existed, which is three chances for one of them to drift from
     * the others. [authored] is a list of [AuthoredPreset], so a preset's `parameters` here and the
     * `ownParameters` that [Taggable.honoursParameterNamed] reads are the same list.
     *
     * A `get()` rather than a stored value or a `by lazy`, and that is load-bearing: every preset enum names
     * [Aspect] in its own initialiser, so anything computed while `Aspect` is still loading leaves the two
     * waiting on each other. It is the same trap [MATERIAL_PARAMETERS] is lazy for.
     */
    val understood: List<Parameter> get() = parameters + authored.flatMap { it.parameters }

    /**
     * Whether this part of the world may be made of [named] — asked of whatever material parameters it has,
     * and true where it has none.
     *
     * **The sea is why this is not simply `Word.aspects`.** A solid does not volunteer for the sea and
     * still reaches it by being aimed there (`DerivedWords.substance`), so a block's declared aspects are
     * deliberately narrower than where it may be laid. What decides is the parameter that would hold it: the
     * rock refuses anything a player would fall through ([Materials]). The sea has no material parameter, so
     * it asks [Materials.makesASea] itself.
     */
    fun canBeMadeOf(named: String): Boolean {
        val everyMaterialAccepts = understood.filter { it.material }.all { it.accepts(named) }
        val aSeaCannotBeIt = this == SEA && !Materials.makesASea(named)
        return everyMaterialAccepts && !aSeaCannotBeIt
    }

    /**
     * Whether a parameter by this name means anything here — its own [parameters], or a parameter one of its
     * presets offers.
     *
     * Static, and deliberately so: this is asked while the vocabulary is still being built, before there
     * is a corpus to ask. It sees less than [co.voik.agesandtheart.age.word.Vocabulary.turnsAParameter], which
     * can also reach an open aspect's data presets — but every steering parameter an open aspect has is one of
     * its parameters, so for the question of *which aspect owns a name* the two agree.
     */
    fun ownsParameterNamed(name: String): Boolean = understood.any { it.name == name }

    /** Whether a parameter by this name is one each member here holds for itself — [Parameter.ownedByEachMember]. */
    fun ownsMemberParameterNamed(name: String): Boolean = understood.any { it.name == name && it.ownedByEachMember }

    /**
     * The registry this aspect's presets are entries of, or null where they are designs this pack wrote.
     *
     * **Asked of [presetFor] rather than listed**, so the pairing stays declared exactly once — on each
     * [RegistryReference], where a `Sea` already says it is a block and a `Biome` that it is a biome. This
     * is that same statement read from the aspect's side, which is the side a word arrives from: a derived
     * word says only which registry it is an entry of, and the aspects it can answer for fall out.
     *
     * Lazy because every preset enum names an [Aspect] in its own initialiser, so resolving one while this
     * class is still loading would leave the two waiting on each other — the same trap [MATERIAL_PARAMETERS]
     * carries a note about.
     */
    val presetsAreEntriesOf: ResourceKey<out Registry<*>>? by lazy {
        (presetFor(ANY_REGISTRY_ENTRY) as? RegistryReference)?.registry
    }

    /**
     * Where this aspect's members are held, or null where it holds no population.
     *
     * **A field rather than a search**: an aspect either has a pool or it does not.
     */
    val pool: Pool?
        get() = when (this) {
            BIOMES -> Biomes.GROWN
            STRUCTURES -> Structures.BUILT
            FEATURES -> Features.PLACES
            SPAWNS -> Spawns.LIVES
            PHENOMENA -> Phenomena.HAPPENS
            TERRAIN, SEA, CARVERS, UNDERGROUND, SKY, CLIMATE, SURFACE,
            AIR, WATERS, WEATHER, SUN, MOON, STARS, GRASS, LEAVES, CLOUD, AURORA, RAINBOW, GRAVITY, PLANETARY_RINGS,
            -> null
        }

    /**
     * Whether [key] is one of *this* aspect's presets, by exact name.
     *
     * Asked of [authored] rather than [presetFor], and that is the whole of why this is safe: an open
     * aspect makes a preset out of any id it is handed, so `Biome.named("mountainous")` succeeds — a bare path is
     * a valid identifier — and asking every aspect whether it knows `mountainous` would widen a terrain word into
     * the biomes, the spawns, the features and the structures at once. An authored list cannot do that.
     */
    fun ownsPresetNamed(key: String): Boolean = authored.any { it.key == key }

    /** Whether nothing is ever drawn to fill this aspect: its answer is its members or its properties. */
    val seatsNothing: Boolean get() = holds != Holds.CATALOGUE

    /**
     * Whether this aspect's members are **described into being** rather than drawn from a pool — so what a
     * composition stores for it *is* the roll, one entry per member (`the-world-model.md` §2).
     *
     * Exactly [Holds.POPULATION], which is what climate becoming one bought: it seats no preset and its
     * territories can only be the entries themselves, each holding a span per axis, so it was already this
     * shape while being spelled as a special case in five places.
     */
    val membersAreDescribed: Boolean get() = holds == Holds.POPULATION

    /**
     * The preset this aspect means by [key], or null where the key names nothing it can hold — the single
     * place a key becomes a preset. An open aspect accepts an id it has never heard of and complains
     * later, where the missing content bites.
     */
    fun presetFor(key: String): Taggable? = when (this) {
        SEA -> Sea.named(key)
        BIOMES -> Biome.named(key)
        STRUCTURES -> StructureSet.named(key)
        FEATURES -> PlacedFeature.named(key)
        SPAWNS -> Spawn.named(key)
        TERRAIN -> Terrain.named(key)
        CARVERS, UNDERGROUND, SKY, CLIMATE, SURFACE, PHENOMENA,
        AIR, WATERS, WEATHER, SUN, MOON, STARS, GRASS, LEAVES, CLOUD, AURORA, RAINBOW, GRAVITY, PLANETARY_RINGS,
        -> authored.firstOrNull { it.key == key }
    }

    /**
     * Whether a clause about this may be **confined to one biome** — `spawns only slime in mushroom_fields`.
     * True where any parameter of this aspect can be sited, or where its population can, which is where
     * vanilla resolves the value through the biome.
     *
     * A phenomenon is deliberately not among them: it is *sited* rather than resolved per biome (§5.2), so
     * `in <biome>` would be the wrong scope for it entirely.
     */
    val confinable: Boolean get() = confinableParameters.isNotEmpty() || confinablePool != null

    /**
     * What a rung laid on this aspect's own page counts (Jonah, 2026-10-06): `teeming stars` is how many
     * stars there are, as `teeming villages` is how many villages. Null where nothing of the aspect is
     * counted that way.
     */
    val count: Count? get() = when (this) {
        STARS -> Count(SkyBodies.STARS, SkyBodies::starsAt)
        CLOUD -> Count(CloudShape.COVER, CloudShape::coverAt)
        else -> null
    }

    /**
     * What a rung laid on the page of a member this aspect seats counts: `few tunnels` is how many tunnels there are.
     * Null where a member's page takes no amount.
     */
    val memberCount: Count? get() = if (this == UNDERGROUND) Count(Underground.DENSITY, Underground::densityAt) else null

    /** A parameter a rung counts, and where a multiple of vanilla's amount stands on it. */
    class Count(val parameter: Parameter, val at: (Double) -> Double)

    /**
     * This aspect's population where a claim on it may be sited, and null otherwise — the other half of
     * [confinable], which was all of it while a population was stored in a parameter of its own.
     */
    val confinablePool: Pool? get() = pool?.takeIf { it.confinable }

    /**
     * The parameters of this aspect a claim may be sited on — what [confinable] is the existence of.
     *
     * Derived rather than listed, so a parameter that gains or loses siting says so in one place. This
     * replaced a hand-kept list on `Atmosphere` that had already drifted from the `when` above it.
     */
    val confinableParameters: List<Parameter>
        get() = understood.filter { it.confinable }

    override fun getSerializedName(): String = key

    companion object {
        /** The aspect whose page is [page] — `landmass`, `rock` — or null where there is none. */
        fun byPage(page: String): Aspect? = Aspect.entries.firstOrNull { it.page == page }

        /**
         * A well-formed id belonging to no registry in particular, for asking an aspect what *kind* of
         * thing it holds without having a thing in hand. An open aspect parses any id into its own preset,
         * which is exactly the property being used here; a closed one has never heard of it and says so.
         */
        private const val ANY_REGISTRY_ENTRY = "minecraft:any"
    }
}
