package co.voik.agesandtheart.age.resolution

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus.resolved
import co.voik.agesandtheart.age.Register
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec

/**
 * An `arrival in` what the Age plainly cannot hold is charged, against the words that ruled it out; one in what may be
 * there is not, whether or not a search would find it.
 */
@Tags(NEEDS_REGISTRIES)
class LinkingInCheck : FunSpec({

    fun anchorOf(book: List<String>) = book[book.indexOf("arrival") + 2]

    /** The incoherence charged against [book]'s anchor, at each seed. */
    fun linkFlaws(book: List<String>) = SEEDS.map { seed ->
        resolved(seed, *book.toTypedArray()).instability.flaws
            .filter { it.register == Register.INCOHERENT && anchorOf(book) in it.words }
    }

    /** Each book, with the word that ruled its anchor out. */
    val ruledOut = listOf(
        listOf("no", "jungle", "biomes", "arrival", "in", "jungle") to "jungle",
        listOf("gentle", "landmass", "arrival", "in", "cratered") to "gentle",
        listOf("empty", "sea", "arrival", "in", "sea") to "empty",
        listOf("no", "zombie", "arrival", "in", "zombie") to "zombie",
    )

    val mayBeThere = listOf(
        listOf("no", "villages", "structures", "arrival", "in", "villages"),
        listOf("no", "structures", "arrival", "in", "villages"),
        listOf("only", "desert", "biomes", "arrival", "in", "jungle"),
        listOf("gentle", "landmass", "arrival", "in", "gentle", "landmass"),
        listOf("only", "desert", "biomes", "arrival", "in", "desert"),
        listOf("overworld", "landmass", "arrival", "in", "sea"),
        listOf("overworld", "landmass", "arrival", "in", "villages"),
        listOf("overworld", "landmass", "arrival", "in", "jungle"),
    )

    for ((book, rulingWord) in ruledOut) {
        test("a link in ${anchorOf(book)} is charged in '${book.joinToString(" ")}'") {
            val flaws = linkFlaws(book)
            check(flaws.all { it.size == 1 }) { "the link went uncharged, or was charged twice: $flaws" }
            check(flaws.all { rulingWord in it.single().words }) {
                "the charge did not name what ruled it out: $flaws"
            }
        }
    }

    for (book in mayBeThere) {
        test("a link in ${anchorOf(book)} is not charged in '${book.joinToString(" ")}'") {
            val flaws = linkFlaws(book)
            check(flaws.all { it.isEmpty() }) { "a link in what may be there was charged: $flaws" }
        }
    }
}) {
    private companion object {
        val SEEDS = listOf(1L, 2L, 3L)
    }
}
