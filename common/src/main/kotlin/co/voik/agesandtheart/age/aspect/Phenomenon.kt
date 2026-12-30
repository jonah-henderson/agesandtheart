package co.voik.agesandtheart.age.aspect

import co.voik.agesandtheart.age.Manifestation
import net.minecraft.util.StringRepresentable

/**
 * Well past ordinary but short of never-stopping, which leaves a rung somewhere to go.
 *
 * Top-level rather than in the companion: an enum constant is built before its own companion exists, so a
 * constant beside them is the only one they can read.
 */
private const val MOSTLY = 0.85

/** Rain often enough that it is a fact about the Age, and broken enough that the light gets through. */
private const val SHOWERY = 0.55

/** Rain more often than not, with dry spells long enough to notice — an ordinary deluge's downpour. */
private const val OFTEN = 0.65

/**
 * A process that befalls an Age — what [Phenomena]'s claims name (design §5.2).
 *
 * **Ours, unlike every other population's values.** A creature is an entity type and a feature is a placed
 * feature; a phenomenon has nothing behind it in vanilla at all, so this pool is written rather than
 * derived — which is why it is an enum here beside `Terrain` and `Carvers` rather than a registry lookup.
 *
 * **Processes, not events** (§5.2). What earns a place here is inexorable and legible: a thing you can see
 * coming, adapt to or leave, rather than a cooldown that taxes you. "Lightning strikes at random" is the
 * failure mode; "this Age is a permanent electrical storm" is the shape.
 *
 * **Adding one is a constant, a word and a branch.** The constant here, `art/word/<name>.json` naming it,
 * and a case in [co.voik.agesandtheart.age.phenomena.Happenings.befall] — which is an exhaustive `when`, so
 * the build breaks until the new one is answered for.
 */
