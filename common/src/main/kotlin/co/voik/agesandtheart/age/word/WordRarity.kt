package co.voik.agesandtheart.age.word

import co.voik.agesandtheart.age.words.Word
import net.minecraft.world.item.Rarity
import co.voik.agesandtheart.datapack.ResourceParsing
import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.util.ExtraCodecs
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import java.util.Optional

/** Which words a page is drawn from: the ones a pack wrote, or the ones read off the game's content, which are filler. */
enum class WordPool(private val key: String) : StringRepresentable {
    OURS("ours"),
    GENERATED("generated"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<WordPool> = StringRepresentable.fromEnum(WordPool::values)
    }
}

/**
 * One rarity of word, which is one `art/rarity/<name>.json`.
 *
 * The file names the words rather than words declaring their own rarity, so how hard a word is to *find*
 * stays separate from what it *does*.
 */
data class RarityBucket(
    /** The file's name. */
    val name: String,
    /** This bucket's share of the generated words' pages, against its siblings', however many words it holds. */
    val weight: Double,
    /** Words listed here, by name or — for a derived word — by full id. */
    val words: Set<String>,
    /** Whether every word no bucket lists lands here. Exactly one bucket should say yes. */
    val isDefault: Boolean,
    /** The vanilla rarity a page of this bucket carries, which is what colours its name. */
    val itemRarity: Rarity = Rarity.COMMON,
    /** Whether a page drawn for a known finder takes a word they have not learned, while one is left. */
    val prefersTheUnknown: Boolean = false,
    /** The buckets a finder who has learned every word of this one draws from instead, or none to draw from it anyway. */
    val onceAllKnown: Set<String> = emptySet(),
    /** The inks whose words no bucket lists are found here rather than in the default. */
    val inks: Set<InkTier> = emptySet(),
    /** How often any one of our words here comes up, against one in another bucket. */
    val odds: Double = 1.0,
    /** What colours the page of one of our words here, where it is not [itemRarity]. */
    val ourItemRarity: Rarity = itemRarity,
) {
    /** This bucket with [later] laid over it — a higher-priority pack retuning it. */
    fun mergedWith(later: RarityBucket): RarityBucket = RarityBucket(
        name = name,
        weight = later.weight,
        words = words + later.words,
        isDefault = later.isDefault,
        itemRarity = later.itemRarity,
        prefersTheUnknown = later.prefersTheUnknown,
        onceAllKnown = later.onceAllKnown,
        inks = inks + later.inks,
        odds = later.odds,
        ourItemRarity = later.ourItemRarity,
    )

    fun lists(word: Word): Boolean = word.name in words || word.id.toString() in words

    companion object {
        fun codec(name: String): Codec<RarityBucket> = RecordCodecBuilder.create { instance ->
            instance.group(
                Codec.DOUBLE.fieldOf("weight").forGetter(RarityBucket::weight),
                Codec.STRING.listOf().optionalFieldOf("words", emptyList())
                    .forGetter { it.words.toList() },
                Codec.BOOL.optionalFieldOf("default", false).forGetter(RarityBucket::isDefault),
                Rarity.CODEC.optionalFieldOf("item_rarity", Rarity.COMMON).forGetter(RarityBucket::itemRarity),
                Codec.BOOL.optionalFieldOf("prefers_the_unknown", false).forGetter(RarityBucket::prefersTheUnknown),
                Codec.STRING.listOf().optionalFieldOf("once_all_known", emptyList()).forGetter { it.onceAllKnown.toList() },
                ExtraCodecs.compactListCodec(InkTier.CODEC).optionalFieldOf("ink", emptyList()).forGetter { it.inks.toList() },
                Codec.DOUBLE.optionalFieldOf("odds", 1.0).forGetter(RarityBucket::odds),
                Rarity.CODEC.optionalFieldOf("our_item_rarity").forGetter { Optional.of(it.ourItemRarity) },
            ).apply(instance) { weight, words, isDefault, itemRarity, prefersTheUnknown, onceAllKnown, inks, odds, ourItemRarity ->
                RarityBucket(
                    name, weight, words.toSet(), isDefault, itemRarity, prefersTheUnknown, onceAllKnown.toSet(), inks.toSet(),
                    odds, ourItemRarity.orElse(itemRarity),
                )
            }
        }
    }
}

