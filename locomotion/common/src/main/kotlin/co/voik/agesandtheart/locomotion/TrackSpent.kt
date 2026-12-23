package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Prediction
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Block

/**
 * What laying track costs: a track item of a span's gauge for each span laid, and one back for each span let go of. The
 * anchors at a span's ends cost nothing. A player who builds freely spends and is given nothing.
 */
object TrackSpent {
    fun itemOf(gauge: Gauge): Item = LocomotionContent.TRACKS.getValue(gauge)

    /** How many track items of [gauge] [player] carries to lay with, wherever in the inventory they are. */
    fun held(player: Player, gauge: Gauge): Int {
        if (player.hasInfiniteMaterials()) return Int.MAX_VALUE
        val inventory = player.inventory
        return (0..<inventory.containerSize).map(inventory::getItem).filter { it.`is`(itemOf(gauge)) }.sumOf { it.count }
    }

    fun hasEnough(player: Player, gauge: Gauge, spans: Int): Boolean = held(player, gauge) >= spans

    /**
     * Charges [player] for the change from [before] to [after]: a track item for each span that is new, by its gauge, and one
     * given back for each that is gone. A span regauged is the one gone and another new.
     */
    fun settle(player: ServerPlayer, before: TrackNetwork, after: TrackNetwork) {
        if (player.hasInfiniteMaterials()) return
        val spansBefore = before.links.map(::spanOf).toSet()
        val spansAfter = after.links.map(::spanOf).toSet()
        for ((gauge, laid) in (spansAfter - spansBefore).groupingBy { it.gauge }.eachCount()) take(player, gauge, laid)
        for (gone in spansBefore - spansAfter) player.inventory.placeItemBackInInventory(ItemStack(itemOf(gone.gauge)), Prediction.SERVER_ONLY)
    }

    /** The track items given back for the spans at [anchor], dropped there as it is broken. */
    fun dropForSpansAt(level: ServerLevel, anchor: BlockPos, network: TrackNetwork) {
        for (link in network.links.filter { it.touches(anchor) }) Block.popResource(level, anchor, ItemStack(itemOf(link.gauge)))
    }

    /** A span as what it costs: the anchors it runs between and the gauge it is laid at. */
    private data class Span(val spanned: Set<BlockPos>, val gauge: Gauge)

    private fun spanOf(link: Link) = Span(link.spanned, link.gauge)

    private fun take(player: Player, gauge: Gauge, count: Int) {
        var left = count
        val inventory = player.inventory
        for (slot in 0..<inventory.containerSize) {
            if (left == 0) return
            val stack = inventory.getItem(slot)
            if (!stack.`is`(itemOf(gauge))) continue
            val taken = minOf(left, stack.count)
            stack.shrink(taken)
            left -= taken
        }
    }
}
