package co.voik.agesandtheart.content

import co.voik.agesandtheart.age.word.Vocabulary
import net.minecraft.world.item.ItemStack

/**
 * A page whose word the Art no longer has: it teaches nothing, opens nothing and no archive takes it, and it burns.
 * A page becomes one where its word is gone, wherever a player comes across it ([clearedOfGoneWords]).
 */
object UnintelligiblePages {

    /**
     * What [stack] becomes with every word [vocabulary] no longer names taken out of it — a page made
     * unintelligible, or a notebook holding unintelligible pages where those were — or null where nothing changes.
     */
    fun clearedOfGoneWords(stack: ItemStack, vocabulary: Vocabulary): ItemStack? = when (stack.item) {
        AgeContent.PAGE -> unintelligibleIn(stack, vocabulary)
        AgeContent.NOTEBOOK -> notebookClearedOf(stack, vocabulary)
        else -> null
    }

    private fun unintelligibleIn(page: ItemStack, vocabulary: Vocabulary): ItemStack? {
        val word = page.get(AgeComponents.PAGE_WORD) ?: return null
        if (vocabulary.stillNames(word)) return null
        return ItemStack(AgeContent.UNINTELLIGIBLE_PAGE, page.count)
    }

    private fun notebookClearedOf(notebook: ItemStack, vocabulary: Vocabulary): ItemStack? {
        val pages = NotebookItem.pagesIn(notebook)
        val cleared = pages.map { page -> unintelligibleIn(page, vocabulary) ?: page }
        if (cleared == pages) return null
        return notebook.copy().also { NotebookItem.setPages(it, cleared) }
    }
}
