package co.voik.agesandtheart.age.words

import co.voik.agesandtheart.age.aspect.Bars
import com.mojang.datafixers.util.Either
import com.mojang.serialization.Codec
import com.mojang.serialization.DataResult
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.resources.Identifier
import java.util.Optional

/**
 * One concept a sense takes from the offers reaching it, which of its values, and what it makes of them.
 *
 * ```json
 * { "concept": "colour", "becomes": [ { "sets": "colour" } ] }
 * { "concept": "member", "only": { "woody": ">0.3" }, "becomes": [ { "chooses": "features" } ] }
 * { "concept": "block", "only": [ "#agesandtheart:whole_blocks" ], "becomes": [ { "made_of": "$" } ] }
 * { "concept": "direction", "folds": true }
 * { "concept": "strength", "becomes": [ … ], "chance_from_whole_age": 0, "can_resolve_dangling_offers": false }
 * { "concept": "block", "becomes": [ { "sets": "foliage" } ], "tags_only_when_offered_for_it": true }
 * { "concept": "block", "becomes": [ { "sets": "stone" } ], "chance_named_from_whole_age": 0.05 }
 * { "concept": "colour", "becomes": [ { "sets": "colour" } ], "picks_out": "$" }
 * { "concept": "size", "becomes": [ { "sets": "size" } ], "picks_out": { "0.5..0.5": "large" } }
 * { "concept": "bounty", "becomes": [ { "abundance": 1.0 } ], "reaches_held_back": true }
 * ```
 */
data class Acceptance(
    val concept: Identifier,
    val only: ValueFilter = ValueFilter.Anything,
    val outcome: Outcome,
    /**
     * How willing this part is to take the concept from what `age` hands out, the offer's own chance from the whole Age
     * multiplied by it: none where a word said of the whole Age would surprise, or give too much — `weak age` never
     * lightens gravity. An offer made for this part by name comes on its own chance alone.
     */
    val chanceFromWholeAge: Double = Offer.CERTAIN,
    /**
     * [chanceFromWholeAge] for a value named outright, where it is another: `gold_block age` seldom has ground of gold,
     * where the `#red` blocks `red age` offers come as often as red says.
     */
    val chanceNamedFromWholeAge: Double = chanceFromWholeAge,
    /** Whether a dangling page may be drawn onto this. */
    val canResolveDanglingOffers: Boolean = true,
    /**
     * Whether it takes a `#tag` only from an offer made for its part, and a value named outright from anyone: leaves
     * are `diamond_block` said of trees or `frozen`'s blocks for the features, never the blocks `red` offers the ground.
     */
    val tagsOnlyWhenOfferedForIt: Boolean = false,
    /** Which of its members the value picks out where the thing is struck or kept, or null where it picks out none. */
    val picksOut: PickedOut? = null,
    /**
     * Whether a group taking this is every member it describes, those kept from broad words among them: `rich ores` are
     * the diamonds too, where `plentiful ores` leaves them as they were.
     */
    val reachesHeldBack: Boolean = false,
) {
    companion object {
        val CODEC: Codec<Acceptance> = AcceptanceSpelling.CODEC.flatXmap(AcceptanceSpelling::read) { DataResult.success(AcceptanceSpelling.of(it)) }
    }
}

/**
 * Which members a value said of a struck or kept thing picks out, by the tag they carry: `no red trees` strikes the trees
 * tagged `red`, where `red trees` turns every tree's leaves red.
 */
sealed interface PickedOut {
    /** The tag [value] picks out, or null where it picks out none. */
    fun tagFor(value: Value): String?

    /** The members carrying a tag of the value's own name: a colour's. */
    data object ByItsName : PickedOut {
        override fun tagFor(value: Value): String? = (value as? Value.Text)?.text
    }

    /** The members carrying the tag [tags] gives the value, and none for a value it does not hold. */
    data class ByTag(val tags: Map<String, String>) : PickedOut {
        override fun tagFor(value: Value): String? = (value as? Value.Text)?.let { tags[it.text] }
    }

    companion object {
        val CODEC: Codec<PickedOut> = Codec.either(Codec.STRING, Codec.unboundedMap(Codec.STRING, Codec.STRING)).flatXmap(
            { spelled -> spelled.map(::named, { DataResult.success(ByTag(it)) }) },
            { pickedOut -> DataResult.success(if (pickedOut is ByTag) Either.right(pickedOut.tags) else Either.left(EffectTemplate.THE_VALUE)) },
        )

        private fun named(spelled: String): DataResult<PickedOut> =
            if (spelled == EffectTemplate.THE_VALUE) DataResult.success(ByItsName)
            else DataResult.error { "'$spelled' picks out nothing: write '${EffectTemplate.THE_VALUE}' for the value's own name, or a tag for each value" }
    }
}

/** Which values of a concept an acceptance takes. */
sealed interface ValueFilter {
    data object Anything : ValueFilter

    /** These keys, or members of these `#tags`, and no others: whole blocks for a structure. */
    data class OneOf(val keys: Set<String>) : ValueFilter

    /** Members whose tags clear these bars: what a group holds, `trees` everything woody. */
    data class Clearing(val bars: Map<String, Double>) : ValueFilter
}

/** What an acceptance makes of what it takes. */
sealed interface Outcome {
    /** Effects, said of the accepting sense's part. */
    data class Becomes(val effects: List<EffectTemplate>) : Outcome

    /** Carried inside the sense's own offer, for whatever takes that to use: `north` in `north rising sun`. */
    data object Folds : Outcome

    /** Offered on under another concept: a pace said beside turning colours is the colours' pace. */
    data class Renames(val concept: Identifier) : Outcome

    /** Offered on with its value scaled. */
    data class Scales(val factor: Double) : Outcome

