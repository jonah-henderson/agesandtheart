package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.age.AgeTemplate
import net.minecraft.core.registries.Registries
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.attribute.EnvironmentAttribute
import net.minecraft.world.attribute.EnvironmentAttributeMap
import net.minecraft.world.attribute.EnvironmentAttributeSystem
import net.minecraft.world.attribute.EnvironmentAttributes
import co.voik.ephemeris.Rgba
import co.voik.ephemeris.sky.LevelLook
import co.voik.ephemeris.sky.Look
import co.voik.ephemeris.sky.PatchedColours
import co.voik.ephemeris.sky.RainLook
import co.voik.ephemeris.sky.SkySpec
import co.voik.ephemeris.sky.Wind
import kotlin.math.pow
import kotlin.random.Random
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier

/**
 * What the air does to you (vanilla's `EnvironmentAttributeMap`) — **whatever the dimension
 * and its biomes would do**, until a sentence says otherwise.
 *
 * An aspect of its own rather than parameters on [Biomes], because it is not a population: it says nothing
 * about which biomes an Age holds, only what standing in one is like. Folding it in would make a
 * population carry a large payload that is not a population, which is the shape the world model
 * moves away from (§2).
 *
 * **The system is a stack of layers**, each modifying the value the one below produced — a constant layer
 * for the dimension, a positional one for the biomes, then the timeline and the weather. An Age's own
 * answer is one more constant layer **on top**, which is why saying nothing costs nothing: an empty layer
 * changes no value at all.
 */
object Atmosphere {

    /** Whether standing water boils away, as it does in the nether. */
    val EVAPORATION = Parameter.flag("evaporation", help = "Whether standing water boils away, as it does in the nether.").perBiome()

    /**
     * The three the eye sees, each taking one of [Colour]'s nine.
     *
     * **A colour and not a hex triple** — §3.2's rule at its least arguable: "green" is a thing a person
     * says about a sky where `#6DB563` is a fact about our arithmetic.
     */
    val SKY = colour("colour", "The colour of the sky itself.")
    val FOG = colour("colour", "The colour of the air and its fog.")

    /**
     * Whose air it is: how far the fog reaches, its colour and the colour of the light. `nether air`, or the template's
     * own where the book said nothing of it. What a world does to who stands in it is not its air ([BorrowedAir.PLAYED]).
     */
    val WORLD = Realms.parameter("Whose air it is: the overworld's, the nether's or the End's.")

    /** The world [parts] have the air of. */
    fun worldOf(parts: AgeParts): AgeTemplate = AgeTemplate.ofRealm(parts.optionsFor(Aspect.AIR).of(WORLD))
    val CLOUD = colour("colour", "The colour of the clouds.")

    /**
     * How close the fog closes in — **one parameter for what vanilla holds as two distances**, since a writer
     * says "thick" rather than "starting at 32 and ending at 96". The two are derived, and the granular
     * pair stays available the day a word wants it.
     */
    val HAZE = Parameter.ranged(
        "haze",
        help = "How close the fog closes in.",
        landmarks = listOf(
                Parameter.Landmark(-1.0, "clear to the horizon"),
                Parameter.Landmark(0.0, "ordinary"),
                Parameter.Landmark(1.0, "fog at arm's length"),
            ),
        ).perBiome()

    /**
     * How hard the air moves. **Unsaid is still**, so an Age behaves as a player expects until a word asks for a wind,
     * and what a written wind does is to be looked at: the clouds drift along it and the rain leans with it. Its
     * bearing is the Age's own, off the seed, swinging a little from day to day (Ephemeris' `Wind`).
     */
    val WIND = Parameter.ranged(
        "wind",
        help = "How hard the air moves.",
        landmarks = listOf(
            Parameter.Landmark(-1.0, "still"),
            Parameter.Landmark(0.0, "a steady breeze"),
            Parameter.Landmark(1.0, "as hard as it blows"),
        ),
    )

    /** Which way the wind blows from, as a point of the [Compass], or the Age's own bearing off its seed where unsaid. */
    val FROM = Parameter(
        "from",
        listOf(Parameter.DEFAULT) + Compass.POINTS.keys,
        help = "Which way the wind blows from.",
    )

