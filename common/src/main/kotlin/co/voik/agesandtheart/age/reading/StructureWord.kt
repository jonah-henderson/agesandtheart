package co.voik.agesandtheart.age.reading

import co.voik.agesandtheart.age.LinkAnchor
import co.voik.agesandtheart.age.aspect.Aspect
import co.voik.agesandtheart.age.aspect.Polarity
import co.voik.agesandtheart.age.aspect.Terrain
import co.voik.agesandtheart.age.resolution.Effect
import co.voik.agesandtheart.age.words.CoreConcepts
import co.voik.agesandtheart.age.words.Offer
import co.voik.agesandtheart.age.words.Sense
import co.voik.agesandtheart.age.words.Value
import co.voik.agesandtheart.location
import net.minecraft.resources.Identifier

/**
 * The escape hatch: a word whose sense runs as code, because what it does reaches past the word after it — joining,
 * turning round, siting. Each arranges the row at its own page, and says how many pages after it it bound.
 */
sealed interface StructureWord {
    val id: Identifier

    fun arrange(at: Int, row: Arranging): Int

    /** The Age: a term of its own, which hands each meaning reaching it to every part that takes it. */
    data object Age : StructureWord {
        override val id = "age".location()

        override fun arrange(at: Int, row: Arranging): Int {
            row.addAge(at)
            return 0
        }
    }

    /**
     * Joins like with like — two describing words, or two things — into one term: `red and blue`, `trees and villages`.
     * A describing word is joined to the first after it offering what it does, those between going with it:
     * `pyramidal and colossal eroded` joins the two landforms, the second colossal.
     */
    data object And : StructureWord {
        override val id = "and".location()

        override fun arrange(at: Int, row: Arranging): Int {
            val left = row.lastTerm()
            val leftSense = left?.takeUnless { it.isAge }?.let { row.senseAt(it.pages.last()) }
            val right = leftSense?.takeUnless { it.endsAPhrase }?.let { describing -> likeItAfter(at, describing, row) } ?: (at + 1)
            val rightSense = row.senseAt(right)?.takeIf { row.isPlainWord(right) }
            if (left == null || leftSense == null || rightSense == null || leftSense.endsAPhrase != rightSense.endsAPhrase) {
                row.dangles(at)
                return 0
            }
            row.replaceLast(left.copy(pages = left.pages + (at + 1..right)))
            row.binds(at)
            return right - at
        }

        /** The first page after [at], over describing words only, offering a concept [left] offers, or null where none does. */
        private fun likeItAfter(at: Int, left: Sense, row: Arranging): Int? {
            val concepts = left.offers.filterNot(Offer::isAReading).map(Offer::concept).toSet()
            fun isDescribing(page: Int) = row.isPlainWord(page) && row.senseAt(page)?.endsAPhrase == false
            fun offersTheSame(page: Int) = row.senseAt(page)?.offers.orEmpty().any { it.concept in concepts }
            return generateSequence(at + 1) { it + 1 }.takeWhile(::isDescribing).firstOrNull(::offersTheSame)
        }
    }

    /** Turns its words round: `herds of warden` is `warden herds`, `pyramids of gold_block` is `gold_block pyramids`. */
    data object Of : StructureWord {
        override val id = "of".location()

        override fun arrange(at: Int, row: Arranging): Int {
            val before = row.lastTerm()
            val after = at + 1
            val beforeIsOneThing = before != null && !before.isAge && before.pages.size == 1 &&
                row.senseAt(before.pages.single())?.endsAPhrase == true
            if (before == null || !beforeIsOneThing || !row.isPlainWord(after)) {
                row.dangles(at)
                return 0
            }
            row.replaceLast(Term(listOf(after)))
            row.terms += before.copy(saidOfWhatFollows = true)
            row.binds(at)
            return 1
        }
    }

    /**
     * Sites the thing before it in the biome after it, `beautiful plants in jungle`, or in every place: `trees in all
     * biomes`.
     */
    data object In : StructureWord {
        override val id = "in".location()

        override fun arrange(at: Int, row: Arranging): Int {
            val thing = row.lastThing()
            val placeAt = if (row.structureAt(at + 1) == All) at + 2 else at + 1
            val biome = row.biomeNamedAt(placeAt)
            val isEveryBiome = row.isThePageOf(Aspect.BIOMES, placeAt)
            if (thing == null || (biome == null && !isEveryBiome)) {
                row.dangles(at)
                return 0
            }
            row.putLast(thing, biome)
            row.binds(*(at..placeAt).toList().toIntArray())
            return placeAt - at
        }
    }

