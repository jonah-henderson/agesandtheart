package co.voik.agesandtheart.age.resolution

import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Claim
import co.voik.agesandtheart.age.aspect.Holds
import co.voik.agesandtheart.age.aspect.Parameter
import co.voik.agesandtheart.age.aspect.Phenomena
import co.voik.agesandtheart.age.aspect.Phenomenon
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.aspect.Pool
import co.voik.agesandtheart.age.aspect.Rung
import co.voik.agesandtheart.age.aspect.Spawns
import co.voik.agesandtheart.age.aspect.Span
import co.voik.agesandtheart.age.aspect.Taggable
import co.voik.agesandtheart.age.aspect.Bars
import co.voik.agesandtheart.math.mix64
import co.voik.agesandtheart.math.unitDouble
import net.minecraft.resources.Identifier
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** The parts of the world that grow in places, so naming a member asks for more where it grows. */
val GROWS_IN_PLACES: Set<Aspect> = setOf(Aspect.FEATURES, Aspect.SPAWNS)

// Naming a member the world has anyway asks for half as much again (Jonah, 2026-10-05).
private const val A_MENTION_IS_WORTH = 0.5
private const val NOTHING_MORE = 0.0

// As much of the world as any one member may be talked into taking: `teeming` said twice.
private const val MOST_OF_A_WORLD = 8.0
private const val NONE_OF_IT = 0.0
private const val NO_LEAN = 0.0

/**
 * Where a description above ordinary introduces its member rather than reweighing one already there, and how many
 * one atmosphere may bring about.
 */
private val INTRODUCES_WHAT_IT_LIFTS = mapOf(Aspect.SPAWNS to 6, Aspect.PHENOMENA to 2)

/**
 * What landed asked each population to hold more or less of — the pass for the aspects nothing is drawn for. Every
 * member is asked how well it answers what landed on it, and each ground a landing is sited in is weighed on its own.
 */
internal fun Resolving.weighed(composition: AgeComposition): AgeComposition {
    var weighed = composition
    for (aspect in Aspect.entries.filter { it.holds == Holds.WEIGHTED_SET }) {
        val pool = aspect.pool ?: continue
        val speaking = speakingTo(aspect)
        if (speaking.isEmpty()) continue
        for (ground in speaking.map { it.sitedIn }.distinct()) {
            weighed = weighedIn(weighed, aspect, pool, speaking.filter { it.sitedIn == ground }, ground)
        }
    }
    return weighed
}

private fun Resolving.weighedIn(
    composition: AgeComposition,
    aspect: Aspect,
    pool: Pool,
    speaking: List<Landing>,
    ground: Identifier?,
): AgeComposition {
    fun namedBy(said: Landing) = said.admitted + listOfNotNull(said.choice?.key)
    val curated = world.availableToBroadWordsIn(aspect)
    val curatedMembers = curated.toHashSet()
    // Kept from broad words so that `teeming monsters` brings no wardens; `no monsters` strikes them all the same.
    val struckThoughHeldBack = world.candidatesFor(aspect).filter { it !in curatedMembers && isStruckByA(speaking, it) }
    // A group may be said to hold them all the same: `rich ores` are the diamonds too.
    val spokenOf = speaking.flatMap { it.members.orEmpty() }.toSet()
    val spokenOfThoughHeldBack = world.candidatesFor(aspect).filter { it !in curatedMembers && it.key in spokenOf }
    val named = speaking.flatMap(::namedBy).distinct().mapNotNull(aspect::presetFor)
    val drawnFrom = (curated + named + struckThoughHeldBack + spokenOfThoughHeldBack).distinct()
    val asked = drawnFrom.mapNotNull { member -> claimForMember(member, pool, speaking, aspect, member in curatedMembers, ground) }
    val claims = broughtWhereThereIsNone(asked, aspect, ground)
    loseWhatWasStruck(speaking, claims, ::namedBy)
    val reached = drawnAmong(claims, drawnFrom, speaking, aspect, pool)
    val capped = if (aspect == Aspect.SPAWNS && ground == null) withCaps(composition, drawnFrom, claims, speaking, aspect) else composition
    if (reached.isEmpty()) return capped
    val settled = capped.optionsFor(aspect, 0).allOf(pool)
    val claimed = (settled + spelled(reached, pool, drawnFrom, ground)).distinct()
    val timed = asOftenAsTheirRungs(capped.withOptions(aspect, pool.name, claimed), reached, speaking)
    return seldomWhereFew(timed, speaking, pool)
}

