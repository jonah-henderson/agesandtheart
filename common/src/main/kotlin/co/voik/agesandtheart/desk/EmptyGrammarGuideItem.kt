package co.voik.agesandtheart.desk

import co.voik.agesandtheart.content.AgeComponents
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.level.block.Block
import java.util.function.Consumer

/** An empty grammar guide in hand, saying what it is for and how far it is studied. */
class EmptyGrammarGuideItem(block: Block, properties: Properties) : BlockItem(block, properties) {

    @Suppress("OVERRIDE_DEPRECATION")
    override fun appendHoverText(
        stack: ItemStack,
        context: TooltipContext,
        display: TooltipDisplay,
        builder: Consumer<Component>,
        flag: TooltipFlag,
    ) {
        builder.accept(Component.translatable(HINT).withStyle(ChatFormatting.GRAY))
        stack.get(AgeComponents.GRAMMAR_STUDIED)?.let { progress ->
            builder.accept(Component.translatable(PROGRESS, progress.percent).withStyle(ChatFormatting.GRAY))
        }
    }

    private companion object {
        const val HINT = "item.agesandtheart.empty_grammar_guide.hint"
        const val PROGRESS = "item.agesandtheart.empty_grammar_guide.progress"
    }
}