    /** The wind [parts] asked for, on the bearing they asked for or one drawn from [seed], or still air where nothing asked. */
    fun windIn(parts: AgeParts, seed: Long): Wind {
        val asked = parts.optionsFor(Aspect.AIR).steer(WIND, seed) ?: return Wind.STILL
        val strength = Span.NATURAL.fractionOf(asked).toFloat()
        if (strength <= 0.0f) return Wind.STILL
        return Wind(bearingDegrees = prevailingBearingDegrees(parts, seed), strength = strength, seed = seed)
    }

    /**
     * The way the Age's wind blows towards, in degrees from east turning to south, whether or not a book wrote one —
     * so the land the wind carves lies along the wind that blows over it. A wind from north blows towards the south.
     */
    fun prevailingBearingDegrees(parts: AgeParts, seed: Long): Float =
        writtenBearingDegrees(parts) ?: (Random(seed xor WIND_SALT).nextFloat() * FULL_TURN_DEGREES)

    /** The way [parts] said the wind blows towards, in the same terms, or null where nobody said where it comes from. */
    fun writtenBearingDegrees(parts: AgeParts): Float? {
        val from = Compass.bearingOf(parts.optionsFor(Aspect.AIR).of(FROM)) ?: return null
        return (from + COMPASS_TO_DOWNWIND_DEGREES).mod(FULL_TURN_DEGREES)
    }

    /** Whether the snow lies uncut by the wind, as before generator 25. Set on every Age with a wind written before then. */
    val FORMER_UNCUT_SNOW = Parameter.flag(
        "former_uncut_snow",
        help = "Whether the snow lies smooth under the wind, as it did before the wind cut it into ridges.",
    )

    private const val WIND_SALT = 0x57494E44L
    private const val FULL_TURN_DEGREES = 360.0f

    /**
     * From a compass bearing the wind comes from to the way it blows towards in [Wind]'s terms: half a turn to face
     * downwind, less the quarter between north and [Wind]'s east.
     */
    private const val COMPASS_TO_DOWNWIND_DEGREES = 90.0f

    /**
     * How much of the time it rains, and how much of *that* is thunder.
     *
     * **Not attributes**, unlike everything else here — they steer the Age's own `WeatherData`
     * ([co.voik.agesandtheart.age.phenomena.AgeWeather]), which only became a thing an Age has at all once
     * 26.1's shared schedule was diverted. They live on `Atmosphere` because that is where a writer would
     * look for them and because `evaporation` is already the same kind of statement, and they are applied
     * from the weather module rather than by [settle] — the same split `Sky.SKYLIGHT` already has.
     *
     * **Deliberately independent of any phenomenon** (Jonah, 2026-08-05). A tempest wants rain and thunder
     * and so insists on them, but so might a drowned Age with no lightning in it at all, and neither should
     * have to be the other.
     */
    val RAINFALL = Parameter.ranged(
        "frequency",
        help = "How much of the time it rains.",
        landmarks = listOf(
                Parameter.Landmark(-1.0, "never"),
                Parameter.Landmark(0.0, "ordinary"),
                Parameter.Landmark(1.0, "almost always"),
            ),
        )
    val THUNDER = Parameter.ranged(
        "thunder",
        help = "How much of the rain is thunder.",
        landmarks = listOf(
                Parameter.Landmark(-1.0, "never"),
                Parameter.Landmark(0.0, "ordinary"),
                Parameter.Landmark(1.0, "every storm"),
            ),
        )

    /**
     * How fast the rain falls — `pace`, the name a shifting sky and the creatures share, so `slow` reaches all of
     * them. Snow is left alone. The slow-rain step's two speeds are on this axis.
     */
    val RAINPACE = Parameter.ranged(
        "pace",
        help = "How fast the rain falls.",
        landmarks = listOf(
            Parameter.Landmark(-1.0, "a fifth of vanilla's speed"),
            Parameter.Landmark(0.0, "vanilla's", isVanilla = true),
            Parameter.Landmark(1.0, "twice vanilla's"),
        ),
    )