/**
 * [claims] with a few of each kind asked for in one biome ([ground]) marked to come in where that biome has none of it:
 * `trees in desert` is a few kinds of tree, where `all trees in desert` is every kind. Drawn among those that grow
 * somewhere, and only where no less than ordinary was asked for.
 */
private fun Resolving.broughtWhereThereIsNone(claims: List<Claim>, aspect: Aspect, ground: Identifier?): List<Claim> {
    val howMany = BROUGHT_OF_A_KIND[aspect]
    if (howMany == null || ground == null) return claims
    fun mayComeIn(claim: Claim) = claim.density >= Rung.ORDINARY && aspect.presetFor(claim.value)?.let(world::isPresentAnyway) == true
    val seed = mix64(draw xor aspect.ordinal.toLong() xor ground.hashCode().toLong())
    val chosen = claims.filter { it.kind != null }.groupBy { it.kind }.flatMap { (kind, ofTheKind) ->
        drawnFew(ofTheKind.filter(::mayComeIn).map { it to ALIKE }, howMany, mix64(seed xor kind.hashCode().toLong())).map { kind to it }
    }.toSet()
    return claims.map { if ((it.kind to it.value) in chosen) it.copy(introducedIfAbsent = true) else it }
}

/** How many of a kind come into a biome that has none of it: enough creatures that some suit the place. */
private val BROUGHT_OF_A_KIND = mapOf(Aspect.FEATURES to 3, Aspect.SPAWNS to 6, Aspect.STRUCTURES to 2)

/** Whether a rung said of [member] by name says how often it comes rather than how much of it there is. */
private fun saysHowOften(member: Taggable) = (member as? Phenomenon)?.comesAsOftenAsItsRung == true

/**
 * [composition] with each phenomenon among [reached] whose rung says how often it comes written to come that often,
 * where the rung was said of it by name and nothing else said how often: `plentiful tempest` is a tempest twice as
 * often, and as many tempests as there would be.
 */
private fun asOftenAsTheirRungs(
    composition: AgeComposition,
    reached: List<Claim>,
    speaking: List<Landing>,
): AgeComposition {
    val options = composition.optionsFor(Aspect.PHENOMENA, 0)
    val frequency = Phenomena.FREQUENCY.name
    val said = options.chosen[frequency].orEmpty()
    val spoken = said.map(Claim::read).flatMap { it.members }.toSet()
    fun rungNaming(key: String) = abundanceOf(speaking.filter { key in it.members.orEmpty() })
    val timed = reached
        .filter { it.polarity != Polarity.EXCEPT && it.value !in spoken }
        .filter { Phenomenon.named(it.value)?.let(::saysHowOften) == true }
        .map { it.value to rungNaming(it.value) }
        .filterNot { (_, rung) -> Rung.isOrdinary(rung) }
        .map { (key, rung) -> Phenomena.frequencyAsOftenAs(key, rung) }
    return if (timed.isEmpty()) composition else composition.withOptions(Aspect.PHENOMENA, frequency, said + timed)
}

/**
 * Every landing asking for members another struck out entirely — `teeming zombie` beside `no zombie`, or `teeming
 * monsters` beside `only cow` — comes to nothing.
 */
private fun Resolving.loseWhatWasStruck(speaking: List<Landing>, claims: List<Claim>, namedBy: (Landing) -> Collection<String>) {
    val struck = claims.filter { it.polarity == Polarity.EXCEPT }.map { it.value }.toSet()
    for (said in speaking.filter { it.polarity != Polarity.EXCEPT }) {
        val asksFor = said.members ?: namedBy(said).toSet()
        if (asksFor.isNotEmpty() && asksFor.all { it in struck }) lose(said, Decision.WHOLE)
    }
}

/** Whether a `no` that narrows, `no monsters`, takes [member] out. */
private fun Resolving.isStruckByA(speaking: List<Landing>, member: Taggable): Boolean {
    val tags = world.tagsOf(member)
    fun strikes(said: Landing): Boolean {
        val reachesIt = said.members == null || member.key in said.members.orEmpty()
        val narrowsMembers = said.narrows && said.narrowsMembers
        return said.polarity == Polarity.EXCEPT && reachesIt && narrowsMembers && said.accepts(member, tags, Bars.STRICT)
    }
    return speaking.any(::strikes)
}

