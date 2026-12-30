package co.voik.agesandtheart.age.words

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Claim
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.aspect.Terrain
import co.voik.agesandtheart.age.aspect.Underground
import co.voik.agesandtheart.age.reading.Draw
import co.voik.agesandtheart.age.reading.Drawn
import co.voik.agesandtheart.age.reading.Reader
import co.voik.agesandtheart.age.reading.WorldMembership
import co.voik.agesandtheart.age.resolution.Effect
import co.voik.agesandtheart.age.resolution.Landing
import co.voik.agesandtheart.age.resolution.ParameterKey
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/** The groups, the formation, the mintings and the trees we ship (`notes/the-word-rework.md`, step 6). */
@Tags(NEEDS_REGISTRIES)
class ThingsCheck : FunSpec({

    val words by lazy { ShippedWords.with() }
    val membership by lazy { WorldMembership(ShippedCorpus.vocabulary) }

    fun drawn(row: String): Drawn {
        val reading = Reader.read(words, row.split(" "), membership, 0L)
        return Draw.of(reading, words, membership, ShippedCorpus.vocabulary, { false }, 0L)
    }

    fun landed(row: String): List<Landing> = drawn(row).landed

    fun effects(row: String): List<Effect> = landed(row).flatMap { it.effects }

    fun set(row: String, part: Aspect, parameter: String): List<String> = effects(row)
        .mapNotNull(ShippedWords::turned).filter { (key, _) -> key == ParameterKey(parameter, part) }.map { (_, value) -> value }

    test("what we ship loads and fits") {
        check(words.problems.isEmpty()) { "what we ship does not fit: ${words.problems.take(10)}" }
    }

    test("a group takes what its part takes, of its own members: `oak trees`, `red oak trees`; `bat fish` refused, `zombie trees` two things") {
        check(Effect.Chooses(Aspect.FEATURES, "minecraft:oak") in effects("oak trees age")) { "oak trees: ${effects("oak trees age")}" }
        check(set("red trees age", Aspect.FEATURES, "colour") == listOf("red")) { "red trees: ${effects("red trees age")}" }
        val redOaks = "red oak trees age"
        check(set(redOaks, Aspect.FEATURES, "colour") == listOf("red") && set(redOaks, Aspect.LEAVES, "colour").isEmpty()) {
            "red oak trees coloured every tree's leaves: ${effects(redOaks)}"
        }
        check(effects(redOaks).none { it is Effect.Chooses }) { "red oak trees asked for oaks as well as colouring them: ${effects(redOaks)}" }
        check(set("colossal trees age", Aspect.FEATURES, "size") == listOf("1.0..1.0")) { "colossal trees took nothing of the features' page" }
        check(drawn("bat fish age").dangling.any { it.written == "bat" }) { "bat fish were read as fish" }
        val besideTheTrees = effects("zombie trees age")
        check(Effect.Chooses(Aspect.SPAWNS, "minecraft:zombie") in besideTheTrees && besideTheTrees.none { it is Effect.Chooses && it.aspect == Aspect.FEATURES }) {
            "zombie trees were not a zombie beside the trees: $besideTheTrees"
        }
        check(Effect.Chooses(Aspect.FEATURES, "minecraft:birch_checked") in effects("birch trees age")) { "birch trees: ${effects("birch trees age")}" }
    }

    test("a ban after the last `age` is the Age's, and a page written with `no` that nothing takes lands nothing") {
        check(Effect.Bans("minecraft:dirt") in effects("age no dirt")) { "age no dirt: ${effects("age no dirt")}" }
        val stranded = drawn("no sheep fliers age")
        check(stranded.dangling.singleOrNull()?.let { it.written == "sheep" && it.drawnOnto == null } == true) {
            "a negated sheep nothing took was drawn as ${stranded.dangling}"
        }
        check(stranded.landed.none { it.word == "sheep" }) { "a negated sheep landed: ${stranded.landed}" }
    }

    test("a single tree is said of what holds it, never standing alone: `birch trees`, `birch age`, and `age birch` dangling") {
        check(Effect.Chooses(Aspect.FEATURES, "minecraft:birch_checked") in effects("birch age")) { "birch age: ${effects("birch age")}" }
        check(drawn("age birch").dangling.any { it.written == "birch" }) { "a birch stood alone" }
        check(drawn("age spruce").dangling.any { it.written == "spruce" }) { "a derived spruce stood alone" }
        check(Effect.Chooses(Aspect.FEATURES, "minecraft:spruce") in effects("spruce trees age")) { "spruce trees: ${effects("spruce trees age")}" }
        check(drawn("age jungle_tree").dangling.isEmpty()) { "jungle_tree, a noun, did not stand as a thing" }
    }

    test("a struck tree is struck as described: by its leaves' colour, its girth, and every word said of it") {
        fun struck(book: String): Set<String> = ShippedCorpus.vocabulary.written("$book age".split(" "), 0L).resolution.composition
            .optionsFor(Aspect.FEATURES, 0).chosen["grows"].orEmpty().map(Claim::read)
            .filter { it.polarity == Polarity.EXCEPT }.map { it.value.removePrefix("minecraft:") }.toSet()
        check(struck("no oak trees") == setOf("oak")) { "no oak trees struck ${struck("no oak trees")}" }
        check(struck("no red trees") == setOf("red_poplar", "red_poplar_leaf_litter")) { "no red trees struck ${struck("no red trees")}" }
        check(struck("no blue trees").isEmpty()) { "no blue trees struck ${struck("no blue trees")}" }
        val giants = struck("no large trees")
        check("mega_spruce_checked" in giants && "dark_oak_checked" in giants && "pale_oak_checked" in giants) { "no large trees struck $giants" }
        check(giants.none { it in setOf("spruce", "oak", "fancy_oak_checked", "jungle_tree") }) { "no large trees struck the small ones: $giants" }
    }

    test("a wood put somewhere is its trees, and `all` is every kind of what follows it") {
        for (book in listOf("acacia in desert age", "cherry in desert age", "no oak in desert age")) {
            check(drawn(book).dangling.isEmpty()) { "'$book' dangles ${drawn(book).dangling}" }
        }
        check(landed("all monsters in desert age").any { it.everyKind && it.sitedIn?.path == "desert" }) { "every monster was not put in the desert" }
        check(landed("all jungle age").all { it.polarity == Polarity.ONLY }) { "`all jungle` was not nothing but jungle" }
        check(landed("all jungle trees age").none { it.polarity == Polarity.ONLY }) { "`all jungle trees` made the Age nothing but jungle" }
    }

    test("`all` before a block is all of what the block is said of, but for the blocks named of some one thing") {
        fun wholly(book: String) = effects(book).filterIsInstance<Effect.Wholly>().map { it.block }
        for (book in listOf("all stone age", "age all stone", "all stone age gold_block villages")) {
            check(wholly(book) == listOf("minecraft:stone")) { "'$book' was wholly ${wholly(book)}" }
            check(drawn(book).dangling.isEmpty()) { "'$book' dangles ${drawn(book).dangling}" }
        }
        check(set("all stone villages age", Aspect.STRUCTURES, "wholly") == listOf("true")) { "the villages were not stone throughout" }
        check(landed("all stone villages age").none { it.everyKind }) { "`all stone villages` was every kind of village" }
        check(wholly("stone age").isEmpty() && drawn("all lava age").dangling.any { it.written == "all" }) { "a plain or a flowing Age was made whole" }
    }

    test("a block said of the Age stands in formations, and seldom makes the land, where the land's own page always does") {
        fun seeds(book: String, holds: (List<Effect>) -> Boolean): Int = (0L..<200L).count { seed ->
            val reading = Reader.read(words, book.split(" "), membership, seed)
            holds(Draw.of(reading, words, membership, ShippedCorpus.vocabulary, { false }, seed).landed.flatMap { it.effects })
        }
        val ofGold = Effect.Sets(ParameterKey("stone", Aspect.TERRAIN), "minecraft:gold_block")
        check(seeds("gold_block age") { Effect.MadeOf("minecraft:gold_block") in it } == 200) { "a gold Age without gold formations" }
        val kinds = (0L..<200L).map { seed ->
            val reading = Reader.read(words, listOf("gold_block", "age"), membership, seed)
            Draw.of(reading, words, membership, ShippedCorpus.vocabulary, { false }, seed).landed
                .flatMap { it.effects }.filterIsInstance<Effect.Mints>().map { it.pattern }
        }
        check(kinds.all { it.size in 1..3 } && kinds.count { it.size == 1 } > 100) { "gold Ages stood in ${kinds.map { it.size }} kinds of formation" }
        check(kinds.flatten().toSet().size > 12) { "gold Ages only ever stood in ${kinds.flatten().toSet()}" }
        val golden = seeds("gold_block age") { ofGold in it }
        check(golden in 1..30) { "$golden of 200 gold Ages were gold all through" }
        val built = seeds("gold_block age") { Effect.Sets(ParameterKey("material", Aspect.STRUCTURES), "minecraft:gold_block") in it }
        check(built in 30..100) { "$built of 200 gold Ages had buildings of gold" }
        check(seeds("gold_block landmass age") { ofGold in it } == 200) { "`gold_block landmass` was not always gold" }
        check(effects("no gold_block age").none { it is Effect.MadeOf || it is Effect.Mints }) { "a ban on gold raised it" }
    }

    test("a place teems with what lives there and nothing that hunts, and little land is small islands") {
        fun teeming(book: String) = landed(book).single { Effect.Abundance(4.0) in it.effects }.place.members.toString()
        for (book in listOf("teeming sea age", "teeming ocean age")) {
            check("minecraft:cod" in teeming(book) && "drowned" !in teeming(book)) { "'$book' teems with ${teeming(book)}" }
        }
        val onLand = teeming("teeming landmass age")
        check("minecraft:cow" in onLand && "minecraft:cod" !in onLand && "minecraft:zombie" !in onLand) { "the land teems with $onLand" }
        check(Effect.Chooses(Aspect.TERRAIN, "archipelagic") in effects("scarce landmass age")) { "little land was no islands" }
        val below = teeming("teeming underground age")
        check("minecraft:bat" in below && "minecraft:warden" !in below && "minecraft:zombie" !in below) { "the caves teem with $below" }
    }

    test("an amount of the underground is how many caves it has, and never stands on rock whose caves are as they are") {
        for ((word, density) in listOf("scarce" to "-1.0..-1.0", "plentiful" to "0.5..0.5", "teeming" to "1.0..1.0")) {
            check(set("$word underground age", Aspect.UNDERGROUND, "density") == listOf(density)) { "$word underground: ${effects("$word underground age")}" }
        }
        val fixed = (0L..<40L).map { ShippedCorpus.resolved(it, "plentiful", "underground").composition }
            .filter { it.underground == Underground.NOISE_CAVES && Terrain.OVERWORLD in it.terrains }
        check(fixed.isEmpty()) { "${fixed.size} Ages of plentiful caves kept vanilla's" }
    }

    test("what is said of a biome stays its own before `biomes`, and what it cannot take goes on to the thing after it") {
        check(effects("red desert biomes age").toSet() == effects("red desert age").toSet()) { "red desert biomes: ${effects("red desert biomes age")}" }
        check(Effect.Chooses(Aspect.BIOMES, "minecraft:desert") in effects("large desert biomes age")) { "large desert biomes held no desert" }
        check(set("stone jungle villages age", Aspect.STRUCTURES, "material") == listOf("minecraft:stone")) { "the jungle kept the stone" }
        check(set("all stone jungle villages age", Aspect.STRUCTURES, "wholly") == listOf("true")) { "the jungle kept the villages from being all stone" }
    }

    test("`ocean` is the biome named alone, and the sea where it is described or struck") {
        fun partsOf(book: String) = landed(book).map { it.place.aspect }.toSet()
        for (book in listOf("ocean age", "only ocean age")) check(partsOf(book) == setOf(Aspect.BIOMES)) { "'$book' landed on ${partsOf(book)}" }
        for (book in listOf("lava ocean age", "deep ocean age", "no ocean age")) check(Aspect.BIOMES !in partsOf(book)) { "'$book' was the biome" }
        check(effects("lava ocean age") == effects("lava sea age")) { "a lava ocean is not a lava sea" }
    }

    test("`no monsters` strikes every hostile creature, and `teeming monsters` asks four times as many") {
        val struck = landed("no monsters age").filter { it.polarity == Polarity.EXCEPT }
        check(struck.any { landing -> landing.effects.any { it is Effect.Restricts && "hostile" in it.bars } }) { "no monsters: $struck" }
        check(Effect.Abundance(4.0) in effects("teeming monsters age")) { "teeming monsters were not teeming" }
    }

    test("herds are of whatever creature is named, and their size is how many arrive together") {
        check(Effect.Chooses(Aspect.SPAWNS, "minecraft:zombie") in effects("zombie herds age")) { "zombie herds: ${effects("zombie herds age")}" }
        check(Effect.Chooses(Aspect.SPAWNS, "minecraft:warden") in effects("herds of warden age")) { "herds of warden: ${effects("herds of warden age")}" }
        check(set("colossal herds age", Aspect.SPAWNS, "herd") == listOf("1.0..1.0")) { "colossal herds: ${effects("colossal herds age")}" }
    }

    test("a minting is made of what its phrase names, at the size, height and spacing it asks") {
        val obelisks = effects("colossal gold_block obelisks age")
        check(obelisks.any { it is Effect.Mints && it.pattern == "agesandtheart:obelisks" }) { "no obelisks: $obelisks" }
        check(Effect.MadeOf("minecraft:gold_block") in obelisks) { "the obelisks were not of gold: $obelisks" }
        check(set("colossal gold_block obelisks age", Aspect.FEATURES, "size") == listOf("1.0..1.0")) { "the obelisks were not colossal" }
        check(set("high obelisks age", Aspect.FEATURES, "tallness") == listOf("0.6..1.0")) { "high obelisks were not tall" }
        check(set("high lakes age", Aspect.FEATURES, "altitude") == listOf("0.6..1.0")) { "high lakes did not lie high" }
        check(effects("monuments age").count { it is Effect.Mints } == 7) { "monuments did not mint every monumental shape" }
    }

    test("monuments lean the structures toward the monumental and the underground toward great halls, and no more") {
        val leans = effects("monuments age").filterIsInstance<Effect.Leans>()
        check(Effect.Leans(Aspect.STRUCTURES, mapOf("#monumental" to 1.0)) in leans) { "monuments: $leans" }
        check(Effect.Leans(Aspect.UNDERGROUND, mapOf("great_halls" to 1.0)) in leans) { "monuments: $leans" }
        check(leans.none { it.aspect == Aspect.FEATURES || it.aspect == Aspect.TERRAIN }) { "monuments leaned too far: $leans" }
    }
})
