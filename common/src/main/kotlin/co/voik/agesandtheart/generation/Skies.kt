package co.voik.agesandtheart.generation

import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.consequence.StrangeSky
import co.voik.agesandtheart.age.aspect.AgeParts
import co.voik.agesandtheart.age.aspect.Aspect
import net.minecraft.resources.Identifier
import co.voik.agesandtheart.age.aspect.Features
import co.voik.agesandtheart.age.aspect.Atmosphere
import co.voik.agesandtheart.age.aspect.Prism
import co.voik.agesandtheart.age.aspect.Spawns
import co.voik.agesandtheart.age.aspect.SunLight
import co.voik.agesandtheart.age.aspect.WorldColours
import co.voik.ephemeris.RuntimeLevelEvents
import co.voik.ephemeris.sky.PatchedColours
import co.voik.ephemeris.sky.LevelAppearance
import co.voik.ephemeris.sky.LevelLook
import co.voik.agesandtheart.worldgen.feature.TreeKinds
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block

/**
 * What the skies of this server's Ages look like — **the Art's thin end of `LevelAppearance`**.
 *
 * Telling clients is the library's, and so is remembering: what is left here is deciding, which is the only
 * part that is the Art's business. `LevelAppearance.give` both records an answer and sends it, so there is no
 * separate "tell them" call at each travel site to keep in step with the ones that decide.
 *
 * Derived, never stored: every look here comes from the recipe through pure functions, so an Age rebuilt on
 * the next boot looks the same and two clients told at different moments are told the same thing.
 *
 * **[lookOf] takes the recipe rather than fetching it**, which is what makes that last paragraph true of the
 * code and not only of the intent. It used to be handed a server and a dimension and look the recipe up
 * itself, so the pure part could not be called — or checked — without one.
 */
object Skies {

    /**
     * Dress every Age as it opens, however it came to be open.
     *
     * On the library's own event rather than at each call site, which is what makes the replay on boot and
     * the first write take exactly the same path — the case `reloadSaved` used to miss by opening the
     * backend directly.
     */
    fun attach() {
        RuntimeLevelEvents.whenOpened(::describe)
    }

    /** Says what an Age looks like, and tells everyone who should know. Silent for a level that is not ours. */
    fun describe(level: ServerLevel) {
        val recipe = Ages.recipeOf(level) ?: return
        val placedFeatures = level.registryAccess().lookupOrThrow(Registries.PLACED_FEATURE)
        fun leavesOf(member: String): Set<Block> = Identifier.tryParse(member)
            ?.let { placedFeatures.get(ResourceKey.create(Registries.PLACED_FEATURE, it)).orElse(null) }
            ?.let(TreeKinds::leavesOf)
            .orEmpty()
        LevelAppearance.give(level, lookOf(recipe, WorldColours(level.registryAccess()), Spending.of(level.server, recipe), ::leavesOf))
    }

    /**
     * How the Age [recipe] describes looks.
     *
     * An ordinary sky is still an answer, because the renderer treats an unknown Age and an ordinary one
     * differently and conflating them would make a lost packet look deliberate — which is why the caller
     * decides what "not an Age of ours" means, by having no recipe to hand.
     */
    fun lookOf(
        recipe: AgeRecipe,
        colours: WorldColours,
        spending: Spending = Spending.NOTHING,
        leavesOf: (String) -> Set<Block> = { emptySet() },
    ): LevelLook {
        // One reader over the whole composition, because the look is assembled from several aspects now —
        // the water's clarity, the air's fog and tint, the vault's colour and cloud.
        val parts = recipe.composition ?: AgeParts.NONE
        // The Spire's palette goes **underneath**: it is what the Age looks like before anyone said
        // anything, so a writer who repaints one colour of a Spire-skied Age keeps the rest. And under *that*
        // whatever the Age's own switches insist on — a lightless Age is dark to look at as well as to stand in.
        // And under everything, what the Age's sun does to the light where nobody said what the light is.
        val sky = StrangeSky.starsOn(AgeGeneration.skySpec(recipe), spending)
        // And under that, the colours of whichever worlds its sky and its air are taken from.
        val painted = AgeGeneration.lookUnderTheSentence(recipe)
            .over(Atmosphere.unlitLook(parts))
            .over(Atmosphere.lookOfItsWorlds(parts, recipe.template, colours))
            .over(SunLight.lookUnder(sky))
        // What instability did to the sky goes over everything the words said.
        val strange = StrangeSky.lookFor(spending, recipe.seed)
        return LevelLook(
            sky,
            strange.over(Atmosphere.lookIn(parts, recipe.seed).over(painted)),
            Atmosphere.cornersOf(parts).associateWith {
                strange.over(Atmosphere.lookIn(parts, recipe.seed, it).over(painted))
            },
            // **Named, not copied.** The client holds every dimension type already; what it cannot know is
            // which world this Age's air is from, its own type being one our roofed and lightless Ages all
            // share. One key crosses and every number stays vanilla's. See [BorrowedAir].
            airFrom = Atmosphere.worldOf(parts).dimensionType.takeIf {
                it.identifier() != AgeGeneration.dimensionType(recipe)
            },
            filters = (Atmosphere.filtersIn(parts) + StrangeSky.filtersFor(spending)).distinct(),
            rain = (Atmosphere.rainIn(parts, recipe.seed) ?: StrangeSky.rainFor(spending)).copy(snows = parts.letsSnowFall),
            wind = Atmosphere.windIn(parts, recipe.seed),
            cycles = Prism.cyclesIn(parts, sky, recipe.seed),
            creatures = Spawns.coloursIn(parts.optionsFor(Aspect.SPAWNS)),
            blocks = Features.algaeColourIn(parts.optionsFor(Aspect.FEATURES))
                ?.let { mapOf(Identifier.parse(Features.ALGAE) to PatchedColours(it)) }.orEmpty() +
                Features.leafColoursIn(parts.optionsFor(Aspect.FEATURES), recipe.seed, leavesOf),
        )
    }
}