/**
 * [composition] holding the caps what landed moved ([Spawns.CAPS]): for each pass, the mean of what was asked of each
 * creature in [drawnFrom] it offers, one [claims] struck out not counting. A quantifier asks its amount, and a creature
 * asked for without one is asked a mention's worth more, so `monsters` raises the monster cap a little.
 */
private fun Resolving.withCaps(
    composition: AgeComposition,
    drawnFrom: List<Taggable>,
    claims: List<Claim>,
    speaking: List<Landing>,
    aspect: Aspect,
): AgeComposition {
    val struck = claims.filter { it.polarity == Polarity.EXCEPT }.map { it.value }.toSet()
    fun quantityAskedOf(member: Taggable): Double {
        val reaching = speaking.filter { it.members == null || member.key in it.members.orEmpty() }
        val rung = abundanceOf(reaching)
        val tags = world.tagsOf(member)
        val askedFor = reaching.any { asksFor(member, tags, it, aspect) }
        return if (Rung.isOrdinary(rung) && askedFor) Rung.ORDINARY + A_MENTION_IS_WORTH else rung
    }
    val caps = drawnFrom
        .filter { it.key !in struck }
        .mapNotNull { member -> Identifier.tryParse(member.key)?.let(Spawns::passOf)?.let { it to quantityAskedOf(member) } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, asked) -> asked.average() }
        .filterValues { !Rung.isOrdinary(Rung.legible(it)) }
    if (caps.isEmpty()) return composition
    return composition.withOptions(Aspect.SPAWNS, Spawns.CAPS.name, Spawns.capsSpelled(caps))
}

/**
 * How much of the world one member should have, against what it would have had anyway, or null where nothing that
 * landed reaches it. A lean tilts by how well it answers; a bar bears down on those that clear it; naming one the
 * world has anyway asks for a little more of it unless an amount was asked; `only` and `except` keep and strike.
 */
private fun Resolving.claimForMember(
    member: Taggable,
    pool: Pool,
    speaking: List<Landing>,
    aspect: Aspect,
    alreadyInThePool: Boolean,
    ground: Identifier?,
): Claim? {
    val reaching = speaking.filter { it.members == null || member.key in it.members.orEmpty() }
    val tags = world.tagsOf(member)
    fun strikes(said: Landing) = said.strikes(member, tags) || !said.withinItsLimits(tags)
    if (reaching.any { it.narrows && strikes(it) }) return Claim(member.key, Polarity.EXCEPT, confinedTo = ground)

    val insisting = reaching.filter { said -> insistsOn(member, tags, said, aspect) }
    val insisted = insisting.sumOf { it.pullOn(tags) }
    val mentions = reaching.count { it.choice?.key == member.key }
    val mentioned = if (world.isPresentAnyway(member)) mentions * A_MENTION_IS_WORTH else NOTHING_MORE
    val leaned = reaching.sumOf { it.leanOn(member, tags) }
    val wanting = insisting + reaching.filter { it !in insisting && it.leanOn(member, tags) > 0.0 }
    val polarity = wanting.map { it.polarity }.firstOrNull { it != Polarity.ASSERTED }
    // Struck by name, `no desert`: named outright, and still asked for none of it.
    if (polarity == Polarity.EXCEPT) return Claim(member.key, Polarity.EXCEPT, confinedTo = ground)
    // A rung said of a phenomenon by name may say how often it comes instead ([asOftenAsTheirRungs]).
    val rung = abundanceOf(reaching.filterNot { saysHowOften(member) && it.members != null })
    val isQuantified = !Rung.isOrdinary(rung)
    val mentionedUnlessQuantified = if (isQuantified) NOTHING_MORE else mentioned
    val asked = (Rung.ORDINARY + mentionedUnlessQuantified + insisted + leaned) * rung
    val weight = Rung.legible(asked.coerceIn(pool.leastKept, MOST_OF_A_WORLD))
    if (weight <= NONE_OF_IT) return Claim(member.key, Polarity.EXCEPT, confinedTo = ground)

    fun namesItOutright(said: Landing) = said.choice?.key == member.key || member.key in said.admitted
    val namedOutright = reaching.any(::namesItOutright)
    val isPutInABiome = namedOutright && ground != null
    val widened = isPutInABiome || reaching.any { it.everywhere || it.everyKind }
    val growsInPlaces = aspect in GROWS_IN_PLACES
    val namedWhereItGrows = namedOutright && growsInPlaces && !widened
    val described = polarity == null && !widened && (!namedOutright || namedWhereItGrows)
    // `all phenomena`, `structures everywhere`: nothing is said of any one member but that it is wanted.
    val isAskedForWithTheRest = reaching.any { it.effects.isEmpty() && (it.everywhere || it.everyKind) }
    val speaksForItself = isAskedForWithTheRest || isPutInABiome || (namedOutright && !world.isPresentAnyway(member))
    val nothingToSay = polarity == null && Rung.isOrdinary(weight) && alreadyInThePool && !speaksForItself
    if (nothingToSay) return null
    return Claim(
        member.key,
        polarity ?: Polarity.ASSERTED,
        weight,
        confinedTo = ground,
        onlyWhereItGrows = described,
        introducedIfAbsent = described && namedOutright,
        kind = insisting.firstOrNull()?.word.takeIf { described && !namedOutright && ground != null },
        everywhere = when (aspect) {
            Aspect.PHENOMENA -> reaching.any { it.everywhere }
            Aspect.STRUCTURES -> widened
            else -> false
        },
    )
}

