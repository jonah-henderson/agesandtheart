package co.voik.agesandtheart.age.resolution

import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.AgeTemplate
import co.voik.agesandtheart.age.Flaw
import co.voik.agesandtheart.age.Instability
import co.voik.agesandtheart.age.LinkAnchor
import co.voik.agesandtheart.age.strikes
import co.voik.agesandtheart.age.Register
import co.voik.agesandtheart.age.Seam
import co.voik.agesandtheart.age.Spread
import co.voik.agesandtheart.age.MadeWholly
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.MATERIAL_PARAMETERS
import co.voik.agesandtheart.age.aspect.Phenomena
import co.voik.agesandtheart.age.aspect.Phenomenon
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.aspect.Pool
import co.voik.agesandtheart.age.aspect.Sea
import co.voik.agesandtheart.age.aspect.Share
import co.voik.agesandtheart.age.aspect.Sky
import co.voik.agesandtheart.age.aspect.SkyBodies
import co.voik.agesandtheart.age.aspect.Terrain
import co.voik.agesandtheart.age.aspect.Underground
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import kotlin.random.Random

/**
 * A book in, a world out (`the-world-model.md` §5). What landed fills the catalogues, steers the parameters,
 * weighs the populations and mints the features, and the template lies underneath what the book spoke to. What clashed
 * was settled and charged before ([clashesAmong]); what only the composed world shows to be at odds is charged here. A pure function of (world, book, seed): an Age is rebuilt
 * from its recipe on every open.
 */
object Resolver {

    /** [book] resolved at [seed]; a [draw] given in place of its own holds two books to one, so they differ only by what they say. */
    fun resolve(world: WorldFacts, book: Book, seed: Long, draw: Long = drawOf(book, seed)): Resolution {
        // What is said of the whole Age rather than of any part of it is set aside from what each part resolves.
        val (ofTheWholeAge, landings) = book.landings.partition(Landing::isOfTheWholeAge)
        val resolving = Resolving(world, landings, draw, book.possible.map(Landing::at).toSet())
        resolving.flaws += book.chargedBeforeResolving
        resolving.flaws += bannedButAskedFor(book.possible)
        val filled = Aspect.entries.associateWith { resolving.fill(it) }
        val resolved = with(resolving) { describedMembers(weighed(steer(cast(compose(filled))))) }
        val template = book.template?.let(AgeTemplate::named) ?: AgeTemplate.ORDINARY
        // A word that only rules something out asks for nothing, so the template's own stays unless it is what was ruled out.
        val askedOf = resolving.said.filterNot { it.rulesOutWhatItDescribes }.map { it.aspect }
        val ruledOutOfTheTemplate = template.world().presets.filter(resolving::isRuledOut).map { it.aspect }
        val mixedUnasked = listOfNotNull(Aspect.TERRAIN.takeIf { resolving.mixesUnaskedLand(book, template, resolved, ofTheWholeAge) })
        val spokenTo = (askedOf + ruledOutOfTheTemplate + mixedUnasked).toSet()
        val linkIn = ofTheWholeAge.firstNotNullOfOrNull { it.linksIn }
        val described = with(resolving) { reconciled(countedMembers(counted(mintedFeatures(resolved)))) }.laidOver(template.world(), spokenTo)
            .let { with(resolving) { reconciled(bringingTheLandformOf(linkIn, it)) } }
            .copy(
                banned = ofTheWholeAge.flatMap { it.banned }.toSet(),
                wholly = whollyMadeOf(ofTheWholeAge, landings),
                linkIn = linkIn,
            )
        val brought = resolving.phenomenonBroughtTo(described)
        val happening = if (brought == null) described else described.withHappening(brought)
        val composition = resolving.phenomenaColoured(happening)
        resolving.flaws += resolving.mintingsThatCannotHold()
        resolving.flaws += resolving.tidesWithNoMoon(composition)
        resolving.flaws += resolving.weatherUnderARoof(composition)
        resolving.flaws += resolving.linkInWhatCannotBeThere(composition, ofTheWholeAge)
        return Resolution(
            composition = composition,
            instability = Instability(resolving.flaws.distinctBy(Flaw::identity), pages = book.pagesLaid),
            cost = book.cost,
            template = template,
            dropped = book.unread,
            cameToNothing = resolving.cameToNothing(),
            lostDecisions = resolving.lostDecisions(),
            divided = resolving.divisions(),
            brought = brought,
        )
    }

