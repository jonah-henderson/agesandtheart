package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.desk.DeskSlots
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.phys.Vec3

/** A turntable's screen: the block its platform is drawn in, over the player's inventory. */
class TurntableMenu(
    containerId: Int,
    playerInventory: Inventory,
    private val platform: Container,
) : AbstractContainerMenu(LocomotionContent.TURNTABLE_MENU, containerId) {

    /** The client's, which vanilla's syncing fills in. */
    constructor(containerId: Int, playerInventory: Inventory) : this(containerId, playerInventory, SimpleContainer(1))

    init {
        addSlot(object : Slot(platform, 0, PLATFORM_X, PLATFORM_Y) {
            override fun mayPlace(stack: ItemStack): Boolean = TurntablePlatform.isAPlatform(stack)

            override fun getMaxStackSize(): Int = 1
        })
        addStandardInventorySlots(playerInventory, DeskSlots.INVENTORY_X, DeskSlots.WING_INVENTORY_Y)
    }

    /** The platform's block goes to the inventory; a full block from the inventory goes into the slot. */
    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem()) return ItemStack.EMPTY
        val moved = slot.item
        val original = moved.copy()
        val isThePlatform = index == PLATFORM_SLOT
        val landed = if (isThePlatform) {
            moveItemStackTo(moved, PLATFORM_SLOT + 1, slots.size, true)
        } else {
            moveItemStackTo(moved, PLATFORM_SLOT, PLATFORM_SLOT + 1, false)
        }
        if (!landed) return ItemStack.EMPTY
        if (moved.isEmpty) slot.setByPlayer(ItemStack.EMPTY) else slot.setChanged()
        return original
    }

    override fun stillValid(player: Player): Boolean = platform.stillValid(player)

    companion object {
        private const val PLATFORM_SLOT = 0

        /** Where the platform's slot sits: in the middle of the panel, on a station's row. */
        const val PLATFORM_X = 80
        const val PLATFORM_Y = 35
    }
}

/**
 * The turntable at [pivot]'s platform as a one-slot container over the block [Tracks] keeps for it, so that what is saved,
 * and sent to clients to draw, is the block alone.
 */
class TurntablePlatform(private val level: ServerLevel, private val pivot: BlockPos) : Container {
    private val tracks: Tracks get() = Tracks.of(level)

    override fun getContainerSize(): Int = 1

    override fun isEmpty(): Boolean = tracks.network.turntableAt(pivot)?.platform == null

    override fun getItem(slot: Int): ItemStack = tracks.network.turntableAt(pivot)?.platform?.let(::ItemStack) ?: ItemStack.EMPTY

    override fun removeItem(slot: Int, count: Int): ItemStack = removeItemNoUpdate(slot)

    override fun removeItemNoUpdate(slot: Int): ItemStack = getItem(slot).also { tracks.setPlatform(pivot, null) }

    override fun setItem(slot: Int, itemStack: ItemStack) {
        tracks.setPlatform(pivot, (itemStack.item as? BlockItem)?.block?.takeIf { isAPlatform(itemStack) })
    }

    override fun getMaxStackSize(): Int = 1

    override fun setChanged() = Unit

    override fun stillValid(player: Player): Boolean {
        val isStillThere = tracks.network.isATurntable(pivot)
        return isStillThere && player.position().distanceToSqr(Vec3.atCenterOf(pivot)) < USED_WITHIN * USED_WITHIN
    }

    override fun canPlaceItem(slot: Int, itemStack: ItemStack): Boolean = isAPlatform(itemStack)

    override fun clearContent() = tracks.setPlatform(pivot, null)

    companion object {
        private const val USED_WITHIN = 8.0

        /** Whether [stack] is a block a platform may be drawn in: a full one. */
        fun isAPlatform(stack: ItemStack): Boolean {
            val block = (stack.item as? BlockItem)?.block ?: return false
            return block.defaultBlockState().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)
        }
    }
}
