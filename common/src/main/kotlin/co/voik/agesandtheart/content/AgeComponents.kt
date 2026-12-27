package co.voik.agesandtheart.content

import co.voik.agesandtheart.age.readout.ReadoutClause
import co.voik.agesandtheart.age.richness.InstabilityTerms
import co.voik.agesandtheart.book.CoverLayout
import co.voik.agesandtheart.book.LinkTarget
import co.voik.agesandtheart.desk.GrammarProgress
import co.voik.agesandtheart.desk.PageArchive
import co.voik.agesandtheart.location
import com.mojang.serialization.Codec
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.Registries
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level

/**
 * What a stack of ours carries — the data components, and the list each loader registers them from.
 *
 * **Apart from [AgeContent] because none of these holds an `Item` or a `Block`.** That object builds every
 * item and block eagerly, so anything wanting only a component type had to stand up the whole content
 * table to reach it, and could not be touched at all once the registries had frozen. Reading a page's word
 * is not a reason to construct forty items.
 *
 * Registered before the items on both loaders, which is the order a stack's own components need.
 */
object AgeComponents {
    /**
     * Data component stored on a Descriptive Book stack: the id of the Age it links to.
     * `persistent` = saved to disk; `networkSynchronized` = sent to the client.
     */
    val AGE_ID: DataComponentType<Identifier> = DataComponentType.builder<Identifier>()
        .persistent(Identifier.CODEC)
        .networkSynchronized(Identifier.STREAM_CODEC)
        .build()

    /** The word written on a page. Rolled when the page is generated, never when it is read. */
    val PAGE_WORD: DataComponentType<Identifier> = DataComponentType.builder<Identifier>()
        .persistent(Identifier.CODEC)
        .networkSynchronized(Identifier.STREAM_CODEC)
        .build()