    /**
     * What `all stone age` makes the Age of, but for the blocks [landings] name for some one thing: `all stone age
     * gold_block villages` has villages of gold.
     */
    private fun whollyMadeOf(ofTheWholeAge: List<Landing>, landings: List<Landing>): MadeWholly? {
        val blocks = ofTheWholeAge.flatMap { it.wholly }.toSet().ifEmpty { return null }
        val banned = ofTheWholeAge.flatMap { it.banned }.toSet()
        val named = landings.filterNot(Landing::fromTheWholeAge).flatMap(::blocksNamedBy).toSet()
        return MadeWholly(blocks - banned, named - blocks)
    }

    private fun blocksNamedBy(landing: Landing): List<String> = landing.effects.mapNotNull { effect ->
        when (effect) {
            is Effect.Sets -> effect.value.takeIf { effect.parameter.name in MATERIAL_PARAMETERS }
            is Effect.MadeOf -> effect.substance
            is Effect.Chooses -> effect.member.takeIf { effect.aspect == Aspect.SEA }
            else -> null
        }
    }

    /**
     * Landforms that `and` joined, or that one word brought together, meeting as one country ([Seam.MERGED]) wherever
     * two with ground to ease into each other meet. A territory that cannot be eased keeps a drawn seam round it
     * ([Spread.uneased], drawn with the rest in [AgeComposition.seamed]). Rival words keep the seam chance draws.
     */
    private fun Resolving.reconciled(composition: AgeComposition): AgeComposition {
        val divided = composition.membersIn(Aspect.TERRAIN) > 1
        val twoCanMeet = composition.terrains.count(Terrain::reconciles) >= 2
        val formAskedFor = composition.spreadOf(Aspect.TERRAIN).drawn != null
        if (!divided || !twoCanMeet || formAskedFor || wasContested(Aspect.TERRAIN)) return composition
        return composition.copy(spreads = composition.spreads.withSeam(Aspect.TERRAIN, Seam.MERGED))
    }

    /**
     * Whether an Age whose book said nothing of its land stands on a mixture of the ordinary country ([fill] drew it)
     * rather than its world's own rock. Only over the overworld's, half the time where no page named that world
     * (`overworld age` is the overworld, its rock included, as `nether age` is the nether), or always where the book said how many or
     * how big its caves are, since that rock's own are as they are, or its `arrival` names a landform, which that rock takes
     * none beside; the nether and the End keep theirs.
     */
    private fun Resolving.mixesUnaskedLand(book: Book, template: AgeTemplate, resolved: AgeComposition, ofTheWholeAge: List<Landing>): Boolean {
        val saidNothingOfTheLand = speakingTo(Aspect.TERRAIN).all { it.rulesOutWhatItDescribes }
        val standsOnTheOverworld = template.ownRock == Terrain.OVERWORLD
        if (!saidNothingOfTheLand || !standsOnTheOverworld) return false
        if (ofTheWholeAge.any { landing -> landing.linksIn?.let(::landformsToBring).orEmpty().isNotEmpty() }) return true
        val ofTheCaves = resolved.optionsFor(Aspect.UNDERGROUND, 0).chosen
        val turnsItsCaves = Underground.DENSITY.name in ofTheCaves || Terrain.SIZE.name in ofTheCaves
        if (turnsItsCaves && resolved.underground == Underground.NOISE_CAVES) return true
        if (book.template != null) return false
        return XoroshiroRandomSource(draw xor Resolving.UNASKED_LAND_SALT xor MIXTURE_SALT).nextDouble() < UNASKED_LAND_MIXED
    }

    /** The landforms [anchor] names that can be laid beside another: neither a whole world's rock nor rock to the ceiling. */
    private fun landformsToBring(anchor: LinkAnchor): List<Terrain> {
        if (anchor.aspect != Aspect.TERRAIN) return emptyList()
        return anchor.members.sorted().mapNotNull { key -> Terrain.entries.firstOrNull { it.key == key } }
            .filterNot { it.isVanillas || it.roofsTheWorld }
    }

    /**
     * [composition] with a landform its book's `arrival` names round the origin, where it stands on none of them; as it is
     * where the land is a whole world's own rock, or shut overhead, and can have none laid in it.
     */
    private fun Resolving.bringingTheLandformOf(anchor: LinkAnchor?, composition: AgeComposition): AgeComposition {
        if (anchor == null || composition.roofedByItsRock) return composition
        val takesNoOther = composition.terrains.any { it.isVanillas }
        val isThere = composition.terrains.any { it.key in anchor.members }
        val brought = landformsToBring(anchor)
        if (takesNoOther || isThere || brought.isEmpty()) return composition
        val one = brought.random(Random(draw))
        val spread = composition.spreadOf(Aspect.TERRAIN)
        return composition.copy(
            terrains = composition.terrains + one,
            spreads = composition.spreads.with(
                Aspect.TERRAIN, spread.copy(shares = spread.shares + Share.LEAST_SHARE_OF_A_WORLD, lastIsTheArrivals = true),
            ),
        )
    }

