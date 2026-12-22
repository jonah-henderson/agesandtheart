package co.voik.agesandtheart.locomotion.platform

import co.voik.agesandtheart.locomotion.cargo.CargoStorage
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.transfer.ResourceHandler
import net.neoforged.neoforge.transfer.ResourceHandlerUtil
import net.neoforged.neoforge.transfer.item.ItemResource
import net.neoforged.neoforge.transfer.transaction.Transaction

/** NeoForge's item handlers, which reach vanilla's containers and every mod's that registers one. */
class NeoForgeCargoStorage : CargoStorage {
    override fun holdsItems(level: ServerLevel, position: BlockPos): Boolean = handlerAt(level, position) != null

    override fun hasItemsIn(level: ServerLevel, position: BlockPos): Boolean {
        val handler = handlerAt(level, position) ?: return false
        fun holdsSome(index: Int) = !handler.getResource(index).isEmpty && handler.getAmountAsLong(index) > 0
        return (0..<handler.size()).any(::holdsSome)
    }

    override fun move(level: ServerLevel, from: BlockPos, into: BlockPos, allows: (ItemStack) -> Boolean, most: Int): Int {
        val source = handlerAt(level, from) ?: return 0
        val target = handlerAt(level, into) ?: return 0
        Transaction.openRoot().use { transaction ->
            val moved = ResourceHandlerUtil.move(source, target, { resource: ItemResource -> allows(resource.toStack()) }, most, transaction)
            transaction.commit()
            return moved
        }
    }

    /** The whole handler, where a block offers it without a side, and otherwise what its first side offers. */
    private fun handlerAt(level: ServerLevel, position: BlockPos): ResourceHandler<ItemResource>? =
        level.getCapability(Capabilities.Item.BLOCK, position, null)
            ?: Direction.entries.firstNotNullOfOrNull { level.getCapability(Capabilities.Item.BLOCK, position, it) }
}
