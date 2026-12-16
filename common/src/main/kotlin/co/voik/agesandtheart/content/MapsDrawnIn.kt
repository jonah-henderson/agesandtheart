package co.voik.agesandtheart.content

import co.voik.agesandtheart.age.word.WordNames
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.MapItem

/**
 * A map names the world it was drawn in on its tooltip, as a linking book names where it goes, so a pile of looted
 * maps can be told apart (testers). Every world, the Overworld included (Jonah): a map without the line is one not yet
 * stamped, never one from the Overworld.
 *
 * Stamped where vanilla gives a map its data (`MapItem.applyNewSavedData`), which covers empty maps, explorer maps in
 * loot and trades, and our own local maps, so a map in a chest shows it before it is taken. A map made before the stamp
 * existed takes it from its map data the next time it ticks in an inventory. Copying, zooming and locking keep it,
 * since each carries the stack's components across.
 */
object MapsDrawnIn {

    fun stamp(map: ItemStack, level: ServerLevel) {
        map.set(AgeComponents.MAP_DRAWN_IN, level.dimension())
    }

    /** The world from [map]'s saved data, where it has none yet. */
    fun backfill(map: ItemStack, level: ServerLevel) {
        if (map.has(AgeComponents.MAP_DRAWN_IN)) return
        val data = MapItem.getSavedData(map, level) ?: return
        map.set(AgeComponents.MAP_DRAWN_IN, data.dimension)
    }

    /** The world's name in grey, as the linking book writes it; null for a stack never stamped. */
    fun tooltipLine(stack: ItemStack): Component? {
        val world = stack.get(AgeComponents.MAP_DRAWN_IN) ?: return null
        return Component.literal(WordNames.placeName(world)).withStyle(ChatFormatting.GRAY)
    }
}