    private const val UNASKED_LAND_MIXED = 0.5
    private const val MIXTURE_SALT = 0x0B1E_7D3AL

    /** What [book] draws by at [seed]: the seed salted by the words that landed, so silence varies with the book. */
    fun drawOf(book: Book, seed: Long): Long = seed xor saltOf(book.landings)

    /** A seed-sized number for what was written, whatever order it was laid in, so silence varies with the book. */
    private fun saltOf(landings: List<Landing>): Long = landings.map(Landing::word).distinct().sorted()
        .fold(0L) { salt, word -> salt xor (word.hashCode().toLong() * Resolving.WORD_MIXER) }

    /**
     * Weather asked for where the Age is roofed, by a word or by its rock: it cannot fall, and the book asked for it.
     * An Age without a sun is not roofed, and keeps its weather.
     */
    private fun Resolving.weatherUnderARoof(composition: AgeComposition): List<Flaw> {
        if (!Sky.isRoofed(composition)) return emptyList()
        val needingWeather = Phenomena.claimsIn(composition.optionsFor(Aspect.PHENOMENA, 0))
            .mapNotNull { claim -> Phenomenon.entries.firstOrNull { it.key == claim.value } }
            .filter(Phenomenon::needsWeather)
            .map(Phenomenon::key)
        fun asksForWeather(landing: Landing) = landing.effects.any { effect ->
            when (effect) {
                is Effect.Chooses -> effect.member in needingWeather
                is Effect.Admits -> effect.members.any { it in needingWeather }
                else -> false
            }
        }
        fun roofs(landing: Landing): Boolean {
            val sealsTheSky = landing.settings[Sky.SEALED.name] == true.toString()
            val rock = Terrain.entries.firstOrNull { it.key == landing.choice?.key }
            val choosesRockThatRoofs = !landing.rulesOutWhatItDescribes && landing.aspect == Aspect.TERRAIN && rock?.roofsTheWorld == true
            return sealsTheSky || choosesRockThatRoofs
        }
        val roofing = said.filter(::roofs)
        return speakingTo(Aspect.PHENOMENA).filter(::asksForWeather).map { asking ->
            flaw(Register.INCOHERENT, listOf(asking) + roofing, Aspect.SKY)
        }
    }

    /**
     * A link asked to arrive in what the Age plainly cannot hold: a landform or a sea its rock has no room for, or a
     * feature or creature the book struck by name. Charged with the words that ruled it out. Anything else is the
     * exception the book makes to what it says of the rest, and is there.
     */
    private fun Resolving.linkInWhatCannotBeThere(composition: AgeComposition, ofTheWholeAge: List<Landing>): List<Flaw> {
        val anchor = composition.linkIn ?: return emptyList()
        val linking = ofTheWholeAge.firstOrNull { it.linksIn == anchor } ?: return emptyList()
        val rulingOut = wordsRulingOut(composition, anchor) ?: return emptyList()
        return listOf(flaw(Register.INCOHERENT, listOf(linking) + rulingOut, anchor.aspect))
    }

    /** What rules [anchor] out of [composition], or null where it may be there. */
    private fun Resolving.wordsRulingOut(composition: AgeComposition, anchor: LinkAnchor): List<Landing>? {
        val aspect = anchor.aspect
        if (aspect == Aspect.SEA) return speakingTo(Aspect.SEA).takeIf { composition.roofedByItsRock && composition.seas.all(Sea::isEmpty) }
        if (anchor.members.isEmpty()) return null
        if (aspect == Aspect.TERRAIN) {
            val standsOnNoneOfThem = composition.terrains.none { it.key in anchor.members }
            return speakingTo(Aspect.TERRAIN).takeIf { standsOnNoneOfThem }
        }
        if (!composition.strikes(anchor)) return null
        fun leavesOut(landing: Landing) = landing.polarity == Polarity.EXCEPT || landing.effects.any { it is Effect.Excludes }
        return speakingTo(aspect).filter(::leavesOut)
    }

    /** A pull asked of a moon in an Age with no moon: the tide cannot happen, and the book asked for one. */
    private fun Resolving.tidesWithNoMoon(composition: AgeComposition): List<Flaw> {
        if (!composition.optionsFor(Aspect.MOON).isTrue(SkyBodies.ABSENT)) return emptyList()
        val onTheMoon = speakingTo(Aspect.MOON)
        val removing = onTheMoon.filter { SkyBodies.ABSENT.name in it.settings }
        return onTheMoon.filter { SkyBodies.PULL.name in it.settings }.map { pulling ->
            flaw(Register.INCOHERENT, listOf(pulling) + removing, Aspect.MOON)
        }
    }
}