    /** How the rain falls and sounds as the book wrote it, or null where it said nothing of its pace. */
    fun rainIn(parts: AgeParts, salt: Long): RainLook? {
        val pace = parts.optionsFor(Aspect.WEATHER).steer(RAINPACE, salt) ?: return null
        val slower = pace < 0.0
        return RainLook(
            pace = (1.0 + pace * if (slower) RAIN_SLOWED_IN_FULL else RAIN_QUICKENED_IN_FULL).toFloat(),
            pitch = (1.0 + pace * if (slower) PATTER_LOWERED_IN_FULL else PATTER_RAISED_IN_FULL).toFloat(),
        )
    }

    /** How much of its speed the rain loses at the bottom of [RAINPACE], and gains at the top. */
    private const val RAIN_SLOWED_IN_FULL = 0.8
    private const val RAIN_QUICKENED_IN_FULL = 1.0

    /** How much its patter's pitch drops with it, and rises — the slow-rain step's 0.65 at the bottom. */
    private const val PATTER_LOWERED_IN_FULL = 0.35
    private const val PATTER_RAISED_IN_FULL = 0.2

    /**
     * How much of [parameter]'s axis — [RAINFALL] or [THUNDER] — [weather] asks for, [ORDINARY_SHARE] where
     * nothing said.
     */
    fun weatherAsked(weather: Options, parameter: Parameter): Double =
        weather.steer(parameter, WEATHER_SALT)?.let(Span.NATURAL::fractionOf) ?: ORDINARY_SHARE

    /**
     * Fixed, so an Age's weather does not wander about inside the span a word bounded it to.
     *
     * Everywhere else a span is steered by the Age's seed, which spreads two Ages bounded alike. Weather is
     * read every tick, and a value that moved with the tick would be a different Age every time.
     */
    private const val WEATHER_SALT = 0L

    /**
     * The band the cloud deck moves through, in blocks — what [CEILING]'s nought and one stand for. The bottom is
     * among the land, so a book can bring its clouds down to where people walk.
     */
    const val LOWEST_CLOUD = 64f
    const val HIGHEST_CLOUD = 256f

    /** A cloud height as a share of the band, which may fall outside it for a deck laid below the band. */
    fun ceilingAt(cloudsY: Float): Float = (cloudsY - LOWEST_CLOUD) / (HIGHEST_CLOUD - LOWEST_CLOUD)

    /**
     * Whether the sky's colours darken at night as the day's own do (Jonah, walk 2026-10-06): a coloured
     * sky is a colour of the day, and goes dark with it, unless a book says it holds — `unfading`. The stars
     * share the name, so `unfading stars` keeps them out through the day.
     */
    val FADES = Parameter(
        "fades",
        listOf(Parameter.DEFAULT, NEVER_FADES),
        help = "Whether the sky's colour darkens at night, or the stars go out by day.",
    )

    /**
     * Whether there are no clouds at all — `bare clouds`. Drawn as a cloud colour with nothing to it, which vanilla
     * takes as no clouds and does not draw.
     */
    val CLOUDS_ABSENT = Parameter.flag("absent", help = "Whether there are no clouds at all.")

    /** How fast the clouds drift — `slow clouds`, `swift clouds`. */
    val CLOUDPACE = Parameter.ranged(
        "pace",
        help = "How fast the clouds drift.",
        landmarks = listOf(
            Parameter.Landmark(-1.0, "a quarter as fast"),
            Parameter.Landmark(0.0, "vanilla's", isVanilla = true),
            Parameter.Landmark(1.0, "four times as fast"),
        ),
    )

    /** Whether the clouds hang where they are — `motionless clouds`. */
    val CLOUDS_STILL = Parameter.flag("still", help = "Whether the clouds stand still.").onlyWhenAimed()

    /** How many times vanilla's speed clouds said to be [clouds] drift at. */
    fun cloudPaceOf(clouds: Options, seed: Long): Float = when {
        clouds.isTrue(CLOUDS_STILL) -> HELD_STILL
        else -> clouds.steer(CLOUDPACE, seed)?.let { CLOUD_PACE_RANGE.pow(it).toFloat() } ?: SkySpec.ORDINARY_CLOUD_PACE
    }

