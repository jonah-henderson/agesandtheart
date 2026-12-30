package co.voik.agesandtheart.client

import co.voik.agesandtheart.age.word.InkTier
import co.voik.agesandtheart.age.word.WordPrice
import co.voik.agesandtheart.age.words.CoreConcepts
import io.kotest.core.spec.style.FunSpec
import net.minecraft.resources.Identifier

/** A word list ordered each way: one unheaded run by name or count, headed runs by ink and by what words apply to. */
class WordOrderingCheck : FunSpec({

    data class Row(override val word: Identifier, override val readable: String, override val stocked: Int) : OrderedWord

    fun row(name: String, stocked: Int = 0) = Row(Identifier.fromNamespaceAndPath("test", name), name, stocked)
    val charged = row("charged", stocked = 3)
    val frozen = row("frozen", stocked = 9)
    val sky = row("sky", stocked = 1)
    val gold = row("gold")
    val rows = listOf(sky, frozen, charged)
    val prices = mapOf(
        charged.word to WordPrice(InkTier.FINE, 2), frozen.word to WordPrice(InkTier.MASTERWORK, 1), sky.word to WordPrice(InkTier.FINE, 8),
    )
    val applies = mapOf(charged.word to listOf(sky.word, row("creeper").word), frozen.word to listOf(sky.word))

    val names = WordOrdering.Names(
        ink = { it.key },
        of = { it.path },
        parts = "parts",
        baseWorlds = "base worlds",
        grammar = "grammar",
        namesAPart = { it == sky.word },
        isGrammar = { it.path == "and" },
        membersOf = { "members of ${it.path}" },
    )

    fun ordered(order: WordOrder, searchedFor: String = "") = WordOrdering.grouped(
        rows,
        order,
        searchedFor,
        priceOf = { prices[it] ?: WordPrice.LEAST },
        appliesTo = { applies[it].orEmpty() },
        names = names,
    ).map { group -> group.heading to group.values.map { it.readable } }

    test("by name and by count, one run with no heading") {
        check(ordered(WordOrder.ALPHABETICAL) == listOf(null to listOf("charged", "frozen", "sky"))) { "${ordered(WordOrder.ALPHABETICAL)}" }
        check(ordered(WordOrder.STOCKED) == listOf(null to listOf("frozen", "charged", "sky"))) { "${ordered(WordOrder.STOCKED)}" }
    }

    test("by ink, the dearest ink first and the dearest word first in it, with no heading over nothing") {
        val expected = listOf("masterwork" to listOf("frozen"), "fine" to listOf("sky", "charged"))
        check(ordered(WordOrder.INK) == expected) { "${ordered(WordOrder.INK)}" }
    }

    test("a search finds a heading and keeps all under it, and otherwise keeps the rows it finds by name") {
        check(ordered(WordOrder.APPLIES_TO, "creep") == listOf("creeper" to listOf("charged"))) { "${ordered(WordOrder.APPLIES_TO, "creep")}" }
        check(ordered(WordOrder.INK, "Master") == listOf("masterwork" to listOf("frozen"))) { "${ordered(WordOrder.INK, "Master")}" }
        check(ordered(WordOrder.APPLIES_TO, "froz") == listOf("sky" to listOf("frozen"))) { "${ordered(WordOrder.APPLIES_TO, "froz")}" }
        check(ordered(WordOrder.ALPHABETICAL, "sk") == listOf(null to listOf("sky"))) { "${ordered(WordOrder.ALPHABETICAL, "sk")}" }
    }

    test("by what each applies to, a word under every one of them, then the parts of the world and what is left") {
        val expected = listOf(
            "creeper" to listOf("charged"),
            "sky" to listOf("charged", "frozen"),
            "parts" to listOf("sky"),
        )
        check(ordered(WordOrder.APPLIES_TO) == expected) { "${ordered(WordOrder.APPLIES_TO)}" }
    }

    test("the words naming members of a part are folded under that part, and what applies to nothing is sorted last") {
        val creeper = row("creeper")
        val void = row("void")
        val and = row("and")
        val grouped = WordOrdering.grouped(
            listOf(creeper, frozen, sky, void, and),
            WordOrder.APPLIES_TO,
            priceOf = { WordPrice.LEAST },
            appliesTo = { mapOf(creeper.word to listOf(sky.word), frozen.word to listOf(sky.word))[it].orEmpty() },
            takenAs = { word, _ -> setOfNotNull(CoreConcepts.MEMBER.takeIf { word == creeper.word }) },
            names = names,
        )
        val (underSky, parts, baseWorlds, grammar) = grouped
        check(underSky.heading == "sky" && underSky.values.map { it.readable } == listOf("frozen")) { "$underSky" }
        val members = underSky.subgroups.single()
        check(members.heading == "members of sky" && members.values == listOf(creeper)) { "$members" }
        check(parts.heading == "parts" && parts.values == listOf(sky)) { "$parts" }
        check(baseWorlds.heading == "base worlds" && baseWorlds.values == listOf(void)) { "$baseWorlds" }
        check(grammar.heading == "grammar" && grammar.values == listOf(and)) { "$grammar" }
    }

    test("the words a heading takes as a concept are folded beneath it where there are two, each under all of its, and a search finds them there") {
        val iron = row("iron")
        val calm = row("calm")
        val block = Identifier.fromNamespaceAndPath("test", "block")
        val wind = Identifier.fromNamespaceAndPath("test", "wind")
        val haze = Identifier.fromNamespaceAndPath("test", "haze")
        val concepts = mapOf(gold.word to setOf(block, haze), iron.word to setOf(block, haze), calm.word to setOf(wind))
        fun grouped(searchedFor: String = "") = WordOrdering.grouped(
            listOf(frozen, gold, iron, calm),
            WordOrder.APPLIES_TO,
            searchedFor,
            priceOf = { WordPrice.LEAST },
            appliesTo = { if (it == charged.word) emptyList() else listOf(sky.word) },
            takenAs = { word, _ -> concepts[word].orEmpty() },
            names = names,
        )
        val sky = grouped().single()
        check(sky.heading == "sky" && sky.values.map { it.readable } == listOf("calm", "frozen")) { "a lone concept was folded: $sky" }
        check(sky.subgroups.map { it.heading } == listOf("block", "haze")) { "folded under ${sky.subgroups.map { it.heading }}" }
        check(sky.subgroups.all { fold -> fold.values.map { it.readable } == listOf("gold", "iron") }) { "${sky.subgroups}" }
        val found = grouped("gol").single()
        check(found.values.isEmpty() && found.subgroups.all { fold -> fold.values.map { it.readable } == listOf("gold") }) { "$found" }
    }
})