    /**
     * The rarity buckets a page left in a structure is still to be drawn from, for whoever takes it first —
     * empty meaning all of them. Gone once the page is written.
     */
    val PAGE_DRAWN_FOR: DataComponentType<Set<String>> = DataComponentType.builder<Set<String>>()
        .persistent(Codec.STRING.listOf().xmap({ it.toSet() }, { it.toList() }))
        .networkSynchronized(ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()).map({ it.toSet() }, { it.toList() }))
        .build()

    /**
     * The stock a page or notebook is still to be drawn from — **an unwritten page, not a blank one**.
     *
     * A villager's offer is built once and bought many times, so anything a trade writes into the item is
     * written once: a page whose word was rolled when the offer was made hands out that same word for ever.
     * Carrying the *pool* instead defers the draw to the moment somebody takes the item
     * (`MerchantResultSlotMixin`), so every purchase is a different word.
     *
     * This is the one place §8's rule that a page's word is "rolled when the page is generated, never when
     * it is read" is bent, and it is bent rather than broken: a found page is still rolled where it is
     * found. What is deferred here is the roll for a page that has not been handed to anybody yet.
     */
    val STOCKED_FROM: DataComponentType<Identifier> = DataComponentType.builder<Identifier>()
        .persistent(Identifier.CODEC)
        .networkSynchronized(Identifier.STREAM_CODEC)
        .build()

    /** Where a Linking Book goes. Absent means blank — see [co.voik.agesandtheart.book.LinkingBookItem]. */
    val LINK_TARGET: DataComponentType<LinkTarget> = DataComponentType.builder<LinkTarget>()
        .persistent(LinkTarget.CODEC)
        .networkSynchronized(LinkTarget.STREAM_CODEC)
        .build()

    /**
     * The world a map was drawn in, for its tooltip — see [MapsDrawnIn]. Vanilla's map data knows it, but only on
     * the server: the client takes every map for one of the world it stands in.
     */
    val MAP_DRAWN_IN: DataComponentType<ResourceKey<Level>> = DataComponentType.builder<ResourceKey<Level>>()
        .persistent(Level.RESOURCE_KEY_CODEC)
        .networkSynchronized(ResourceKey.streamCodec(Registries.DIMENSION))
        .build()

    /**
     * The pages a notebook holds, oldest first and **uncapped**.
     *
     * Not `BUNDLE_CONTENTS`: a bundle's capacity is enforced in a private weight check, which would cap a
     * notebook at sixty-four pages — a pocket rather than a catalogue.
     *
     * **Read and written only through [NotebookItem]**, which is not a style preference: this was set as
     * vanilla's `CONTAINER` in one place and asked for here in every other, so a found notebook held its
     * pages where nothing could see them and opened empty.
     */
    val NOTEBOOK_PAGES: DataComponentType<List<ItemStack>> = DataComponentType.builder<List<ItemStack>>()
        .persistent(ItemStack.CODEC.listOf())
        .networkSynchronized(ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list()))
        .build()

    /**
     * The pages an archive holds, carried on the item when the block is broken — a shulker box's
     * bargain, because an unbounded store emptied onto the floor is a lag spike rather than a courtesy.
     */
    val ARCHIVE_PAGES: DataComponentType<PageArchive> = DataComponentType.builder<PageArchive>()
        .persistent(PageArchive.CODEC)
        .networkSynchronized(PageArchive.STREAM_CODEC)
        .build()

    /** How far an empty grammar guide is studied, carried on the item when the block is broken. */
    val GRAMMAR_STUDIED: DataComponentType<GrammarProgress> = DataComponentType.builder<GrammarProgress>()
        .persistent(GrammarProgress.CODEC)
        .networkSynchronized(GrammarProgress.STREAM_CODEC)
        .build()

    /** The sentence a Descriptive Book carries, in order — page order is word order. */
    val BOOK_WORDS: DataComponentType<List<Identifier>> = DataComponentType.builder<List<Identifier>>()
        .persistent(Identifier.CODEC.listOf())
        .networkSynchronized(Identifier.STREAM_CODEC.apply(ByteBufCodecs.list()))
        .build()

    /** What its writer called the Age. */
    val BOOK_TITLE: DataComponentType<String> = DataComponentType.builder<String>()
        .persistent(Codec.STRING)
        .networkSynchronized(ByteBufCodecs.STRING_UTF8)
        .build()

    /**
     * The seed the Age this book makes will be written at — chosen at the **desk**, not when the book is
     * first opened (see [co.voik.agesandtheart.desk.WritingSeedHolder]).
     *
     * On the book rather than only on its writer, so what the desk showed and what the Age turns out to be
     * cannot drift apart: a book changes hands, waits in a chest, and is opened by somebody else.
     *
     * Absent on a found book or one bound before this existed, and `DescriptiveBookRecipe` falls back to
     * seeding from the Age's id there — which is what every book did until now.
     */
    val BOOK_SEED: DataComponentType<Long> = DataComponentType.builder<Long>()
        .persistent(Codec.LONG)
        .networkSynchronized(ByteBufCodecs.VAR_LONG)
        .build()

    /**
     * What the book **says** — [Readout][co.voik.agesandtheart.age.readout.Readout]'s clauses, written out
     * as sentences wherever the book is read.
     *
     * Written down rather than derived, because reading a sentence takes the whole corpus and a client has
     * none; clauses rather than finished prose, because a name can only be made plural once it is in the
     * reader's own language.
     */
    val BOOK_READING: DataComponentType<List<ReadoutClause>> = DataComponentType.builder<List<ReadoutClause>>()
        .persistent(ReadoutClause.CODEC.listOf())
        .networkSynchronized(ByteBufCodecs.fromCodecWithRegistries(ReadoutClause.CODEC.listOf()))
        .build()

    /**
     * That this book was bound at a desk by a player, rather than found already written (design §7.7) —
     * what [co.voik.agesandtheart.age.AgeRecipe.authored] is set from when the Age is first made.
     *
     * **Stated rather than inferred, though it could be inferred today.** A found book happens to carry no
     * [BOOK_SEED] and a bound one always does, so the two are already distinguishable — but that is a
     * coincidence of two write paths rather than a claim either of them makes, and the moment a found book
     * gains a seed the reward economy would quietly open to the loot table. The fact worth recording is
     * *who wrote this*, so it is recorded.
     *
     * Absent on a found book, on a book bound before this existed, and on any hand-built stack — all of
     * which read as not authored, which is the safe way round.
     */
    val BOOK_AUTHORED: DataComponentType<Boolean> = DataComponentType.builder<Boolean>()
        .persistent(Codec.BOOL)
        .networkSynchronized(ByteBufCodecs.BOOL)
        .build()

    /**
     * The overworld time this book was bound — what its Age's [co.voik.agesandtheart.age.AgeRecipe.writtenAt]
     * is set from, so an Age rebuilt from the book keeps the clock it was written with.
     *
     * Absent on a found book and on one bound before this existed; [co.voik.agesandtheart.book.BookAge] stamps
     * those from their Age the first time it is opened.
     */
    val BOOK_WRITTEN_AT: DataComponentType<Long> = DataComponentType.builder<Long>()
        .persistent(Codec.LONG)
        .networkSynchronized(ByteBufCodecs.VAR_LONG)
        .build()

    /**
     * What this book's Age is charged for, settled as the book was bound — its
     * [co.voik.agesandtheart.age.AgeRecipe.terms], stamped wherever [BOOK_WRITTEN_AT] is.
     */
    val BOOK_INSTABILITY_TERMS: DataComponentType<InstabilityTerms> = DataComponentType.builder<InstabilityTerms>()
        .persistent(InstabilityTerms.CODEC)
        .networkSynchronized(InstabilityTerms.STREAM_CODEC)
        .build()

    /**
     * Which page of a notebook the pointer has scrolled to, newest first — the one a right click takes out, as a
     * bundle's selected item is. Set while the notebook is hovered and taken off when it no longer is.
     */
    val NOTEBOOK_SELECTED: DataComponentType<Int> = DataComponentType.builder<Int>()
        .persistent(Codec.INT)
        .networkSynchronized(ByteBufCodecs.VAR_INT)
        .build()

    /** How a patterned book wears its banner; absent is [CoverLayout.DEFAULT]. */
    val COVER_LAYOUT: DataComponentType<CoverLayout> = DataComponentType.builder<CoverLayout>()
        .persistent(CoverLayout.CODEC)
        .networkSynchronized(CoverLayout.STREAM_CODEC)
        .build()

    /** The colour of the name on a book's cover, dyed at a bookbinder; absent is gilt. */
    val TITLE_COLOUR: DataComponentType<DyeColor> = DataComponentType.builder<DyeColor>()
        .persistent(DyeColor.CODEC)
        .networkSynchronized(DyeColor.STREAM_CODEC)
        .build()

    /** Whether the name on a book's cover glows, as a sign's writing does after a glow ink sac. */
    val TITLE_GLOWS: DataComponentType<Boolean> = DataComponentType.builder<Boolean>()
        .persistent(Codec.BOOL)
        .networkSynchronized(ByteBufCodecs.BOOL)
        .build()

    /**
     * When a book held in a hand was opened, in its level's game time, while its reader has it open: what draws it opening
     * in their hand (`AgeBookItemRenderer`). Sent to clients and never saved, so a book cannot be left open by a reader
     * who crashed, and taken off a book wherever it leaves a hand (`BookHeldOpen.shut`): it has no codec, so a stack
     * carrying it cannot be hashed for a slot click.
     */
    val BOOK_OPENED_AT: DataComponentType<Long> = DataComponentType.builder<Long>()
        .networkSynchronized(ByteBufCodecs.VAR_LONG)
        .build()

    val components: List<Pair<Identifier, DataComponentType<*>>> = listOf(
        "stocked_from".location() to STOCKED_FROM,
        "age_id".location() to AGE_ID,
        "page_word".location() to PAGE_WORD,
        "page_drawn_for".location() to PAGE_DRAWN_FOR,
        "book_words".location() to BOOK_WORDS,
        "book_title".location() to BOOK_TITLE,
        "book_seed".location() to BOOK_SEED,
        "book_reading".location() to BOOK_READING,
        "book_authored".location() to BOOK_AUTHORED,
        "book_written_at".location() to BOOK_WRITTEN_AT,
        "book_instability_terms".location() to BOOK_INSTABILITY_TERMS,
        "link_target".location() to LINK_TARGET,
        "map_drawn_in".location() to MAP_DRAWN_IN,
        "book_opened_at".location() to BOOK_OPENED_AT,
        "notebook_pages".location() to NOTEBOOK_PAGES,
        "notebook_selected".location() to NOTEBOOK_SELECTED,
        "archive_pages".location() to ARCHIVE_PAGES,
        "grammar_studied".location() to GRAMMAR_STUDIED,
        "cover_layout".location() to COVER_LAYOUT,
        "title_colour".location() to TITLE_COLOUR,
        "title_glows".location() to TITLE_GLOWS,
    )
}