    /** How many times vanilla's speed the slowest and quickest clouds drift at, either way from vanilla's. */
    private const val CLOUD_PACE_RANGE = 4.0

    private const val HELD_STILL = 0.0f

    /** How high the clouds sit, on the same argument: one number a word bends. */
    val CEILING = Parameter.ranged(
        "ceiling",
        help = "How high the clouds sit.",
        landmarks = listOf(
                Parameter.Landmark(-1.0, "among the land"),
                Parameter.Landmark(0.0, "vanilla's", isVanilla = true),
                Parameter.Landmark(1.0, "far above"),
            ),
        ).perBiome()

    /**
     * How far you see underwater — [HAZE]'s sibling, and named for the same direction it obscures.
     */
    val MURK = Parameter.ranged(
        "murk",
        help = "How far you can see underwater.",
        landmarks = listOf(
                Parameter.Landmark(-1.0, "clear water"),
                Parameter.Landmark(0.0, "ordinary"),
                Parameter.Landmark(1.0, "you can barely see"),
            ),
        ).perBiome()

    /**
     * Whether everything in the Age is seen drained of colour — every frame, the GUI left alone. The same filter
     * the monochrome step lays; `colourless air` writes it.
     */
    val DRAINED = Parameter.flag("drained", help = "Whether everything is seen drained of colour.")

    /**
     * What colour the light itself is — a world *lit* red, which is a different thing from a red sky.
     *
     * One parameter over both the sky's light and the ambient, because a writer who says the light is green
     * means all of it.
     */
    val TINT = colour("tint", "The colour of the light everything is lit by.")

    /**
     * What hangs in the air — vanilla's own particles, named. Populative in spirit and a dial in shape: an
     * Age has one kind of dust in it, and the day that stops being true this becomes a claim.
     */
    val MOTES = Parameter(
        "motes",
        listOf(Parameter.DEFAULT) + Motes.ALL,
        help = "What hangs in the air.",
    ).perBiome()

    private fun colour(name: String, help: String) =
        Parameter(name, listOf(Parameter.DEFAULT) + Colour.ALL, help = help).perBiome()

    /**
     * What the grass is tinted, and what the leaves are — **the ground rather than the air**, kept here
     * because this is where a [Look] is assembled and splitting the parameters from [lookIn] would put the
     * two halves of one answer in two files.
     *
     * Sited like every other colour here, which is the whole of `purple grass in swamp`.
     */
    val GRASSCOLOUR = colour("colour", "The colour of the grass.")

    /**
     * What the water is tinted, from its surface to the fog a swimmer sees, which is the same colour dimmed
     * as vanilla dims its own. Baked into the chunk mesh like the grass, so it holds still; water that shifts
     * colour over time is the turning shader (`notes/coloured-light-research.md`), and not this.
     */
    val WATERCOLOUR = colour("colour", "The colour of the water.")

    val LEAFCOLOUR = colour("colour", "The colour of the leaves.")

    /**
     * This Age's own layer laid over the ones vanilla built, or the system untouched where the sentence
     * said nothing about the air.
     *
     * Applied when the Age opens rather than written into its recipe's generator: an attribute is a fact
     * about the *level* rather than about the ground, and nothing in generation reads one.
     */
    fun settle(level: ServerLevel, salt: Long, parts: AgeParts, template: AgeTemplate) {
        val options = parts.optionsFor(Aspect.CLIMATE)
        val everywhere = airIn(options, salt, biome = null) + lightFrom(parts, template)
        val corners = cornersOf(parts).associateWith { airIn(options, salt, it) }
        val world = worldItWasWrittenOver(level, template)
        val saysNothing = everywhere.isEmpty() && corners.all { it.value.isEmpty() }
        if (world == null && saysNothing) return
        val system = EnvironmentAttributeSystem.builder().addDefaultLayers(level)
        // Under the Age's own, since it is what the world was like before the book said anything.
        world?.let { BorrowedAir.played(system, it, isLightless = Sky.isLightless(parts)) }
        if (everywhere.isNotEmpty()) {
            val air = EnvironmentAttributeMap.builder()
            everywhere.forEach { it.into(air) }
            system.addConstantLayer(air.build())
        }
        // **A corner of the world is a positional layer**, which is the same mechanism vanilla uses to let
        // biomes provide attributes at all — it is handed a position and asks the level what is there.
        for ((biome, air) in corners) air.forEach { it.onto(system, level, biome) }
        // **The field, not vanilla's setter for it.** A level builds its attributes when it is built and
        // offers no way to set them afterwards, which is exactly what an Age needs — its look is the
        // recipe's, not a dimension file's. The setter that would do it is `@Deprecated
        // @VisibleForTesting`, and a hook kept for tests can go at any release; the field cannot, because
        // the system is read off it every tick. So the widener opens the field and this writes it.
        level.environmentAttributes = system.build()
    }

