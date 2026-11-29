package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.desk.DeskSlots
import co.voik.agesandtheart.station.MachineNeed
import co.voik.agesandtheart.station.NeedMet
import co.voik.agesandtheart.station.NeedReadings
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerData
import net.minecraft.world.inventory.SimpleContainerData
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/**
 * An astrite emitter's screen: the rime crystal slotted into its lens, over the player's inventory, with how each of
 * its needs stands on a data slot a need ([NeedReadings]).
 */
class AstriteEmitterMenu(
    containerId: Int,
    playerInventory: Inventory,
    private val lens: Container,
    private val needReadings: ContainerData,
) : AbstractContainerMenu(Optics.EMITTER_MENU, containerId) {

    /** The client's, which vanilla's data syncing fills in. */
    constructor(containerId: Int, playerInventory: Inventory) :
        this(containerId, playerInventory, SimpleContainer(1), SimpleContainerData(MachineNeed.entries.size))

    init {
        addSlot(object : Slot(lens, 0, EmitterSlots.CRYSTAL_X, EmitterSlots.CRYSTAL_Y) {
            override fun mayPlace(stack: ItemStack): Boolean = CrystalHolder.colourOf(stack) != null

            override fun getMaxStackSize(): Int = 1
        })
        addStandardInventorySlots(playerInventory, DeskSlots.INVENTORY_X, DeskSlots.WING_INVENTORY_Y)
        addDataSlots(needReadings)
    }

    /** The emitter's needs, and how each stands. */
    val needs: List<Pair<MachineNeed, NeedMet>> get() = NeedReadings.readFrom(needReadings)

    /** The crystal goes to the inventory; a rime crystal from the inventory goes into the lens. */
    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem()) return ItemStack.EMPTY
        val moved = slot.item
        val original = moved.copy()
        val isTheLens = index == LENS_SLOT
        val landed = if (isTheLens) moveItemStackTo(moved, LENS_SLOT + 1, slots.size, true) else moveItemStackTo(moved, LENS_SLOT, LENS_SLOT + 1, false)
        if (!landed) return ItemStack.EMPTY
        if (moved.isEmpty) slot.setByPlayer(ItemStack.EMPTY) else slot.setChanged()
        return original
    }

    override fun stillValid(player: Player): Boolean = lens.stillValid(player)

    private companion object {
        const val LENS_SLOT = 0
    }
}

/** Where an emitter's crystal sits: in the middle of the panel, on a station's row. */
object EmitterSlots {
    const val CRYSTAL_X = 80
    const val CRYSTAL_Y = 35
}

/**
 * The emitter's rime crystal as a one-slot container over [holder]'s [CrystalHolder.crystal], so its saved form stays
 * the crystal's colour. [changed] is told when the crystal is changed.
 */
class CrystalSlotContainer(
    private val holder: CrystalHolder,
    private val stillValidFor: (Player) -> Boolean,
    private val changed: () -> Unit,
) : Container {
    override fun getContainerSize(): Int = 1

    override fun isEmpty(): Boolean = holder.crystal == null

    override fun getItem(slot: Int): ItemStack = holder.crystal?.let { ItemStack(AgeContent.RIME_CRYSTALS.getValue(it)) } ?: ItemStack.EMPTY

    override fun removeItem(slot: Int, count: Int): ItemStack = removeItemNoUpdate(slot).also { if (!it.isEmpty) setChanged() }

    override fun removeItemNoUpdate(slot: Int): ItemStack = getItem(slot).also { holder.crystal = null }

    override fun setItem(slot: Int, itemStack: ItemStack) {
        holder.crystal = CrystalHolder.colourOf(itemStack)
        setChanged()
    }

    override fun getMaxStackSize(): Int = 1

    override fun setChanged() = changed()

    override fun stillValid(player: Player): Boolean = stillValidFor(player)

    override fun canPlaceItem(slot: Int, itemStack: ItemStack): Boolean = CrystalHolder.colourOf(itemStack) != null

    override fun clearContent() {
        holder.crystal = null
    }
}