/** Whether [said] narrows its members to ones [member] is among, as strictly as this Age reads it. */
private fun Resolving.insistsOn(member: Taggable, tags: Map<String, Double>, said: Landing, aspect: Aspect): Boolean {
    val strictness = if (said.polarity != Polarity.ASSERTED) Bars.STRICT else strictnessOf(aspect, said)
    // Striking is not asking: `lifeless sea` takes the fish out and asks for nothing that is left.
    val narrowsTowardSomething = said.choice != null || said.wanted.isNotEmpty()
    return said.narrows && said.narrowsMembers && narrowsTowardSomething && said.accepts(member, tags, strictness)
}

/** Whether [said] asks for [member]: names it, or insists on it. */
private fun Resolving.asksFor(member: Taggable, tags: Map<String, Double>, said: Landing, aspect: Aspect): Boolean {
    val namesIt = said.choice?.key == member.key || member.key in said.admitted
    return said.polarity == Polarity.ASSERTED && (namesIt || insistsOn(member, tags, said, aspect))
}

/**
 * How many times as much of a member [landings] ask for: every abundance among them, and of a joined run the one furthest
 * from ordinary, so `rich and plentiful ores` are plentiful whichever is written first.
 */
internal fun abundanceOf(landings: List<Landing>): Double {
    val asked = landings.mapNotNull { landing ->
        val rungs = landing.effects.filterIsInstance<Effect.Abundance>().map { it.rung }
        if (rungs.isEmpty()) null else landing.joined to rungs.fold(Rung.ORDINARY, Double::times)
    }
    val (alone, joined) = asked.partition { (run, _) -> run == null }
    val ofEachRun = joined.groupBy({ (run, _) -> run }, { (_, rung) -> rung }).values.map { rungs -> rungs.maxBy { abs(ln(it)) } }
    return (alone.map { (_, rung) -> rung } + ofEachRun).fold(Rung.ORDINARY, Double::times)
}

/**
 * How strict this Age is being about one landing in one aspect — a cut drawn once, between nothing and its own
 * bars, so the same word written twice gives two worlds. Only the uncertain carriers move.
 */
private fun Resolving.strictnessOf(aspect: Aspect, said: Landing): Double {
    val key = draw xor (aspect.ordinal * Resolving.ASPECT_STRIDE) xor
        (said.word.hashCode().toLong() * Resolving.WORD_MIXER) xor Resolving.STRICTNESS_SALT
    return XoroshiroRandomSource(key).nextDouble() * Bars.STRICT
}

/**
 * What a lift brings about, drawn rather than taken whole where it introduces its member. A lean is drawn weighted by
 * how hard it leaned, so `foreboding` makes an Age dreadful with a few of the right things rather than the catalogue.
 * An amount said of the whole of a pool that starts empty, which has nothing to have more of, says **how many** are
 * brought about instead ([amountBringsAbout]), any named there among them, and a lean only tilts which: `plentiful
 * phenomena` brings many about but not every one, and `few phenomena` one or two. Those drawn are brought about as a
 * named one is, and that amount is how many there are, never how much of each.
 */