    /** Widens the thing before it to every place: `cats everywhere`. */
    data object Everywhere : StructureWord {
        override val id = "everywhere".location()

        override fun arrange(at: Int, row: Arranging): Int {
            val thing = row.lastThing()
            if (thing == null) {
                row.dangles(at)
                return 0
            }
            row.putLast(thing, sitedIn = null)
            row.binds(at)
            return 0
        }
    }

    /**
     * Where a link into the Age arrives, read with the `in` or `near` and the place after it: `arrival in jungle`,
     * `arrival near villages`. A landform is a place by its describing word, its part's page after it or not: `arrival
     * in cratered landmass`.
     */
    data object Arriving : StructureWord {
        override val id = "arrival".location()

        override fun arrange(at: Int, row: Arranging): Int {
            val placeAt = at + 2
            val preposition = row.structureAt(at + 1)
            val place = row.senseAt(placeAt)?.takeIf { row.isPlainWord(placeAt) }
            val named = place?.let { thingNamedBy(it) ?: landformNamedBy(it) }
            if ((preposition != In && preposition != Near) || named == null) {
                row.dangles(at)
                return 0
            }
            row.arrival = Arrival(placeAt, named.copy(isNear = preposition == Near))
            val isALandformOfTheLand = named.aspect == Aspect.TERRAIN && !place.endsAPhrase && row.isThePageOf(Aspect.TERRAIN, placeAt + 1)
            val last = if (isALandformOfTheLand) placeAt + 1 else placeAt
            row.binds(*(at..last).toList().toIntArray())
            return last - at
        }

        private fun thingNamedBy(sense: Sense): LinkAnchor? {
            val part = sense.speaksFor ?: return null
            val members = sense.means.filterIsInstance<Effect.Chooses>().filter { it.aspect == part }.map { it.member }.toSet()
            return LinkAnchor(part, members)
        }

        private fun landformNamedBy(sense: Sense): LinkAnchor? {
            val offered = sense.offers.filter { it.concept == CoreConcepts.MEMBER }.mapNotNull { (it.value as? Value.Text)?.text }
            val landforms = offered.filter { named -> Terrain.entries.any { it.key == named } }.toSet()
            return if (landforms.isEmpty()) null else LinkAnchor(Aspect.TERRAIN, landforms)
        }
    }

    /** Beside the place after it, read by the `arrival` before it: `arrival near villages`. Alone it says nothing. */
    data object Near : StructureWord {
        override val id = "near".location()

        override fun arrange(at: Int, row: Arranging): Int {
            row.dangles(at)
            return 0
        }
    }

    /** The thing after it and nothing else of its kind: `only villages`. */
    data object Only : StructureWord {
        override val id = "only".location()

        override fun arrange(at: Int, row: Arranging): Int {
            row.awaitThing(at, Polarity.ONLY)
            return 0
        }
    }

    /** Anything of its kind but the thing after it — `no villages` — or, before a block, a ban: `no snow`. */
    data object No : StructureWord {
        override val id = "no".location()

        override fun arrange(at: Int, row: Arranging): Int {
            row.awaitThing(at, Polarity.EXCEPT)
            return 0
        }
    }

    /**
     * Every kind of the thing after it, wherever that thing is said to be: `all monsters in desert` is each monster in
     * the desert, and `all monsters` each of them in every place. One biome is a kind of itself, so an Age that is `all
     * desert` is [Only] desert. Before a block it is the block's instead, where what the block is said of can be all of it:
     * `all stone age`, `all stone villages`.
     */
    data object All : StructureWord {
        override val id = "all".location()

        override fun arrange(at: Int, row: Arranging): Int {
            row.awaitEveryKind(at)
            return 0
        }
    }
}

/** Every structure word there is, by the name a word file's `behaviour` gives. */
object StructureWords {
    val ALL: List<StructureWord> = listOf(
        StructureWord.Age, StructureWord.And, StructureWord.Of, StructureWord.In, StructureWord.Everywhere,
        StructureWord.Arriving, StructureWord.Near, StructureWord.Only, StructureWord.No, StructureWord.All,
    )

    val IDS: Set<Identifier> = ALL.map(StructureWord::id).toSet()

    fun named(id: Identifier): StructureWord? = ALL.firstOrNull { it.id == id }
}