enum class Phenomenon(
    override val key: String,
    /**
     * The weather this insists on, however the Age's own parameters were left.
     *
     * A **floor**, never a setting: a phenomenon that needs rain raises the rain, and one that needs none
     * leaves it where the writer put it. Keeping it declarative is what stops each phenomenon reaching for
     * the weather itself and the two ending up disagreeing about who owns it.
     */
    val insistsOn: WeatherConditions = WeatherConditions.ORDINARY,
    /**
     * What an Age's instability buys to inflict this, or null where nothing does (design §7.7).
     *
     * **The second of the two directions this aspect is written from**, and the reason nothing has to
     * record which one a phenomenon came from: what was *written* is a claim in the composition, and what
     * was *inflicted* is derived from the index. Both are functions of the recipe and neither is stored.
     *
     * Null for the three that instability has no manifestation for yet. A phenomenon with one can arrive in
     * an Age that never asked for it, which is not a leak but the whole of what instability is — the way an
     * Age comes apart, unpredictably.
     */
    val inflictedBy: Manifestation? = null,
    /**
     * Whether a rung counts this in space — how many stand at once, how much ground it is laid in — where
     * every other phenomenon is one state over the whole Age and has no amount to count.
     */
    val countsInSpace: Boolean = false,
) : AuthoredPreset {
    /**
     * A world in permanent storm, struck far more often than weather alone would, and cratered where it
     * is struck.
     *
     * Built on the Age's **own** weather rather than beside it: with `WeatherData` per Age
     * ([co.voik.agesandtheart.age.phenomena.AgeWeather]), `ServerLevel.tickThunder` does the whole job —
     * targeting, lightning rods, the skeleton-horse trap and the bolt — and a tempest is that asked for
     * more often. Nothing here reimplements lightning; a bolt that lands in one is given a creeper's blast
     * and fire around it ([co.voik.agesandtheart.age.phenomena.Tempest.struck]).
     *
     * **A lightning rod grounds it**, which is the answer §5.2 asks a process to have: the storm is
     * inexorable and it can be lived with, by a writer who brings copper to the Age they wrote.
     */
    TEMPEST("tempest", WeatherConditions(rainfall = MOSTLY, thunder = MOSTLY), Manifestation.TEMPEST),

    /**
     * A world that burns: what can see the sky catches light, and what stands in the open burns by day.
     *
     * **Insists on no weather at all, deliberately.** It wants a *dry* Age and [insistsOn] is a floor that
     * can only raise, so asking here would be asking for the opposite of what it needs. The dryness is said
     * where it belongs instead — `art/word/inferno.json` bounds rainfall from above, which yields to a
     * writer who meant otherwise ([Setting.Bound]) where a floor here could not.
     *
     * And the rain that does fall is the lull rather than a leak: `FireBlock` puts itself out in it, so an
     * inferno Age gets its build-and-repair rhythm from vanilla with nothing written for it (§5.2.2).
     */
    INFERNO("inferno", inflictedBy = Manifestation.INFERNO),

    /**
     * A curtain of light standing over the cold — the first phenomenon that is *seen* rather than done.
     *
     * **It befalls nothing, and that is not an oversight.** §5.2's test is that a process be inexorable and
     * legible, with a visible direction and an answer of adapt or leave. An aurora passes it without
     * touching anybody: it comes on its own nights, it stands where the snow lies, and what a player does
     * about it is walk north to see it. Everything it does happens on the client, from arithmetic every
     * client can do for itself — so [co.voik.agesandtheart.age.phenomena.Happenings.befall] has nothing to
     * run and says so.
     *
     * **The first phenomenon that is sited.** [Phenomena]'s own note says the aspect "does not divide, it is
     * sited" and that there was no mechanism for it; this is that mechanism, and it is a rule the curtain
     * carries about the ground under the viewer rather than a territory the resolver cuts the world into.
     * `in <biome>` stays the wrong scope for a phenomenon, exactly as [Aspect.confinable] says.
     *
     * **Insists on no weather**, like an inferno and for the same reason: [insistsOn] is a floor that can
     * only raise, and a curtain wants a *clear* sky. Nor does `art/word/auroral.json` lean the climate
     * cold, though it drafted with one: a narrowing word is priced in its lowest-ordinal aspect and
     * phenomena are last, so any second parameter would have repriced `auroral` as a word about that other
     * thing. A writer wanting the cold has `frozen`, and the variation is drawn from the Age's seed.
     */
    AURORA("aurora"),

    /**
     * A bow standing opposite the Age's light — the second phenomenon that is *seen* rather than done, and
     * the first that needs the weather to be doing something.
     *
     * **It befalls nothing**, as an aurora does not: it comes on its own days, it stands where the light
     * puts it, and what a player does about it is look. Everything it does happens on the client.
     *
     * **The one phenomenon here that insists on rain, and the one for which a floor is the right shape.**
     * An inferno wants a dry Age and a curtain a clear one, so neither could ask [insistsOn] for anything;
     * a bow is sunlight bent through falling water and wants exactly what a floor can give. It cannot be
     * said on the `rainbow` page either — a rainfall bound there is a second aspect, and the pricing rule above
     * would take the page away from phenomena altogether.
     *
     * **Showery rather than streaming.** A bow needs the rain to *stop*, or at least to thin: the light has
     * to reach the drops. An Age held at a downpour would have the wettest sky and no bows in it.
     */
    RAINBOW("rainbow", WeatherConditions(rainfall = SHOWERY)),

    /**
     * Columns of sand that walk the Age, burying what they cross — the Outer Wilds nod §5.2 has named since
     * it was written, and the first phenomenon that is an **entity**
     * ([co.voik.agesandtheart.age.phenomena.SandColumn]).
     *
     * **The strongest telegraph in the set.** §5.2 asks a process to be inexorable and legible with a
     * visible direction; a column standing from the ground to the sky and moving in a straight line is the
     * only hazard here you can see from another biome. Its counterplay is spatial, so its warning is too,
     * which is the granularity rule the set is judged on.
     *
     * **It denies the surface and it denies light**, and those want different answers: a roof stops the
     * burial, and a light a falling block cannot break stops a buried base going dark and spawning things
     * in itself. **It is also the one hazard that is a supply** — burial hands you unlimited sand and so
     * unlimited glass, which is the reason to be in an Age that has one.
     *
     * **Insists on no weather**, like an inferno and for the same reason: it wants a dry Age, and
     * [insistsOn] is a floor that can only raise. Nor does `art/word/sandfall.json` lean the climate arid,
     * which is the trap `auroral` paid for — a narrowing word is priced in its lowest-ordinal aspect and
     * phenomena are last, so a second parameter would reprice the word as one about climate.
     */
    SANDFALL("sandfall", inflictedBy = Manifestation.SANDFALL, countsInSpace = true),

    /**
     * Snow driven sideways: an Age you cannot see across, cannot stand out in, and cannot keep your ground
     * in ([co.voik.agesandtheart.age.phenomena.Blizzard]).
     *
     * **Inferno's inverse, and the best fit in the set to a state the world keeps for itself.** What it
     * lays progresses snow → ice → packed ice → blue ice, which is a compression ladder, so how long a
     * blizzard has been working on a place is legible from the block you are standing on — and it is
     * self-capping, blue ice being terminal.
     *
     * **Three denials and one answer.** It takes sight, exposure and ground; light of ten answers all
     * three, and that is not a rule we invent — `Biome.shouldFreeze` and `shouldSnow` have both tested it
     * since the first torch beside a pond. What is ours is holding the player's own body to the same
     * threshold. The emergent behaviour is a lit path home, which is a build project nobody was told to do.
     *
     * **It insists on precipitation and scales with it**, which is the one thing here that is not a
     * constant: the scaling in `Happenings` takes a blizzard from about as often as ordinary rain up to an
     * Age scarcely ever out of one. It lives there rather than on this enum because the formula is the
     * blizzard's own, and a vocabulary word should not have to carry one implementation's arithmetic. The *cold* is not insisted on here — it is demanded in `art/word/blizzard.json`,
     * mirroring `inferno.json`, so that writing a blizzard into a hot Age fractures and is charged for
     * rather than yielding silently.
     */
    BLIZZARD("blizzard", WeatherConditions(rainfall = SHOWERY), Manifestation.BLIZZARD),

    /**
     * The sky falls on it in showers ([co.voik.agesandtheart.age.phenomena.Meteors]).
     *
     * **The one hazard here that is concentrated rather than scattered**, and the brief was explicitly not
     * to make a second tempest: a tempest strikes rarely over a wide country, and a meteor storm pounds a
     * small area for ten or fifteen seconds and then stops. So its counterplay is a *place* — see it
     * coming, get out from under it, come back to it afterwards.
     *
     * **It insists on no weather**, like a sandfall and an inferno. What it would actually want is a clear
     * sky to be seen against, and [insistsOn] is a floor that can only raise, so there is nothing here it
     * could say.
     *
     * **And it is a supply, which is the whole reason to write one** (§7.1.2): a body caught in three
     * blocks of cushion rather than shattered is where the meteoric material comes from.
     */
    METEORS("meteors", inflictedBy = Manifestation.METEORS),

    /**
     * Ground that gives way under itself ([co.voik.agesandtheart.age.phenomena.CaveIns]).
     *
     * **The one hazard here that takes the world rather than acting on what is in it.** A tempest strikes
     * you, a blizzard denies you; this removes the place you were standing. What makes it survivable is
     * that it is announced in the ground itself — a swathe cracks visibly and does not move for three
     * seconds — so the counterplay is reading the floor, which nothing else in the set asks of a player.
     *
     * **It insists on no weather.** Rock does not care what the sky is doing, and `insistsOn` is a floor
     * that can only raise, so there is nothing here it could say.
     *
     * **And it is inflicted as well as written**, like its three neighbours: an Age at odds with itself
     * gives way under whoever is walking it whether or not anybody wrote that in, and the ground taken is
     * wider and quicker the further the budget reached.
     */
    TECTONICS("tectonics", inflictedBy = Manifestation.TECTONICS),

    /**
     * The sea comes up, under rain that will not stop
     * ([co.voik.agesandtheart.age.phenomena.Deluge]).
     *
     * **The blizzard's opposite number, and it should read as one.** Both are precipitation turned up past
     * weather into a process; the blizzard denies you the surface by burying it, the deluge by drowning it.
     * Two in one Age is an OPPOSED contradiction and earns instability, as it should — one insists on a
     * temperature ceiling and the other does not care, but they are competing for the same sky.
     *
     * **What it denies is land itself**, which makes it the phenomenon that most changes the *shape* of
     * play rather than adding a hazard to it: farmland, footpaths and cave access all go, and boats and
     * everything reachable from above the water arrive. Its answers converge on verticality, which is the
     * most natural instinct a Minecraft player has.
     *
     * **It resolves**, like the inferno — the sea arrives at the height the Age can climb to and the
     * phenomenon is over. It is also the **second gate on the deep-ocean material** (§7.1.2), the peer of
     * the blizzard on rime and the aurora on arc crystal.
     *
     * **It asks for rain and no thunder, and how much rain is a dial** — the downpour *is* the phenomenon,
     * and the sea only climbs while it falls. [insistsOn] is the floor an ordinary one asks for; what
     * instability adds is worked out where the weather is steered.
     */
    DELUGE("deluge", WeatherConditions(rainfall = OFTEN), inflictedBy = Manifestation.DELUGE),

    /**
     * Banks of heavy fog that roll over the Age and lift again ([co.voik.agesandtheart.age.phenomena.Fog]).
     *
     * **Seen and never done**: it shortens the view to a few blocks and greys the air, and nothing in it can
     * hurt you — the strange tier's first phenomenon (`the-art-design.md` §5.0), which a barely flawed Age can
     * show without the world being any more dangerous for it. It insists on no weather: a fog is not a rain.
     *
     * **Written as well as inflicted**: `fog` names it, and is told apart from `smothered`, a haze that never lifts.
     */
    FOG("fog", inflictedBy = Manifestation.FOG),

    /**
     * An Age that grows over itself: roots that eat the ground and raise thorns and plants from it
     * ([co.voik.agesandtheart.age.phenomena.Overgrowth], design §5.2.2).
     *
     * **The spreading is the block's own**, on vanilla's random ticks, so all this phenomenon does each tick
     * is put new roots down near the players. **It can be won**: fire halts a root and burns its thorns, and
     * the ground inside a held clearing grows crops faster than any ordinary Age's.
     *
     * Insists on no weather, and is written only: instability buys the patches that spread (overgrown ground), never
     * roots appearing out of nowhere.
     */
    OVERGROWTH("overgrowth", countsInSpace = true),

    /**
     * Wind turned up until it pushes ([co.voik.agesandtheart.age.phenomena.Gale]): spells of it, each on a bearing
     * of its own, leaning on everything light that is out in it. **Mild, and made to stack**: what it denies is
     * high open ground, bridges and shooting across it, and a wall upwind answers it. Insists on no weather; it
     * blows under a clear sky as readily as a grey one.
     */
    GALE("gale", inflictedBy = Manifestation.GALE),

    /**
     * Funnels that come down out of thunderstorms and tear across the Age, throwing what they take
     * ([co.voik.agesandtheart.age.phenomena.Tornado], `notes/the-art-design.md` §5.2.2, "Tornado"). **The best telegraph in the set**:
     * a thunderclap, the sky darkening green under its overcast, then a funnel seen from further than anything.
     * What it denies is building in the open; a thick wall, a mountain at your back or a roof answers it.
     *
     * **Insists on thunderstorms, and on more of them** (Jonah): they come only while it thunders, and an ordinary
     * Age thunders too seldom for one a day, so this raises the floor for rain and thunder both.
     */
    TORNADO("tornado", WeatherConditions(rainfall = OFTEN, thunder = OFTEN), Manifestation.TORNADO),

    /**
     * An asteroid that ends the Age ([co.voik.agesandtheart.age.cataclysm.Cataclysms], design §5.3 "The cataclysm"):
     * the written way in to an end, where instability's way in is a cataclysm's own rule rather than a manifestation.
     * It befalls nothing as a phenomenon; the end runs on its own clock.
     */
    ASTEROID("asteroid"),

    /**
     * Steam that bursts from bare rock near whoever is about ([co.voik.agesandtheart.age.phenomena.SteamBursts]). It
     * hisses for three seconds, then jets straight out of the face it opened in; a block over it ends it. What it
     * denies is hiding from the rest in a cave. Insists on no weather.
     */
    STEAMBURST("steamburst", inflictedBy = Manifestation.STEAMBURST),
    ;

    override val aspect = Aspect.PHENOMENA

    /**
     * Whether a rung says how often this comes, written as its [Phenomena.FREQUENCY]: `plentiful tempest` is a tempest
     * twice as often, where there is nothing of it to count in space.
     */
    val comesAsOftenAsItsRung: Boolean get() = !countsInSpace && Phenomena.FREQUENCY in parameters

    /** Whether a rung means anything said of this: how much of it there is, or how often it comes. */
    val takesARung: Boolean get() = countsInSpace || comesAsOftenAsItsRung

    /** Whether this needs weather to happen at all, which a roofed Age has none of. */
    val needsWeather: Boolean get() = insistsOn != WeatherConditions.ORDINARY

    /** Whether a roof over the Age keeps it out: all but what happens in the ground, on it, or in the air anywhere. */
    val needsOpenSky: Boolean get() = this != TECTONICS && this != OVERGROWTH && this != FOG && this != STEAMBURST

    /**
     * The dials this phenomenon has, said of it alone: how often it comes where it comes and goes, how hard it
     * is where instability has harsh dials for it, and how fast it goes where it moves or grows. A page that says
     * only what this has no dial for is refused before it. A getter, since [Phenomena] is built from these entries.
     */
    override val parameters: List<Parameter>
        get() = when (this) {
            METEORS -> listOf(
                Phenomena.FREQUENCY, Phenomena.STRENGTH, Phenomena.PACE, Phenomena.SIZE, Phenomena.COLOUR, Prism.COLOURS_CYCLING,
                Prism.COLOUR_CYCLE_PACE,
            )
            SANDFALL -> listOf(Phenomena.FREQUENCY, Phenomena.STRENGTH, Phenomena.PACE, Phenomena.SIZE)
            STEAMBURST -> listOf(Phenomena.FREQUENCY, Phenomena.STRENGTH, Phenomena.SIZE)
            TORNADO -> listOf(Phenomena.FREQUENCY, Phenomena.STRENGTH, Phenomena.PACE)
            TEMPEST, BLIZZARD, FOG, TECTONICS, DELUGE, GALE -> listOf(Phenomena.FREQUENCY, Phenomena.STRENGTH)
            // A colour said of the phenomena is laid on the curtain or the bow itself, which wear their own (`phenomenaColoured`).
            AURORA, RAINBOW -> listOf(Phenomena.FREQUENCY, Phenomena.COLOUR)
            INFERNO -> listOf(Phenomena.STRENGTH)
            OVERGROWTH -> listOf(Phenomena.PACE)
            ASTEROID -> emptyList()
        }

    override fun getSerializedName(): String = key

    companion object {
        /** The phenomenon called [key], or null where nothing is. */
        fun named(key: String): Phenomenon? = entries.firstOrNull { it.key == key }
    }
}
