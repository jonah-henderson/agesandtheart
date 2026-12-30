package co.voik.agesandtheart.age.resolution

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.age.AgeTemplate
import co.voik.agesandtheart.age.CompositionSpelling
import co.voik.agesandtheart.age.Register
import co.voik.agesandtheart.age.Showing
import co.voik.agesandtheart.age.SpendingSetting
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Features
import co.voik.agesandtheart.age.aspect.Phenomena
import co.voik.agesandtheart.age.aspect.Phenomenon
import co.voik.agesandtheart.age.aspect.Rung
import co.voik.agesandtheart.age.aspect.Sea
import co.voik.agesandtheart.age.aspect.SkyBodies
import co.voik.agesandtheart.age.aspect.Span
import co.voik.agesandtheart.age.aspect.Spawns
import co.voik.agesandtheart.age.aspect.Structures
import co.voik.agesandtheart.age.aspect.Terrain
import co.voik.agesandtheart.age.aspect.Underground
import co.voik.agesandtheart.age.phenomena.Happenings
import co.voik.agesandtheart.age.reading.ShippedBooks
import co.voik.agesandtheart.age.reading.ShippedBooks.resolved
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/** The resolver on landings: what fills, steers, weighs and mints, and what is charged (`the-world-model.md` §5). */
@Tags(NEEDS_REGISTRIES)
class ResolutionCheck : FunSpec({

    fun Resolution.spelled() = CompositionSpelling.spell(CompositionSpelling.Written(composition, template, instability))

    fun Resolution.option(aspect: Aspect, parameter: String, member: Int = 0) =
        composition.optionsFor(aspect, member).allSpelled(parameter)

    fun Resolution.incoherentPairs() =
        instability.flaws.filter { it.register == Register.INCOHERENT }.map { it.words.toSet() }.toSet()

    test("a member struck by name is struck and asked for nothing besides") {
        for (row in listOf("age no dripstone_caves", "age no zombie", "age no villages")) {
            val spelled = ShippedBooks.resolved(row).composition.toString()
            check("[except]" in spelled && "except,amount" !in spelled) { "'$row' came back as $spelled" }
        }
    }

    test("`no` before a described land, sea or underground rules it out, and asks for nothing in its place") {
        for (seed in 0L..<20L) {
            fun composed(row: String) = ShippedBooks.resolved(row, seed).composition
            check(composed("age no molten sea").seas == listOf(Sea.WATER)) { "'no molten sea' poured ${composed("age no molten sea").seas}" }
            check(!composed("age no frozen sea").seaNamed) { "'no frozen sea' asked for a sea" }
            val land = composed("age no cratered landmass").terrains
            check(land == listOf(Terrain.OVERWORLD) || land.all(Terrain::standsUnasked)) { "'no cratered landmass' stood on $land" }
            check(composed("age no hollow underground").underground == Underground.NOISE_CAVES)
            check(composed("age pillared landmass no cratered landmass").terrains == listOf(Terrain.PILLARS))
        }
        val besideAnother = ShippedBooks.resolved("age molten sea no frozen sea")
        check(besideAnother.incoherentPairs().isEmpty()) { "ruling out what nothing asked for was charged: ${besideAnother.instability.flaws}" }
    }

    test("a strike spares what it marks with a bang, and asks for nothing it leaves standing") {
        val strikesTheMonstersButTheUndead = Landing(
            listOf(Effect.Excludes(Aspect.SPAWNS, setOf("#hostile", "!#undead"))),
            Place(Aspect.SPAWNS),
            word = "by_hand",
            page = 0,
            saidOf = 0,
            chance = 1.0,
        )
        val book = Book(listOf(strikesTheMonstersButTheUndead), possible = listOf(strikesTheMonstersButTheUndead), template = null, cost = 1, pagesLaid = 1)
        val spelled = Resolver.resolve(ShippedBooks.world, book, seed = 0L).composition.toString()
        check("minecraft:creeper[except]" in spelled) { "a creeper was not struck: $spelled" }
        check("minecraft:zombie[except]" !in spelled) { "a zombie was struck though the undead were spared: $spelled" }
        check("caps" !in spelled) { "a strike raised the caps of what it left: $spelled" }
    }

    test("a landing built by hand is resolved: a choice seats its landform, a setting steers it") {
        val chosen = Landing(
            listOf(Effect.Chooses(Aspect.TERRAIN, "pillared"), Effect.Sets(ParameterKey("size"), "1.0..1.0")),
            Place(Aspect.TERRAIN),
            word = "by_hand",
            page = 0,
            saidOf = 0,
            chance = 1.0,
        )
        val book = Book(listOf(chosen), possible = listOf(chosen), template = null, cost = 4, pagesLaid = 1)
        val world = Resolver.resolve(ShippedBooks.world, book, seed = 0L)
        check(world.composition.presets.any { it.aspect == Aspect.TERRAIN && it.key == "pillared" }) { world.spelled() }
        check(world.option(Aspect.TERRAIN, "size").mapNotNull(Span::read) == listOf(Span(1.0, 1.0))) { world.spelled() }
        check(world.instability.isCoherent && world.cost == 4) { "$world" }
    }

    /** A catalogue's member is there only where chosen, so describing one still chooses it. */
    test("a described landform or underground is still the one chosen") {
        val world = resolved("age large fissured underground small gentle landmass")
        check(world.composition.presets.any { it.aspect == Aspect.UNDERGROUND && it.key == "fissured" }) { world.spelled() }
        check(world.composition.presets.any { it.aspect == Aspect.TERRAIN && it.key == "gentle" }) { world.spelled() }
        check(world.option(Aspect.UNDERGROUND, "size").mapNotNull(Span::read) == listOf(Span(0.5, 0.5))) { world.spelled() }
    }

    test("a cold climate is cold, and an Age nobody described is the ordinary one") {
        val cold = resolved("age frozen climate")
        val temperature = cold.option(Aspect.CLIMATE, "temperature").mapNotNull(Span::read)
        check(temperature.isNotEmpty() && temperature.all { it.most <= -0.45 }) { cold.spelled() }
        check(resolved("age").instability.isCoherent) { "an Age nobody described is at odds with itself" }
    }

    test("two words disagreeing where they land are charged, the same at every seed, and only once") {
        val charged = (1L..5L).map { seed -> resolved("frozen scorching age", seed).incoherentPairs() }
        check(charged.all { it == setOf(setOf("frozen", "scorching")) }) { "frozen against scorching charged $charged" }
    }

    test("weather under a roof is charged, whether a word or the rock made the roof") {
        for (weather in listOf("tempest", "deluge", "blizzard", "rainbow")) {
            check(resolved("age $weather").incoherentPairs().isEmpty()) { "$weather under an open sky was charged" }
            val written = resolved("lost age $weather").incoherentPairs()
            check(setOf("lost", weather) in written) { "$weather under a written roof charged $written" }
            val rock = resolved("age subterranean $weather").incoherentPairs()
            check(setOf("subterranean", weather) in rock) { "$weather under roofing rock charged $rock" }
            val divided = resolved("age subterranean and gentle landmass $weather").incoherentPairs()
            check(setOf("subterranean", weather) !in divided) { "$weather over rock that roofs only part of the Age was charged" }
        }
        check(resolved("age sunless sun tempest").incoherentPairs().isEmpty()) { "a tempest in an Age with no sun was charged" }
    }

    test("no blizzard blows where no snow falls, and only a word sure to bring one is charged") {
        for (ban in listOf("snow", "snowfall")) {
            for (seed in 1L..8L) {
                val asked = resolved("blizzard age no $ban", seed)
                check(Happenings.claimsIn(asked.composition).isEmpty()) { "no $ban left a blizzard at seed $seed" }
                check(asked.incoherentPairs() == setOf(setOf("blizzard", ban))) { "no $ban charged ${asked.incoherentPairs()}" }
                val mightHave = resolved("stormy age no $ban", seed)
                check(Happenings.claimsIn(mightHave.composition).none { it.value == Phenomenon.BLIZZARD.key }) { "stormy brought one past no $ban" }
                check(mightHave.instability.isCoherent) { "stormy under no $ban was charged at seed $seed" }
            }
        }
        check(resolved("snowfall age").composition.letsSnowFall) { "snowfall kept itself from falling" }
        val setting = SpendingSetting.of(resolved("no snowfall age").composition)
        check(Showing.SNOWFALL !in setting.has) { "instability could still buy a blizzard" }
    }

    test("words that never share a place never clash, and `and` waives what they would") {
        check(resolved("age frozen climate scorching sun").incoherentPairs().isEmpty()) { "a cold climate under a hot sun clashed" }
        check(resolved("age small landmass colossal rainbow").incoherentPairs().isEmpty()) { "a small land and a colossal bow clashed" }
        val asked = resolved("age frozen and scorching climate")
        check(asked.incoherentPairs().isEmpty()) { "a climate divided on purpose was charged: ${asked.instability}" }
    }

    test("what a word said of the whole Age aims at a part replaces what it offers everything there") {
        for (book in listOf("looming age sheer landmass low clouds", "looming age skyborne landmass overcast clouds")) {
            val charged = (1L..5L).map { seed -> resolved(book, seed).incoherentPairs() }
            check(charged.all { it.isEmpty() }) { "'$book' was charged $charged" }
        }
        for (seed in 1L..5L) {
            val looming = resolved("looming age", seed)
            val ceiling = looming.option(Aspect.CLOUD, "ceiling").mapNotNull(Span::read)
            check(ceiling.none { it.least >= RAISED_WITH_THE_LAND }) { "a looming Age raised its clouds: ${looming.spelled()}" }
        }
    }

    test("a block named answers a material asked for by tag where it carries the tag, and the thing is made of it") {
        for (book in listOf("age ancient blackstone arches", "age black blackstone arches", "age black blackstone landmass")) {
            val written = resolved(book)
            check(written.incoherentPairs().isEmpty()) { "'$book' was charged: ${written.instability}" }
        }
        val arches = resolved("age ancient blackstone arches").option(Aspect.FEATURES, Features.PLACES.name)
        check(arches.any { "arches" in it && "blackstone" in it }) { "ancient blackstone arches were made of $arches" }
        val rock = resolved("age black blackstone landmass").option(Aspect.TERRAIN, Terrain.STONE.name)
        check(rock.map(Any::toString) == listOf("minecraft:blackstone")) { "black blackstone land was $rock" }
    }

    test("a material asked for by tag gives way to a block named where its word says more of the thing, and clashes where not") {
        val gold = resolved("age ancient gold_block arches")
        check(gold.incoherentPairs().isEmpty()) { "ancient gold arches were charged: ${gold.instability}" }
        val placed = gold.option(Aspect.FEATURES, Features.PLACES.name)
        check(placed.any { "arches" in it && "gold_block" in it }) { "ancient gold arches were made of $placed" }
        val red = resolved("age red blackstone arches").incoherentPairs()
        check(red == setOf(setOf("red", "blackstone"))) { "red blackstone went uncharged: $red" }
        val molten = resolved("age molten granite landmass").incoherentPairs()
        check(molten == setOf(setOf("molten", "granite"))) { "molten granite went uncharged: $molten" }
    }

    test("a flaw names the page it was laid on, so a word laid twice is marked only where it went wrong") {
        val flaws = resolved("age teeming cow teeming").instability.flaws
        check(flaws.size == 1 && flaws.single().pages == listOf(3)) { "the second 'teeming' was flawed as $flaws" }
    }

    /** Laid bare, `beautiful` offers a blue sky; an aimed `red sky` overrules it, and nothing is charged for that. */
    test("a minting is made of what its clause laid, at the size its clause asked") {
        val obelisks = resolved("age colossal gold_block obelisks")
        val placed = obelisks.option(Aspect.FEATURES, Features.PLACES.name)
        check(placed.any { "obelisks" in it && "gold_block" in it }) { obelisks.spelled() }
        check(obelisks.instability.isCoherent) { "${obelisks.instability}" }
        val spring = resolved("age gold_block springs")
        check(spring.incoherentPairs() == setOf(setOf("gold_block", "springs"))) { "a spring of gold: ${spring.instability}" }
    }

    test("two mintings of one pattern are two things, and what each clause says is said of its own") {
        val lakes = resolved("age teeming deep obsidian lakes teeming shallow lava lakes")
        check(lakes.instability.isCoherent) { "${lakes.instability}" }
        val placed = lakes.option(Aspect.FEATURES, Features.PLACES.name).filter { "lake" in it }
        check(placed.any { "obsidian" in it } && placed.any { "lava" in it }) { lakes.spelled() }
        check(resolved("age deep lakes shallow lakes").incoherentPairs().isEmpty()) { "two lakes of water apart were charged" }
        check(resolved("age deep shallow lakes").incoherentPairs() == setOf(setOf("deep", "shallow"))) { "one lake deep and shallow went uncharged" }
    }

    test("a quantifier counts the stars, and each sun described is a body") {
        val stars = resolved("age teeming stars")
        check(stars.option(Aspect.STARS, SkyBodies.STARS.name).isNotEmpty()) { stars.spelled() }
        check(resolved("age red sun colossal sun").composition.membersIn(Aspect.SUN) == 2) { "two suns described, not two suns" }
    }

    test("an amount said of the cave a book chose counts its tunnels, and the underground's own page takes none") {
        val few = resolved("age few tunnelled underground")
        check(few.option(Aspect.UNDERGROUND, Underground.DENSITY.name).mapNotNull(Span::read) == listOf(Span(-0.5, -0.5))) { few.spelled() }
        val underground = resolved("age few underground")
        check(underground.composition == resolved("age underground").composition) { underground.spelled() }
    }

    test("motionless air stills the wind and the clouds, and roots no creature") {
        val still = resolved("age motionless air")
        check(still.option(Aspect.CLOUD, "still").toList() == listOf("true")) { still.spelled() }
        check(still.option(Aspect.AIR, "wind").mapNotNull(Span::read) == listOf(Span(-1.0, -1.0))) { still.spelled() }
        check(still.option(Aspect.SPAWNS, "still").isEmpty()) { still.spelled() }
    }

    test("open underground asks for larger caves, and a riddled landmass for more of them") {
        val open = resolved("age open underground")
        val sized = open.option(Aspect.UNDERGROUND, Terrain.SIZE.name).mapNotNull(Span::read).single()
        check(sized.least >= 0.3 && sized.most <= 0.8) { open.spelled() }
        val riddled = resolved("age riddled landmass")
        val denser = riddled.option(Aspect.UNDERGROUND, Underground.DENSITY.name).mapNotNull(Span::read).single()
        check(denser.least >= 0.5) { riddled.spelled() }
    }

    test("empty underground leaves the rock without monsters") {
        val empty = resolved("age empty underground")
        check(empty.option(Aspect.SPAWNS, Spawns.NONE_BELOW.name).toList() == listOf("true")) { empty.spelled() }
    }

    test("an empty landmass is the void, with nothing built and nothing beneath it") {
        val empty = resolved("age empty landmass")
        check(empty.composition.terrains == listOf(Terrain.VOID)) { empty.spelled() }
        val built = empty.composition.optionsFor(Aspect.STRUCTURES).skewOn(Structures.BUILT)
        check(built.emptied || "#built" in built.struck) { "an empty landmass still builds: ${empty.spelled()}" }
        check(empty.composition.hasNothingBeneathIt) { "the void had ground beneath it" }
    }

    test("a colour on the stars tints them, and on meteors burns them in it") {
        val stars = resolved("age red stars")
        val tint = SkyBodies.starTintOf(stars.composition.optionsFor(Aspect.STARS))
        check(tint != null && tint.red == 1.0f && tint.green < tint.red) { "red stars were tinted $tint: ${stars.spelled()}" }
        check(SkyBodies.starTintOf(resolved("age stars").composition.optionsFor(Aspect.STARS)) == null) { "plain stars were tinted" }
        val meteors = resolved("age red meteors").composition.optionsFor(Aspect.PHENOMENA)
        check(Phenomena.colourOf(meteors, Phenomenon.METEORS) == "red") { "red meteors burned ${Phenomena.colourOf(meteors, Phenomenon.METEORS)}" }
    }

    test("an amount said of all phenomena says how many come, any named among them: seven to nine at plentiful") {
        val seeds = 0L..<40L
        fun broughtBy(row: String) = seeds.map { seed ->
            Phenomena.claimsIn(resolved(row, seed).composition.optionsFor(Aspect.PHENOMENA)).map { it.value }
        }
        fun howManyIn(row: String) = broughtBy(row).map { it.size }.toSet()
        val plentiful = howManyIn("age plentiful phenomena")
        check(plentiful == setOf(7, 8, 9)) { "plentiful phenomena brought $plentiful" }
        val teeming = howManyIn("age teeming phenomena")
        check(teeming == setOf(9, 10, 11)) { "teeming phenomena brought $teeming" }
        val few = howManyIn("age few phenomena")
        check(few == setOf(1, 2)) { "few phenomena brought $few" }
        check(howManyIn("age plentiful sandfall") == setOf(1)) { "plentiful sandfall brought more than its sandfall" }
        check(howManyIn("age plentiful tempest phenomena") == setOf(1)) { "plentiful tempests brought more than tempests" }
        check(howManyIn("teeming age") == setOf(0)) { "a teeming Age brought phenomena" }
        val withInfernos = broughtBy("age plentiful inferno phenomena")
        check(withInfernos.all { Phenomenon.INFERNO.key in it }) { "plentiful inferno phenomena left the inferno out" }
        val howManyWithInfernos = withInfernos.map { it.size }.toSet()
        check(howManyWithInfernos == setOf(7, 8, 9)) { "plentiful inferno phenomena brought $howManyWithInfernos" }
        val inferno = resolved("age plentiful inferno phenomena").composition.optionsFor(Aspect.PHENOMENA)
        val burns = Phenomena.claimFor(inferno, Phenomenon.INFERNO)?.density
        check(burns == Rung.ORDINARY) { "plentiful inferno phenomena burned at $burns" }
    }

    test("few phenomena come seldom, and as often as the book said where it said") {
        fun oftenIn(row: String): List<Double> {
            val options = resolved(row).composition.optionsFor(Aspect.PHENOMENA)
            return Phenomena.claimsIn(options).map { claim ->
                val phenomenon = Phenomenon.named(claim.value) ?: error("${claim.value} is no phenomenon")
                Phenomena.recurrenceOf(options, phenomenon, 0L).often
            }
        }
        val few = oftenIn("age few phenomena")
        check(few.isNotEmpty() && few.all { it < 1.0 / 2 }) { "few phenomena came $few times as often as their own" }
        val frequent = oftenIn("age few frequent phenomena")
        check(frequent.isNotEmpty() && frequent.all { it > 2.0 }) { "few frequent phenomena came $frequent times as often" }
        val named = resolved("age tempest").composition.optionsFor(Aspect.PHENOMENA)
        check(Phenomena.recurrenceOf(named, Phenomenon.TEMPEST, 0L).often == 1.0) { "a tempest alone came seldom" }
    }

    test("a colour aimed at a creature draws it in that colour, at the inhabitants all of them, and laid bare none") {
        fun coloursOf(row: String) = Spawns.coloursIn(resolved(row).composition.optionsFor(Aspect.SPAWNS))
        val zombie = coloursOf("age red zombie")
        check(zombie.byType.keys.map { it.toString() } == listOf("minecraft:zombie") && zombie.everyCreature == null) { "$zombie" }
        check(coloursOf("age red inhabitants").everyCreature != null) { "red inhabitants left the creatures their own colours" }
        // A bare colour dangles and is drawn onto any word of the corpus that takes it, a creature among them.
        check(coloursOf("age red").everyCreature == null) { "a red Age recoloured every creature" }
        check(coloursOf("age black sheep").isNone) { "black sheep recoloured the sheep rather than its wool" }
    }

    test("nether and end are the realms' whole worlds, their rock where it is the head's, and the old names read as them") {
        fun worldOf(row: String) = resolved(row).let { it.template to it.composition.terrains }
        check(worldOf("nether age") == (AgeTemplate.INFERNAL to listOf(Terrain.NETHER))) { "nether was ${worldOf("nether age")}" }
        check(worldOf("gentle nether age") == (AgeTemplate.INFERNAL to listOf(Terrain.HILLS))) { "gentle nether was ${worldOf("gentle nether age")}" }
        check(worldOf("age nether landmass") == (AgeTemplate.OVERWORLD to listOf(Terrain.NETHER))) {
            "nether landmass was ${worldOf("age nether landmass")}"
        }
        check(worldOf("end age") == (AgeTemplate.DARK_VOID to listOf(Terrain.END))) { "end was ${worldOf("end age")}" }
        check(worldOf("infernal age") == worldOf("nether age")) { "the retired infernal read as ${worldOf("infernal age")}" }
        check(worldOf("dark_void age") == worldOf("end age")) { "the retired dark_void read as ${worldOf("dark_void age")}" }
        fun arrivalOf(row: String) = resolved(row).composition.linkIn
        check(arrivalOf("link in jungle age") == arrivalOf("arrival in jungle age") && arrivalOf("link in jungle age") != null) {
            "the retired link read as ${arrivalOf("link in jungle age")}"
        }
    }

    test("what the reading charged and dropped reaches the instability, and the cost is every page's ink") {
        val after = resolved("age colossal")
        check(after.instability.flaws.any { it.register == Register.DANGLES }) { "colossal laid after the Age was not charged" }
        check(resolved("age xyzzy").dropped == listOf("xyzzy")) { "a page that is no word was not dropped" }
        val cost = resolved("age sunless").cost
        check(cost == 1 + 4) { "age and sunless cost $cost, where the age page is one and sunless four" }
    }
})

/** The least of the height `looming` offers the land. */
private const val RAISED_WITH_THE_LAND = 0.35
