package co.voik.agesandtheart.age.word

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus.vocabulary
import co.voik.agesandtheart.age.reward.DangerScoring
import co.voik.agesandtheart.book.FoundBookKind
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import kotlin.random.Random

/**
 * The advanced books are where danger's words are shown (design §7.7): one way to a paying Age in common ink, since the
 * deretheni it leads to is what buys the dearer inks, and about one book in eight an Age that pays by itself.
 */
@Tags(NEEDS_REGISTRIES)
class DangerBooksCheck : FunSpec({

    val paysAt by lazy { DangerScoring.table.lines.paysAt }

    val advanced by lazy {
        vocabulary.generation.grammar(FoundBookKind.ADVANCED.grammar) ?: error("the pack ships no advanced grammar")
    }

    val advancedPages by lazy { (1L..BOOKS_DRAWN).flatMap { seed -> advanced.expand(Random(seed)) }.toSet() }

    /** The danger books, each with the seed it was drawn at. */
    val dangerBooks by lazy {
        val danger = advanced.copy(start = DANGER_RULE)
        (1L..BOOKS_DRAWN).map { seed -> seed to danger.expand(Random(seed)) }
    }

    fun inkOf(page: String): InkTier = vocabulary.word(page)?.let(vocabulary::inkFor) ?: InkTier.COMMON

    test("the advanced books teach, in common ink, the words of Ages that pay") {
        fun isTaughtInCommonInk(page: String) = page in advancedPages && inkOf(page) == InkTier.COMMON
        val paying = DangerScoring.ANCHORS.filter { (_, rated) -> rated >= paysAt }.map { (sentence, _) -> sentence.split(" ") }
        val taught = paying.filter { pages -> pages.all(::isTaughtInCommonInk) }
        val readout = paying.joinToString("\n") { pages ->
            val missing = pages.filterNot(::isTaughtInCommonInk).map { page -> if (page in advancedPages) "$page (${inkOf(page).key} ink)" else "$page (untaught)" }
            "  ${pages.joinToString(" ")}: ${if (missing.isEmpty()) "taught" else "lacks ${missing.joinToString()}"}"
        }
        check(taught.size >= ROUTES_WANTED) {
            "the advanced books teach ${taught.size} of the paying Ages in common ink, where $ROUTES_WANTED are wanted:\n$readout"
        }
    }

    test("the danger books' words need no masterwork ink") {
        val words = dangerBooks.flatMap { (_, pages) -> pages }.toSet()
        val dearer = words.filter { inkOf(it) == InkTier.MASTERWORK }
        check(dearer.isEmpty()) { "the danger books use dearer ink for ${dearer.joinToString { "$it (${inkOf(it).key})" }}" }
    }

    test("about one advanced book in eight is an Age that pays") {
        val paying = (1L..BOOKS_DRAWN).count { seed -> DangerScoring.dangerOf(advanced.expand(Random(seed)), seed).score >= paysAt }
        val share = paying.toDouble() / BOOKS_DRAWN
        check(share in SHARE_THAT_PAYS) { "$paying of $BOOKS_DRAWN advanced books pay, where the share wanted is $SHARE_THAT_PAYS" }
    }
})

/** The advanced grammar's rule for the danger books. */
private const val DANGER_RULE = "paying_age"

/** One in eight, give or take what a draw of [BOOKS_DRAWN] strays by. */
private val SHARE_THAT_PAYS = 0.08..0.17

/** As `BookCheck` draws: more seeds than the grammar has distinct expansions. */
private const val BOOKS_DRAWN = 500L

/** Ages that pay, written wholly in what the advanced books teach in common ink: one, `meteors` having gone to fine. */
private const val ROUTES_WANTED = 1