private fun Resolving.drawnAmong(
    reached: List<Claim>,
    drawnFrom: List<Taggable>,
    speaking: List<Landing>,
    aspect: Aspect,
    pool: Pool,
): List<Claim> {
    val allowed = INTRODUCES_WHAT_IT_LIFTS[aspect] ?: return reached
    val byKey = drawnFrom.associateBy(Taggable::key)
    fun leanedOn(claim: Claim): Double {
        val member = byKey[claim.value] ?: return NO_LEAN
        val tags = world.tagsOf(member)
        return speaking.sumOf { it.leanOn(member, tags) }
    }
    val seed = mix64(draw xor aspect.ordinal.toLong())
    val amount = amountSaidOfTheWhole(speaking, pool)
    if (amount != null) {
        fun isDescribed(claim: Claim) = claim.onlyWhereItGrows && !claim.introducedIfAbsent
        val brought = reached.count { it.polarity != Polarity.EXCEPT && !isDescribed(it) }
        val among = reached.filter { it.polarity != Polarity.EXCEPT && isDescribed(it) }
            .map { it to (ALIKE + leanedOn(it)).coerceAtLeast(NO_LEAN) }
        val howMany = amountBringsAbout(amount, drawnFrom.size, mix64(seed xor AMOUNT_SALT)) - brought
        // Those that answer what was said of them all come first: `few swift phenomena` are ones with a pace.
        val dials = dialsSaidOfTheWhole(speaking)
        val (answering, others) = among.partition { (claim, _) ->
            dials.isEmpty() || (Phenomenon.named(claim.value)?.answers(dials) ?: 0) > 0
        }
        val chosenFirst = drawnFew(answering, howMany, seed)
        val chosen = chosenFirst + drawnFew(others, howMany - chosenFirst.size, seed)
        fun withoutTheAmount(claim: Claim) =
            if (claim.polarity == Polarity.EXCEPT) claim else claim.copy(density = Rung.legible(claim.density / amount))
        return reached.filter { !isDescribed(it) || it.value in chosen }
            .map { if (it.value in chosen) it.copy(onlyWhereItGrows = false) else it }
            .map(::withoutTheAmount)
    }
    val lifted = reached
        .filter { it.onlyWhereItGrows && !it.introducedIfAbsent && it.kind == null && it.density > Rung.ORDINARY }
        .map { it to leanedOn(it) }
        .filter { (_, leaned) -> leaned > NO_LEAN }
    if (lifted.size <= allowed) return reached
    val dropped = lifted.map { it.first.value }.toSet() - drawnFew(lifted, allowed, seed)
    return reached.filterNot { it.value in dropped }
}

/** The amount said of the whole of [pool] where it starts empty — `plentiful phenomena` — or null where none was. */
internal fun amountSaidOfTheWhole(speaking: List<Landing>, pool: Pool): Double? {
    if (!pool.startsEmpty) return null
    val amount = abundanceOf(speaking.filter { it.members == null && it.polarity == Polarity.ASSERTED })
    return amount.takeUnless { Rung.isOrdinary(it) }
}

/**
 * How many of the [poolSize] members of a pool that starts empty [amount] said of the whole of it brings about. More
 * than ordinary, the share `amount / (amount + 1)` of it, give or take one: two thirds at `plentiful`, seven to nine of
 * twelve phenomena, and four fifths at `teeming`. Less, one, and a second as likely as the amount: `few` is one or two.
 */
private fun amountBringsAbout(amount: Double, poolSize: Int, seed: Long): Int {
    if (amount < Rung.ORDINARY) return if (unitDouble(seed) < amount) A_FEW else ONE
    val aboutAsMany = (poolSize * amount / (amount + Rung.ORDINARY)).roundToInt()
    val giveOrTake = (unitDouble(seed) * (GIVE_OR_TAKE * 2 + 1)).toInt() - GIVE_OR_TAKE
    return (aboutAsMany + giveOrTake).coerceIn(ONE, poolSize)
}

private const val ONE = 1
private const val A_FEW = 2

/** How far either side of its share an amount may bring about, in members. */
private const val GIVE_OR_TAKE = 1

/** How likely a member is to be drawn for an amount before any lean on it: every one alike. */
internal const val ALIKE = 1.0

// Arbitrary, only so that how many are drawn and which are drawn fall apart.
private const val AMOUNT_SALT = 0x414D_4F55_4E54L

/**
 * [composition] with every phenomenon an amount below ordinary said of them all brought about written to come seldom,
 * as `infrequent` writes it, where nothing said how often it comes: `few phenomena` are one or two, and rarely.
 */