    /**
     * The patches the colours [named] lie in, laid by [seed]; null where none is a colour. In one order however they were
     * written, so that everything painted the same colours agrees, a red grove standing on red grass.
     */
    fun patchesOf(named: List<String>, seed: Long): PatchedColours? =
        named.sorted().mapNotNull(Colour::named).takeIf { it.isNotEmpty() }?.let { PatchedColours(it, seed) }

    /**
     * What the *eye* sees, which the server cannot decide alone: `ClientLevel` builds its own attribute
     * system in its constructor from a private final field, so these cross on a payload and are installed
     * client-side. See [co.voik.ephemeris.sky.LevelLookPayload].
     */
    fun lookIn(parts: AgeParts, salt: Long, biome: Identifier? = null): Look {
        val air = parts.optionsFor(Aspect.AIR)
        val vault = parts.optionsFor(Aspect.SKY)
        val clouds = parts.optionsFor(Aspect.CLOUD)
        val water = parts.optionsFor(Aspect.WATERS)
        fun band(options: Options, parameter: Parameter) =
            options.steer(parameter, salt, biome)?.let(Span.NATURAL::fractionOf)?.toFloat()
        val leaves = patchesOf(parts.optionsFor(Aspect.LEAVES).allAt(LEAFCOLOUR, biome), salt)
        return Look(
            sky = colourOf(vault, SKY, biome),
            // The air's own colour, or the sky's carried towards white as vanilla's fog is (Jonah, walk 2026-10-06).
            fog = colourOf(air, FOG, biome) ?: colourOf(vault, SKY, biome)?.let(::fogUnder),
            cloud = if (clouds.isTrue(CLOUDS_ABSENT)) NO_CLOUD else colourOf(clouds, CLOUD, biome),
            tint = colourOf(air, TINT, biome),
            // Uncanny motes are drawn by the Age's own particles, not handed to vanilla's (`UncannyMotes`).
            motes = air.of(MOTES, biome).takeUnless {
                it == Parameter.DEFAULT || it == Motes.UNCANNY || (it == Motes.SNOW && !parts.letsSnowFall)
            },
            murk = band(water, MURK),
            fadesAtNight = if (vault.of(FADES, biome) == NEVER_FADES) false else null,
            water = colourOf(water, WATERCOLOUR, biome),
            waterFog = colourOf(water, WATERCOLOUR, biome)?.dimmed(WATER_FOG_SHARE),
            haze = band(air, HAZE),
            // The book's word on it first, then wherever the shape of the Age puts its clouds.
            ceiling = band(clouds, CEILING) ?: parts.cloudsAtY?.let { ceilingAt(it.toFloat()) },
            wander = Drift.writtenIn(vault, salt),
            grass = patchesOf(parts.optionsFor(Aspect.GRASS).allAt(GRASSCOLOUR, biome), salt),
            // **One word for every leaf.** Litter and dead brush are leaves that have dried, and a world
            // with purple trees over green leaf litter is the same mistake as purple grass under green
            // leaves — one level further down.
            foliage = leaves,
            dryFoliage = leaves,
        )
    }

