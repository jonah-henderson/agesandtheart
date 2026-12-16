package co.voik.agesandtheart.create

import co.voik.agesandtheart.compat.CarriedStructures
import co.voik.agesandtheart.book.BookFinders
import co.voik.agesandtheart.book.BookLifts
import co.voik.agesandtheart.book.BookWheels
import co.voik.agesandtheart.book.CarriedBooks
import com.zurrtum.create.api.behaviour.interaction.MovingInteractionBehaviour
import com.zurrtum.create.content.contraptions.AbstractContraptionEntity
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Blocks

/**
 * A click on a lectern or a stand of ours riding a contraption of Create's, which asks this on the client and again on
 * the server ([CarriedBooks]). A lectern holding anything else is left as Create has it, which does nothing.
 *
 * Loaded only with Create Fly installed.
 */
object CarriedBookClicks : MovingInteractionBehaviour() {

    fun makeKnown() {
        val holders = listOf(Blocks.LECTERN, BookFinders.BLOCK, BookLifts.FRAME, BookLifts.SHELF) + BookWheels.BLOCKS
        for (block in holders) REGISTRY.register(block, this)
    }

    override fun handlePlayerInteraction(player: Player, activeHand: InteractionHand, localPos: BlockPos, contraptionEntity: AbstractContraptionEntity): Boolean {
        val structure = CarriedStructures.carriedBy(contraptionEntity) ?: return false
        return CarriedBooks.use(player, structure, localPos)
    }
}
