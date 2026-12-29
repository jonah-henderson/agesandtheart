package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.NEEDS_REGISTRIES
import co.voik.agesandtheart.ShippedCorpus
import co.voik.agesandtheart.age.AgeComposition
import co.voik.agesandtheart.age.AgeRecipe
import co.voik.agesandtheart.age.AgeWorld
import co.voik.agesandtheart.age.AspectOptions
import co.voik.agesandtheart.age.FormerRungs
import co.voik.agesandtheart.age.Spending
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Options
import co.voik.agesandtheart.age.aspect.Phenomena
import co.voik.agesandtheart.age.aspect.Phenomenon
import co.voik.agesandtheart.age.aspect.ORDINARY_SHARE
import co.voik.agesandtheart.age.aspect.Recurrence
import co.voik.agesandtheart.age.aspect.Terrain
import com.mojang.serialization.JsonOps
import io.kotest.core.annotation.Tags
import io.kotest.core.spec.style.FunSpec
import kotlin.math.abs

/**
 * A rung counts a phenomenon in space where there is something of it to count, and says how often it comes where
 * there is not, written as its frequency; a phenomenon with neither refuses it. An Age written while the rung was
 * kept as itself still comes as often.
 */
@Tags(NEEDS_REGISTRIES)
class FrequencySplitCheck : FunSpec({

    fun parses(vararg pages: String) = ShippedCorpus.vocabulary.written(listOf("age", *pages), 0L).reading.readsAsLaid

    test("a rung on a phenomenon that is one state over the whole Age says how often it comes, and how much nothing") {
        for (key in listOf("tempest", "fog", "blizzard", "meteors", "deluge")) {
            val phenomenon = requireNotNull(Phenomenon.named(key))
            for (pages in listOf(listOf("teeming", key), listOf("teeming", key, "phenomena"))) {
                val written = ShippedCorpus.vocabulary.written(listOf("age") + pages, 0L)
                val row = pages.joinToString(" ")
                check(written.reading.readsAsLaid) { "'$row' was not read" }
                val options = written.resolution.composition.optionsFor(Aspect.PHENOMENA, 0)
                val brought = Phenomena.claimsIn(options).map { it.value }
                check(brought == listOf(key)) { "'$row' brought $brought" }
                val often = Phenomena.recurrenceOf(options, phenomenon, 0L).often
                check(abs(often - 4.0) < CLOSE_ENOUGH) { "'$row' came $often times as often" }
            }
        }
        for (key in listOf("inferno", "asteroid")) check(!parses("teeming", key)) { "'teeming $key' was read" }
    }

    test("a page saying only what a phenomenon has no dial for is refused before it") {
        val refused = listOf(
            listOf("frequent", "inferno"), listOf("constant", "overgrowth"),
            listOf("strong", "overgrowth"), listOf("swift", "tempest"),
        )
        for (pages in refused) check(!parses(*pages.toTypedArray())) { "'${pages.joinToString(" ")}' was read" }
        // An inferno accepts nothing, so a frequency waits past it for the phenomena, which take it.
        val read = listOf(
            listOf("swift", "overgrowth"), listOf("strong", "inferno", "phenomena"), listOf("frequent", "tempest"),
            listOf("frequent", "inferno", "phenomena"),
        )
        for (pages in read) check(parses(*pages.toTypedArray())) { "'${pages.joinToString(" ")}' was refused" }
    }

    test("a swift overgrowth, meteor storm or sandfall goes faster, a slow one slower, and the others keep their pace") {
        fun paceOf(word: String, phenomenon: Phenomenon, of: Phenomenon = phenomenon): Double? {
            val composition = ShippedCorpus.resolved(SEED, word, phenomenon.key).composition
            return Happenings.befallingIn(composition, SEED, Spending.NOTHING)[of]?.pace
        }
        for (phenomenon in listOf(Phenomenon.OVERGROWTH, Phenomenon.METEORS, Phenomenon.SANDFALL)) {
            val swift = paceOf("swift", phenomenon)
            val slow = paceOf("slow", phenomenon)
            check(swift != null && swift > 1.0 && swift <= 2.0) { "a swift ${phenomenon.key} goes at $swift" }
            check(slow != null && slow < 1.0 && slow >= 0.5) { "a slow ${phenomenon.key} goes at $slow" }
        }
        check(paceOf("frequent", Phenomenon.METEORS) == 1.0) { "a frequent meteor storm moved its pace" }
    }

    test("a rung still counts what can be counted in space") {
        check(parses("teeming", "sandfall", "phenomena")) { "'teeming sandfall phenomena' was refused" }
    }

    test("a frequency said of one phenomenon brings it, and is that phenomenon's alone") {
        val composition = ShippedCorpus.resolved(SEED, "frequent", "tempest").composition
        val options = composition.optionsFor(Aspect.PHENOMENA, 0)
        check(Phenomena.claimFor(options, Phenomenon.TEMPEST) != null) { "'frequent tempest' brought no tempest" }
        check(Phenomena.recurrenceOf(options, Phenomenon.TEMPEST, SEED).often > 1.0) { "the tempest came no more often" }
        check(Phenomena.recurrenceOf(options, Phenomenon.METEORS, SEED) == Recurrence.ORDINARY) { "the meteors moved too" }
    }

    test("a modifier is said of the members named after it, wherever the clause closes") {
        val one = ShippedCorpus.resolved(SEED, "frequent", "tempest", "phenomena").composition.optionsFor(Aspect.PHENOMENA, 0)
        check(Phenomena.recurrenceOf(one, Phenomenon.TEMPEST, SEED).often > 1.0) { "'frequent tempest phenomena' left the tempest" }
        check(Phenomena.recurrenceOf(one, Phenomenon.METEORS, SEED) == Recurrence.ORDINARY) {
            "'frequent tempest phenomena' reached every phenomenon"
        }
        val two = ShippedCorpus.resolved(SEED, "frequent", "tempest", "strong", "meteors", "phenomena").composition
            .optionsFor(Aspect.PHENOMENA, 0)
        check(Phenomena.recurrenceOf(two, Phenomenon.METEORS, SEED) == Recurrence.ORDINARY) { "the meteors were made frequent" }
        check(Phenomena.strengthOf(two, Phenomenon.TEMPEST, SEED) == 0.0) { "the tempest was made strong" }
        check(Phenomena.strengthOf(two, Phenomenon.METEORS, SEED) > 0.0) { "the meteors were not made strong" }
        check(Phenomena.claimFor(two, Phenomenon.METEORS) != null) { "the meteors were not brought" }
    }

    test("constant is uninterrupted wherever the phenomenon is a share of the time") {
        val constant = Recurrence.of(1.0)
        check(Fog.shareOfTheTime(constant, often = 0.0) == 1.0) { "a constant fog lifts" }
        check(Blizzard.shareOfTheTime(constant, often = 0.0) == 1.0) { "a constant blizzard lifts" }
        check(Deluge.risingOf(constant, Spending.NOTHING).rainShare == 1.0) { "a constant deluge lets up" }
    }

    test("an ordinary blizzard storms more of the time than vanilla's weather rains") {
        val share = Blizzard.shareOfTheTime(Recurrence.ORDINARY, 0.0)
        check(share > ORDINARY_SHARE) { "an ordinary blizzard asks $share, which cuts vanilla's rain short" }
    }

    test("seldom is less often than ordinary, even where ordinary was the floor") {
        val seldom = Recurrence.of(-0.6)
        check(Blizzard.shareOfTheTime(seldom, 0.0) < Blizzard.shareOfTheTime(Recurrence.ORDINARY, 0.0)) {
            "an infrequent blizzard comes as often as an ordinary one"
        }
        check(Fog.shareOfTheTime(seldom, 0.0) < Fog.shareOfTheTime(Recurrence.ORDINARY, 0.0)) {
            "an infrequent fog lies as often as an ordinary one"
        }
    }

    test("how hard a phenomenon is, is its strength, and strong and weak say it of that one alone") {
        for ((word, harder) in listOf("strong" to true, "weak" to false)) {
            val options = ShippedCorpus.resolved(SEED, word, "tempest").composition.optionsFor(Aspect.PHENOMENA, 0)
            val tempest = Phenomena.strengthOf(options, Phenomenon.TEMPEST, SEED)
            check(if (harder) tempest > 0.0 else tempest < 0.0) { "'$word tempest' wrote a strength of $tempest" }
            check(Phenomena.strengthOf(options, Phenomenon.FOG, SEED) == 0.0) { "'$word tempest' reached the fog" }
        }
    }

    test("a weak phenomenon is gentler than one that bought nothing, and never past its floors") {
        val weak = TempestDials.of(Spending.NOTHING, written = -1.0)
        check(weak.blast < TempestDials.NONE.blast) { "a weak tempest blasts as hard as an ordinary one" }
        check(Fog.thicknessAt(FogDials.of(Spending.NOTHING, written = -1.0).thickness) < Fog.thicknessAt(0.0)) {
            "a weak fog closes in as close as an ordinary one"
        }
        check(Blizzard.hardnessAt(BlizzardDials.of(Spending.NOTHING, written = -1.0).visibility) > 0.0) {
            "a weak blizzard's whiteout went to nothing"
        }
        val strong = SandfallDials.of(Spending.NOTHING, Befalling.ORDINARY.copy(strength = 1.0))
        check(strong.scour in 0.0..1.0 && strong.scour > 0.0) { "a strong sandfall's scour went to ${strong.scour}" }
        check(strong.size == 0.0 && strong.depth == 0.0) { "a strong sandfall grew ${strong.size} wide and ${strong.depth} deep" }
        val colossal = SandfallDials.of(Spending.NOTHING, Befalling.ORDINARY.copy(size = 1.0))
        check(colossal.size == 1.0 && colossal.scour == 0.0) { "a colossal sandfall came out ${colossal.size} wide, scouring ${colossal.scour}" }
        val swift = SandfallDials.of(Spending.NOTHING, Befalling.ORDINARY.copy(writtenPace = 1.0))
        check(swift.depth > 0.0 && swift.size == 0.0) { "a swift sandfall buried ${swift.depth} and grew ${swift.size}" }
    }

    test("a size said of meteors is the size of a storm's bodies and of the strays") {
        val written = listOf("minuscule", "small", null, "large", "colossal").map { word ->
            val options = ShippedCorpus.resolved(SEED, *listOfNotNull(word, "meteors").toTypedArray()).composition.optionsFor(Aspect.PHENOMENA, 0)
            Phenomena.sizeOf(options, Phenomenon.METEORS, SEED)
        }
        check(written == listOf(-1.0, -0.5, 0.0, 0.5, 1.0)) { "the sizes wrote $written" }
        val storms = written.map(Meteors::stormSize)
        check(storms == storms.sorted() && storms[2] == MeteorStorm.A_STORMS_SIZE && storms.last() == 3.0f) { "storms' bodies came out $storms" }
        val strays = written.map(Meteors::straySizes)
        check(strays.map { it.endInclusive }.zipWithNext().all { (smaller, larger) -> smaller < larger }) { "strays came out $strays" }
        val unsaid = strays[2]
        check(strays.last().endInclusive == 2 * unsaid.endInclusive) { "a colossal stray is at most ${strays.last().endInclusive}" }
    }

    test("an Age written while a rung meant how often comes as often as it did") {
        val happens = Options(mapOf(Phenomena.HAPPENS.name to listOf("tempest[amount=4]", "sandfall[amount=4]")))
        val composition = AgeComposition(
            terrains = listOf(Terrain.HILLS),
            options = AspectOptions().with(Aspect.PHENOMENA, listOf(happens)),
        )
        val old = AgeRecipe(
            AgeWorld.Composed(composition),
            seed = SEED,
            generatorVersion = FormerRungs.LAST_GENERATOR_BEFORE_THE_SPLIT,
        )
        val saved = AgeRecipe.CODEC.encodeStart(JsonOps.INSTANCE, old).getOrThrow()
        val read = AgeRecipe.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow().composition ?: error("no composition")
        val befalling = Happenings.befallingIn(read, SEED, Spending.NOTHING)
        val tempest = befalling[Phenomenon.TEMPEST] ?: error("the tempest was lost")
        check(tempest.amount == 1.0) { "the tempest kept a rung it can no longer have: $tempest" }
        check(abs(tempest.recurrence.often - 4.0) < CLOSE_ENOUGH) { "a teeming tempest now comes ${tempest.recurrence.often}× as often" }
        check(befalling[Phenomenon.SANDFALL]?.amount == 4.0) { "the sandfall lost its rung, which still counts columns" }
    }
})

private const val SEED = 4242L
private const val CLOSE_ENOUGH = 0.01