    /**
     * The look an Age with nothing lighting it insists on, under whatever its air was told.
     *
     * [lightFrom] already reaches the light *level*, and that half worked: a lightless Age spawns monsters
     * at noon and grows nothing that needs sky. What it did not reach is the half you can see — the sky
     * stayed blue with clouds in it, which reads as broad daylight over a world the game considers pitch
     * dark (Jonah, 2026-08-05, walked).
     *
     * **A floor, not a setting** — a writer who said `lightless` *and* named a fog colour gets the colour
     * they asked for, because [Look.over] keeps whatever was said.
     *
     * **And a floor only under the overworld's air.** The dark is two statements, and they are
     * not the same kind of thing. That nothing is overhead is a *fact*, true of any world shut or unlit,
     * and it takes the overcast away. That the air is nearly black is a *stand-in* for the blue one the
     * overworld's biomes would otherwise paint — and the nether's air and the End's have real answers where this
     * has one colour, so laying it over the nether flattened crimson, warped and soul-sand fog to a single
     * grey.
     */
    fun unlitLook(parts: AgeParts): Look {
        if (!Sky.isLightless(parts)) return Look.NOTHING
        val nothingIsUpThere = Look(cloud = NO_CLOUD)
        if (worldOf(parts) != AgeTemplate.OVERWORLD) return nothingIsUpThere
        return nothingIsUpThere.copy(sky = STARLESS, fog = STARLESS, tint = STARLESS)
    }

    /**
     * What the worlds [parts] took their sky and their air from look like, under everything the book said of either —
     * vanilla's own colours, which [colours] reads. Only what the type the Age wears and its biomes would not say for
     * themselves: a sky that is not the overworld's, and the fog of an air that is not that of the world it was
     * [writtenOver], or is one colour everywhere.
     */
    fun lookOfItsWorlds(parts: AgeParts, writtenOver: AgeTemplate, colours: WorldColours): Look {
        val skysWorld = Sky.worldOf(parts)
        val airsWorld = worldOf(parts)
        val isAnothersSky = skysWorld != AgeTemplate.OVERWORLD
        val cloudsAreUnsaid = parts.optionsFor(Aspect.CLOUD).chosen.isEmpty()
        val biomesCarryTheFog = airsWorld == writtenOver && !airsWorld.airIsOneColour
        return Look(
            sky = if (isAnothersSky) colours.skyOf(skysWorld) else null,
            fog = if (biomesCarryTheFog) null else colours.fogOf(airsWorld),
            cloud = if (isAnothersSky && cloudsAreUnsaid) NO_CLOUD else null,
        )
    }

    /** Not quite black: pure zero reads as a hole cut in the world rather than as a dark sky. */
    private val STARLESS = Rgba(0.02f, 0.02f, 0.03f)

    /**
     * **No cloud at all**, which is a zero *alpha* rather than a dark colour — the cloud pass is skipped on
     * one and drawn on the other, and there is no separate switch for it.
     *
     * A near-black `STARLESS` here painted the clouds of a sealed Age dark instead of removing them, and
     * it overrode the `#00000000` the dimension type ships for exactly this. The look says the whole thing
     * rather than half of it and leaves the file to agree.
     */
    private val NO_CLOUD = Rgba(0.0f, 0.0f, 0.0f, 0.0f)

    /**
     * Every biome any dial of this aspect was confined to, visual or not.
     *
     * Asked of the aspect rather than of a list written here: which parameters may be sited is the parameter's
     * own answer now ([Parameter.confinable]), and the list this replaced had to be kept in step by hand.
     */
    fun cornersOf(parts: AgeParts): List<Identifier> =
        Aspect.entries.flatMap { aspect ->
            val options = parts.optionsFor(aspect)
            val names = aspect.confinableParameters.map(Parameter::name) + listOfNotNull(aspect.confinablePool?.name)
            names.flatMap(options::confinedIn)
        }.distinct()

    /** What the whole Age is seen through, as its book wrote it. */
    fun filtersIn(parts: AgeParts): List<Identifier> =
        if (parts.optionsFor(Aspect.AIR).isTrue(DRAINED)) listOf(LevelLook.MONOCHROME) else emptyList()

    private fun colourOf(options: Options, parameter: Parameter, biome: Identifier?): Rgba? =
        Colour.named(options.of(parameter, biome))

