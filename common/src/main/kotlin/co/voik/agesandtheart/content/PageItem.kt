package co.voik.agesandtheart.content

import co.voik.agesandtheart.page.StockedItems

import co.voik.agesandtheart.age.word.Vocabulary
import co.voik.agesandtheart.age.word.WordPool
import co.voik.agesandtheart.age.words.Word
import net.minecraft.core.component.DataComponents
import co.voik.agesandtheart.age.word.WordNames
import co.voik.agesandtheart.client.PageScreen
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.Identifier
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.Level
import java.util.function.Consumer

/**
 * A page of the Art with one word written on it.
 *
 * The word is rolled when the page is generated, not when it is read, so a page is a *specific* find —
 * two players opening the same chest see the same word, and a page can be traded for what it says.
 * Learning happens on pickup (see `PageLearning`); reading it is flavour.
 */
class PageItem(properties: Properties) : Item(properties) {

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult {
        val stack = player.getItemInHand(hand)
        if (stack.get(AgeComponents.PAGE_WORD) == null) return InteractionResult.PASS
        // Guarded so the screen class is never loaded on a dedicated server.
        if (level.isClientSide) PageScreen.open(stack)
        return InteractionResult.SUCCESS
    }

    /**
     * The word, where one is written — so it is the word that takes the rarity colour; and where it is sold unwritten,
     * what the stock it will be written from calls its pages.
     */
    override fun getName(stack: ItemStack): Component {
        stack.get(AgeComponents.PAGE_WORD)?.let { return WordNames.readable(it) }
        stack.get(AgeComponents.STOCKED_FROM)?.let { return StockedItems.pageNamed(it) }
        return super.getName(stack)
    }

    /**
     * What kind of thing this is, and nothing of where the word applies: that is the grammar guide's to say,
     * at the desk (design §7.4).
     */
    @Suppress("OVERRIDE_DEPRECATION")
    override fun appendHoverText(
        stack: ItemStack,
        context: TooltipContext,
        display: TooltipDisplay,
        builder: Consumer<Component>,
        flag: TooltipFlag,
    ) {
        stack.get(AgeComponents.STOCKED_FROM)?.let { pool ->
            builder.accept(StockedItems.describe(pool))
            return
        }
        if (stack.get(AgeComponents.PAGE_WORD) == null) return
        builder.accept(Component.translatable(SUBTITLE).withStyle(ChatFormatting.GRAY))
    }

    companion object {
        private const val SUBTITLE = "item.agesandtheart.page.subtitle"

        /**
         * A page with [word] written on it — **the one way to make one.**
         *
         * A written page is a stack plus a data component, and spelling that out at each of the eight
         * places that hand one over meant anything a page must carry besides its word would have to be
         * added at all eight. The loot functions, the desk, the instruments and the toast all come through
         * here now.
         */
        fun writtenWith(word: Identifier): ItemStack =
            ItemStack(AgeContent.PAGE).also { it.set(AgeComponents.PAGE_WORD, word) }

        /** The same, with the name coloured by the rarity of [word]'s bucket — what every server path makes. */
        fun writtenWith(word: Word, vocabulary: Vocabulary): ItemStack =
            ItemStack(AgeContent.PAGE).also { write(it, word, vocabulary) }

        /**
         * [word] written on [stack] in place, as a loot function writes the page it is handed.
         *
         * **Every server path must stamp the rarity**, or two pages of one word carry different components
         * and will not stack.
         */
        fun write(stack: ItemStack, word: Word, vocabulary: Vocabulary) {
            stack.set(AgeComponents.PAGE_WORD, word.id)
            // A structure word's page has never carried a rarity, and one that did would not stack with the pages
            // already in a writer's hands.
            if (vocabulary.isAStructureWord(word)) return
            val bucket = vocabulary.bucketOf(word) ?: return
            stack.set(DataComponents.RARITY, if (vocabulary.poolOf(word) == WordPool.OURS) bucket.ourItemRarity else bucket.itemRarity)
        }
    }
}