/**
 * How likely each word is to turn up on a found page: a [pool][WordPool] first, then a bucket, then a word within it
 * uniformly. A bucket of generated words is rolled by its weight, and one of ours by its [odds][RarityBucket.odds] for
 * each word it can offer, so that listing more words in it makes none of them rarer. Every word is in exactly one bucket — the one listing it, else the one taking the ink it demands,
 * else the default. The ink is what places a modded ore, which nobody here could list.
 *
 * A different axis from [Word.price]: price is what a word costs to write, rarity is how hard it is to come by.
 * A word may be evocative and rare, or exact and common.
 */
data class WordRarity(
    val buckets: List<RarityBucket>,
    /** Authored words kept off found pages, by name — see [CannotAppearInLoot]. */
    val keptOutOfLoot: Set<String> = emptySet(),
) {
    private val default: RarityBucket? get() = buckets.firstOrNull { it.isDefault }

    /** Which bucket [word], demanding [ink], belongs to. [Vocabulary.bucketOf] knows the ink. */
    fun bucketOf(word: Word, ink: InkTier = InkTier.DEFAULT): RarityBucket? =
        buckets.firstOrNull { it.lists(word) } ?: buckets.firstOrNull { ink in it.inks } ?: default

    /**
     * A word for a fresh page, or null if no bucket can offer one.
     *
     * [from] names the pool, and with none named ours is tried [most of the time][OURS_SHARE] and the other where
     * the first has nothing to give. [only]
     * narrows the roll to the buckets named, which is how a loot table asks for rare pages. [keep] is
     * asked only of the bucket rolled, and a bucket it empties is dropped and the roll made again.
     *
     * [isNew] says which words the finder has not learned, where there is a finder. A bucket that
     * [prefers the unknown][RarityBucket.prefersTheUnknown] draws among those while any are left, and among
     * all of its words once none are; the bucket's own share of pages is unchanged.
     */
    fun draw(
        vocabulary: Vocabulary,
        random: RandomSource,
        only: Set<String>? = null,
        isNew: ((Word) -> Boolean)? = null,
        from: WordPool? = null,
        keep: (Word) -> Boolean = { true },
    ): Word? {
        if (from == null) {
            val pools = if (random.nextDouble() < OURS_SHARE) WordPool.entries else WordPool.entries.reversed()
            return pools.firstNotNullOfOrNull { draw(vocabulary, random, only, isNew, it, keep) }
        }
        val offered = buckets.filter { only == null || it.name in only }.toMutableList()
        val inPool = offered.associateWith { bucket ->
            val words = wordsIn(bucket, from, vocabulary)
            if (from == WordPool.OURS) words.filter(keep) else words
        }
        fun shareOf(bucket: RarityBucket) = when (from) {
            WordPool.OURS -> bucket.odds * inPool.getValue(bucket).size
            WordPool.GENERATED -> bucket.weight
        }
        while (true) {
            val bucket = pick(offered, random, ::shareOf) ?: return null
            val words = inPool.getValue(bucket)
            val prefersUnlearned = bucket.prefersTheUnknown && isNew != null
            val unlearned = if (prefersUnlearned) uniformlyAmong(words, random) { keep(it) && isNew(it) } else null
            // A finder who knows every word here is given one from the buckets this one hands on to.
            val handedOn = bucket.onceAllKnown - bucket.name
            if (prefersUnlearned && unlearned == null && handedOn.isNotEmpty()) {
                draw(vocabulary, random, handedOn, isNew, from, keep)?.let { return it }
            }
            val drawn = unlearned ?: uniformlyAmong(words, random, keep)
            if (drawn != null) return drawn
            offered -= bucket
        }
    }

    /**
     * One of [words] that [accepts], uniformly among those it accepts — tried at random first, since nearly every
     * word is accepted and filtering a thousand of them for each page was most of what a draw cost; filtered
     * only once a few tries have missed, which also answers null where none is accepted.
     */
    private fun uniformlyAmong(words: List<Word>, random: RandomSource, accepts: (Word) -> Boolean): Word? {
        if (words.isEmpty()) return null
        repeat(TRIES_BEFORE_FILTERING) {
            val tried = words[random.nextInt(words.size)]
            if (accepts(tried)) return tried
        }
        val accepted = words.filter(accepts)
        return if (accepted.isEmpty()) null else accepted[random.nextInt(accepted.size)]
    }

    /** The words of [bucket] that are in [pool]. */
    private fun wordsIn(bucket: RarityBucket, pool: WordPool, vocabulary: Vocabulary): List<Word> =
        if (vocabulary.rarity === this) vocabulary.wordsByBucket[pool to bucket].orEmpty()
        else vocabulary.allWords.filter { vocabulary.poolOf(it) == pool && bucketOf(it, vocabulary.inkFor(it)) == bucket }

    private fun <T> pick(from: List<T>, random: RandomSource, weight: (T) -> Double): T? {
        val total = from.sumOf(weight)
        if (total <= 0.0) return null
        var roll = random.nextDouble() * total
        for (candidate in from) {
            roll -= weight(candidate)
            if (roll <= 0.0) return candidate
        }
        return from.lastOrNull()
    }

    companion object {
        /** How many words a draw tries at random before filtering its bucket for one it may take. */
        private const val TRIES_BEFORE_FILTERING = 16

        /** How often a draw naming no pool is of our words. */
        private const val OURS_SHARE = 0.75

        /** Where a pack puts rarity buckets, one file per rarity. */
        const val RARITY_DIRECTORY = "art/rarity"

        /** The authored words no found page may carry, which a tag cannot hold since they name nothing. */
        const val KEPT_OUT_OF_LOOT_FILE = "art/cannot_appear_in_loot.json"

        /** A loot function's `rarity`: one bucket's name, or a list of them. */
        val BUCKET_NAMES_CODEC: Codec<Set<String>> =
            ExtraCodecs.compactListCodec(Codec.STRING).xmap({ it.toSet() }, { it.toList() })

        private val KEPT_OUT_CODEC: Codec<List<String>> = RecordCodecBuilder.create { instance ->
            instance.group(Codec.STRING.listOf().fieldOf("words").forGetter { it }).apply(instance) { it }
        }

        /** The buckets in [resources], stacked so a pack may retune a weight without reprinting the file. */
        fun load(resources: ResourceManager, problems: MutableList<String>): WordRarity {
            val merged = mutableMapOf<String, RarityBucket>()
            val stacks = resources.listResourceStacks(RARITY_DIRECTORY, ResourceParsing::isJson)
            for ((file, layers) in stacks.entries.sortedBy { it.key.toString() }) {
                val name = ResourceParsing.nameUnder(file, RARITY_DIRECTORY)
                for (layer in layers) {
                    val bucket = ResourceParsing.parse(layer, file, RarityBucket.codec(name), problems)
                        ?: continue
                    val standing = merged[name]
                    merged[name] = standing?.mergedWith(bucket) ?: bucket
                }
            }
            val buckets = merged.values.sortedByDescending { it.weight }
            val defaults = buckets.count { it.isDefault }
            if (defaults != 1) {
                problems += "$defaults rarity buckets say `default`, and exactly one should: it is where every " +
                    "word no bucket lists is found"
            }
            val inksTakenTwice = InkTier.entries.filter { ink -> buckets.count { ink in it.inks } > 1 }
            if (inksTakenTwice.isNotEmpty()) {
                problems += "more than one rarity bucket takes the unlisted words of ${inksTakenTwice.joinToString(" ") { it.key }} ink"
            }
            return WordRarity(buckets, keptOutOfLoot(resources, problems))
        }

        /** Every pack's list, together — a pack may keep its own words out but not let ours back in. */
        private fun keptOutOfLoot(resources: ResourceManager, problems: MutableList<String>): Set<String> {
            val files = resources.listResourceStacks("art") { it.path == KEPT_OUT_OF_LOOT_FILE }
            return files.flatMap { (file, layers) ->
                layers.flatMap { layer -> ResourceParsing.parse(layer, file, KEPT_OUT_CODEC, problems).orEmpty() }
            }.toSet()
        }
    }
}