private fun seldomWhereFew(composition: AgeComposition, speaking: List<Landing>, pool: Pool): AgeComposition {
    val amount = amountSaidOfTheWhole(speaking, pool) ?: return composition
    if (amount > Rung.ORDINARY) return composition
    val options = composition.optionsFor(Aspect.PHENOMENA, 0)
    val frequency = Phenomena.FREQUENCY.name
    val said = options.chosen[frequency].orEmpty()
    val saidOf = said.map(Claim::read)
    if (saidOf.any { it.members.isEmpty() }) return composition
    val spoken = saidOf.flatMap { it.members }.toSet()
    val brought = Phenomena.claimsIn(options).map { it.value }.filter { it !in spoken }
    val seldom = brought.map { Claim(SELDOM.spelled(), members = listOf(it)).spelled() }
    return if (seldom.isEmpty()) composition else composition.withOptions(Aspect.PHENOMENA, frequency, said + seldom)
}

/** How often `infrequent` writes a phenomenon to come: a sixth to a third as often as its own. */
private val SELDOM = Span(-1.0, -0.6)

/** [howMany] of [among], drawn without replacement and weighted by how hard each was leaned on. */
internal fun drawnFew(among: List<Pair<Claim, Double>>, howMany: Int, seed: Long): Set<String> {
    val left = among.toMutableList()
    val chosen = mutableSetOf<String>()
    var roll = seed
    while (chosen.size < howMany && left.isNotEmpty()) {
        roll = mix64(roll)
        val landing = unitDouble(roll) * left.sumOf { it.second }
        var walked = NO_LEAN
        var taken = left.lastIndex
        for (index in left.indices) {
            walked += left[index].second
            if (walked > landing) {
                taken = index
                break
            }
        }
        chosen += left[taken].first.value
        left.removeAt(taken)
    }
    return chosen
}

/** These claims as a recipe holds them, collapsed to the population's word for emptiness where all are struck. */
private fun spelled(claims: List<Claim>, pool: Pool, drawnFrom: List<Taggable>, ground: Identifier?): List<String> {
    val emptied = pool.emptiedBy ?: return claims.map { it.spelled() }
    val everythingStruck = claims.size == drawnFrom.size && claims.all { it.polarity == Polarity.EXCEPT }
    return if (everythingStruck && ground == null) listOf(emptied) else claims.map { it.spelled() }
}

/**
 * A population's roll grown to what a landing asked, where no page described a body — only into silence, and the
 * largest asked rather than the sum. Where a page did describe one, a count asked beside it comes to nothing.
 */
internal fun Resolving.cast(composition: AgeComposition): AgeComposition =
    Aspect.entries.filter { it.holds == Holds.POPULATION }.fold(composition) { held, aspect ->
        val speaking = speakingTo(aspect)
        val counting = speaking.filter { it.settings[Parameter.CAST]?.toIntOrNull() != null }
        if (speaking.any { it.body != null }) {
            counting.forEach { lose(it, Parameter.CAST) }
            return@fold held
        }
        val asked = counting.mapNotNull { it.settings[Parameter.CAST]?.toIntOrNull() }.maxOrNull()
        if (asked == null) held else held.withCastOf(aspect, asked)
    }

/** As many bodies of each population as pages described. */
internal fun Resolving.describedMembers(composition: AgeComposition): AgeComposition =
    said.mapNotNull { landing -> landing.body?.let { landing.aspect to it } }
        .groupBy({ it.first }, { it.second })
        .entries.fold(composition) { held, (aspect, bodies) -> held.withCastOf(aspect, bodies.max() + 1) }

/** An abundance landing on an aspect that counts — `teeming stars` — sets how many there are. */
internal fun Resolving.counted(composition: AgeComposition): AgeComposition =
    Aspect.entries.fold(composition) { held, aspect ->
        val count = aspect.count ?: return@fold held
        val rung = abundanceOf(speakingTo(aspect).filter { it.members == null })
        if (Rung.isOrdinary(rung)) return@fold held
        val at = count.at(rung)
        held.withOptions(aspect, count.parameter.name, listOf(Span(at, at).spelled()))
    }

/** An abundance landing on a seated member of an aspect that counts them — `few tunnels` — sets how many there are. */
internal fun Resolving.countedMembers(composition: AgeComposition): AgeComposition =
    Aspect.entries.fold(composition) { held, aspect ->
        val count = aspect.memberCount ?: return@fold held
        val rung = abundanceOf(speakingTo(aspect).filter { it.members != null })
        if (Rung.isOrdinary(rung)) return@fold held
        val at = count.at(rung)
        held.withOptions(aspect, count.parameter.name, listOf(Span(at, at).spelled()))
    }
