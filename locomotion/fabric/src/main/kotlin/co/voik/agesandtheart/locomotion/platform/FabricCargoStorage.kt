package co.voik.agesandtheart.locomotion.platform

import co.voik.agesandtheart.locomotion.cargo.CargoStorage
import net.fabricmc.fabric.api.transfer.v1.item.ItemStorage
import net.fabricmc.fabric.api.transfer.v1.item.ItemVariant
import net.fabricmc.fabric.api.transfer.v1.storage.Storage
import net.fabricmc.fabric.api.transfer.v1.storage.StorageUtil
import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack

/** Fabric's transfer API, which wraps any vanilla container by itself. */
class FabricCargoStorage : CargoStorage {
    override fun holdsItems(level: ServerLevel, position: BlockPos): Boolean = storageAt(level, position) != null

    override fun hasItemsIn(level: ServerLevel, position: BlockPos): Boolean =
        storageAt(level, position)?.let { StorageUtil.findStoredResource(it) != null } == true

    override fun move(level: ServerLevel, from: BlockPos, into: BlockPos, allows: (ItemStack) -> Boolean, most: Int): Int {
        val source = storageAt(level, from) ?: return 0
        val target = storageAt(level, into) ?: return 0
        Transaction.openOuter().use { transaction ->
            val moved = StorageUtil.move(source, target, { variant: ItemVariant -> allows(variant.toStack()) }, most.toLong(), transaction)
            transaction.commit()
            return moved.toInt()
        }
    }

    /** The whole storage, where a block offers it without a side, and otherwise what its first side offers. */
    private fun storageAt(level: ServerLevel, position: BlockPos): Storage<ItemVariant>? =
        ItemStorage.SIDED.find(level, position, null) ?: Direction.entries.firstNotNullOfOrNull { ItemStorage.SIDED.find(level, position, it) }
}