    /** Taken, and nothing made of it. */
    data object Drops : Outcome
}

/** An acceptance as a file holds it: the concept, any filter, and exactly one outcome. */
private data class AcceptanceSpelling(
    val concept: Identifier,
    val only: Either<List<String>, Map<String, Double>>?,
    val becomes: List<EffectTemplate>?,
    val folds: Boolean,
    val renames: Identifier?,
    val scales: Double?,
    val drops: Boolean,
    val chanceFromWholeAge: Double,
    val chanceNamedFromWholeAge: Double?,
    val canResolveDanglingOffers: Boolean,
    val tagsOnlyWhenOfferedForIt: Boolean,
    val picksOut: PickedOut?,
    val reachesHeldBack: Boolean,
) {
    fun read(): DataResult<Acceptance> {
        val outcomes = listOfNotNull(
            becomes?.let { Outcome.Becomes(it) },
            Outcome.Folds.takeIf { folds },
            renames?.let { Outcome.Renames(it) },
            scales?.let { Outcome.Scales(it) },
            Outcome.Drops.takeIf { drops },
        )
        val outcome = outcomes.singleOrNull()
            ?: return DataResult.error { "an acceptance of ${PackNames.spell(concept)} names ${outcomes.size} outcomes, where it takes exactly one" }
        val filter = only?.map({ ValueFilter.OneOf(it.toSet()) }, { ValueFilter.Clearing(it) }) ?: ValueFilter.Anything
        return DataResult.success(
            Acceptance(
                concept, filter, outcome, chanceFromWholeAge, chanceNamedFromWholeAge ?: chanceFromWholeAge,
                canResolveDanglingOffers, tagsOnlyWhenOfferedForIt, picksOut, reachesHeldBack,
            ),
        )
    }

    companion object {
        fun of(acceptance: Acceptance): AcceptanceSpelling {
            val only = when (val filter = acceptance.only) {
                ValueFilter.Anything -> null
                is ValueFilter.OneOf -> Either.left(filter.keys.toList())
                is ValueFilter.Clearing -> Either.right(filter.bars)
            }
            val outcome = acceptance.outcome
            return AcceptanceSpelling(
                concept = acceptance.concept,
                only = only,
                becomes = (outcome as? Outcome.Becomes)?.effects,
                folds = outcome == Outcome.Folds,
                renames = (outcome as? Outcome.Renames)?.concept,
                scales = (outcome as? Outcome.Scales)?.factor,
                drops = outcome == Outcome.Drops,
                chanceFromWholeAge = acceptance.chanceFromWholeAge,
                chanceNamedFromWholeAge = acceptance.chanceNamedFromWholeAge.takeIf { it != acceptance.chanceFromWholeAge },
                canResolveDanglingOffers = acceptance.canResolveDanglingOffers,
                tagsOnlyWhenOfferedForIt = acceptance.tagsOnlyWhenOfferedForIt,
                picksOut = acceptance.picksOut,
                reachesHeldBack = acceptance.reachesHeldBack,
            )
        }

        private val FILTER: Codec<Either<List<String>, Map<String, Double>>> =
            Codec.either(Codec.STRING.listOf(), Codec.unboundedMap(Codec.STRING, Bars.CODEC))

        val CODEC: Codec<AcceptanceSpelling> = RecordCodecBuilder.create { instance ->
            instance.group(
                PackNames.CODEC.fieldOf("concept").forGetter(AcceptanceSpelling::concept),
                FILTER.optionalFieldOf("only").forGetter { Optional.ofNullable(it.only) },
                EffectTemplate.LIST_CODEC.optionalFieldOf("becomes").forGetter { Optional.ofNullable(it.becomes) },
                Codec.BOOL.optionalFieldOf("folds", false).forGetter(AcceptanceSpelling::folds),
                PackNames.CODEC.optionalFieldOf("renames").forGetter { Optional.ofNullable(it.renames) },
                Codec.DOUBLE.optionalFieldOf("scales").forGetter { Optional.ofNullable(it.scales) },
                Codec.BOOL.optionalFieldOf("drops", false).forGetter(AcceptanceSpelling::drops),
                Codec.doubleRange(0.0, Offer.CERTAIN).optionalFieldOf("chance_from_whole_age", Offer.CERTAIN).forGetter(AcceptanceSpelling::chanceFromWholeAge),
                Codec.doubleRange(0.0, Offer.CERTAIN).optionalFieldOf("chance_named_from_whole_age").forGetter { Optional.ofNullable(it.chanceNamedFromWholeAge) },
                Codec.BOOL.optionalFieldOf("can_resolve_dangling_offers", true).forGetter(AcceptanceSpelling::canResolveDanglingOffers),
                Codec.BOOL.optionalFieldOf("tags_only_when_offered_for_it", false).forGetter(AcceptanceSpelling::tagsOnlyWhenOfferedForIt),
                PickedOut.CODEC.optionalFieldOf("picks_out").forGetter { Optional.ofNullable(it.picksOut) },
                Codec.BOOL.optionalFieldOf("reaches_held_back", false).forGetter(AcceptanceSpelling::reachesHeldBack),
            ).apply(instance) { concept, only, becomes, folds, renames, scales, drops, fromWholeAge, namedFromWholeAge, resolvesDangling, tagsOnlyForIt, picksOut, reachesHeldBack ->
                AcceptanceSpelling(
                    concept, only.orElse(null), becomes.orElse(null), folds, renames.orElse(null), scales.orElse(null), drops,
                    fromWholeAge, namedFromWholeAge.orElse(null), resolvesDangling, tagsOnlyForIt, picksOut.orElse(null), reachesHeldBack,
                )
            }
        }
    }
}