    /**
     * How much light the sky gives — **derived from what is overhead, never written** (world model §4).
     *
     * `SKY_LIGHT_LEVEL` is a gameplay rule and not a look: read against 26.1.2, its only reader is
     * `Level.updateSkyBrightness`, which turns it into `skyDarken`, which decides whether monsters spawn,
     * whether saplings grow, whether grass spreads and whether ice melts. **The lightmap does not read it**
     * — `LightmapRenderStateExtractor` takes `SKY_LIGHT_FACTOR`, `SKY_LIGHT_COLOR` and `AMBIENT_LIGHT_COLOR`
     * — which is the whole reason a lightless Age used to look like noon while the game held it pitch dark.
     *
     * So a writer never sets it. A world with a sun in it has daylight and one with none does not, and the
     * `skylight` switch that picks the dimension type says the same thing from the other side.
     */
    private fun lightFrom(parts: AgeParts, template: AgeTemplate): List<Asked<*>> {
        val nothingIsUpThere = Sky.isLightless(parts)
        if (!nothingIsUpThere) return emptyList()
        // **Unless the world it was written over is already dark**, which answers this better than a zero:
        // the nether's own is 4, a dim constant, and it is why it is never truly black in there. The same
        // deferral [unlitLook] makes about the colour of the air.
        if (Sky.isLightless(template.world())) return emptyList()
        return listOf(Asked(EnvironmentAttributes.SKY_LIGHT_LEVEL, NO_DAYLIGHT))
    }

    /**
     * The attributes of the world [level] was written over, or null where it is already wearing that
     * world's own type and they are in the stack below already.
     */
    private fun worldItWasWrittenOver(level: ServerLevel, template: AgeTemplate): EnvironmentAttributeMap? {
        if (level.dimensionTypeRegistration().`is`(template.dimensionType)) return null
        return level.registryAccess().lookupOrThrow(Registries.DIMENSION_TYPE)
            .getOrThrow(template.dimensionType).value().attributes()
    }

    /** Every attribute the sentence set **where [biome] is the ground**, or Age-wide where it is null. */
    private fun airIn(options: Options, salt: Long, biome: Identifier?): List<Asked<*>> = buildList {
        if (options.isTrue(EVAPORATION, biome)) add(Asked(EnvironmentAttributes.WATER_EVAPORATES, true))
    }

    /**
     * One attribute and the value asked of it, kept together so the pair stays **typed**.
     *
     * A map of attribute to value cannot: `EnvironmentAttribute<Value>` is generic, so a map keyed by one
     * is star-projected and every value in it is an `Any` the builder will not take. Holding the pair in a
     * class parameterised on the same `Value` is what lets `set` and `addPositionalLayer` be called at all.
     */
    private class Asked<Value : Any>(
        private val attribute: EnvironmentAttribute<Value>,
        private val value: Value,
    ) {
        fun into(air: EnvironmentAttributeMap.Builder) {
            air.set(attribute, value)
        }

        /** The same value, but only where [biome] is what the ground holds — everywhere else, what was below. */
        fun onto(system: EnvironmentAttributeSystem.Builder, level: ServerLevel, biome: Identifier) {
            system.addPositionalLayer(attribute) { below, at, _ ->
                val here = level.getBiome(BlockPos.containing(at)).unwrapKey().orElse(null)?.identifier()
                if (here == biome) value else below
            }
        }
    }

    private const val NO_DAYLIGHT = 0f

    /**
     * The fog a sky of [sky]'s colour would have: vanilla's overworld fog is its sky carried a little over
     * halfway to white (`#78A7FF` under `#C0D8FF`), and the carry scales with the sky's brightness, so a
     * black sky keeps a black fog rather than a grey one.
     */
    private fun fogUnder(sky: Rgba): Rgba {
        val brightness = maxOf(sky.red, sky.green, sky.blue)
        return sky.lerp(Rgba.WHITE, FOG_TOWARDS_WHITE * brightness)
    }

    /** How far vanilla's fog stands from its sky towards white. */
    private const val FOG_TOWARDS_WHITE = 0.55f

    /** The [FADES] answer for a sky that holds its colour through the night. */
    const val NEVER_FADES = "never"

    /** How much of the water's colour its fog keeps: vanilla's `#050533` under `#3F76E4` is about this. */
    private const val WATER_FOG_SHARE = 0.25f
}
