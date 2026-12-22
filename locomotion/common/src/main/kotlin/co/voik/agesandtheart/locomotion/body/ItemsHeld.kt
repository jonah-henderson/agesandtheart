package co.voik.agesandtheart.locomotion.body

import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.Identifier
import net.minecraft.resources.ResourceKey
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items

/**
 * Whether a block entity's saved data holds items, read off the data alone, so it answers for any mod's storage as well as
 * vanilla's: anything in it saved as an item stack is, an item's id with a count of at least one.
 */
object ItemsHeld {
    private const val ID = "id"
    private const val COUNT = "count"
    private const val ONE = 1

    fun anyIn(saved: CompoundTag, registries: HolderLookup.Provider): Boolean = holdsAStack(saved, registries.lookupOrThrow(Registries.ITEM))

    private fun holdsAStack(tag: Tag, items: HolderLookup.RegistryLookup<Item>): Boolean = when (tag) {
        is CompoundTag -> isAStack(tag, items) || tag.keySet().any { key -> tag.get(key)?.let { holdsAStack(it, items) } == true }
        is ListTag -> tag.any { holdsAStack(it, items) }
        else -> false
    }

    private fun isAStack(tag: CompoundTag, items: HolderLookup.RegistryLookup<Item>): Boolean {
        val id = tag.getString(ID).map(Identifier::tryParse).orElse(null) ?: return false
        val item = items.get(ResourceKey.create(Registries.ITEM, id)).orElse(null)?.value() ?: return false
        return item != Items.AIR && tag.getIntOr(COUNT, ONE) >= ONE
    }
}
