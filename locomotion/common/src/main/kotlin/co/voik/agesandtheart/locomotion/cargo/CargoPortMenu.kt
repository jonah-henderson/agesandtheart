package co.voik.agesandtheart.locomotion.cargo

import co.voik.agesandtheart.desk.DeskSlots
import co.voik.agesandtheart.locomotion.LocomotionContent
import net.minecraft.world.Container
import net.minecraft.world.SimpleContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.inventory.ContainerData
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.inventory.SimpleContainerData
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/**
 * A cargo port's screen: its nine slots, its two filters and its mode, over the player's inventory. A filter slot is set to a
 * copy of what is clicked into it, or emptied by an empty hand, and never gives an item back.
 */
class CargoPortMenu(
    containerId: Int,
    playerInventory: Inventory,
    private val port: Container,
    private val filters: Container,
    private val mode: ContainerData,
    /** The port itself, on the server, where its stations are set. */
    val portEntity: CargoPortBlockEntity? = null,
) : AbstractContainerMenu(LocomotionContent.CARGO_PORT_MENU, containerId) {

    constructor(containerId: Int, playerInventory: Inventory, port: CargoPortBlockEntity) :
        this(containerId, playerInventory, port, port.filters, ModeOf(port), port)

    /** The client's, which vanilla's syncing fills in. */
    constructor(containerId: Int, playerInventory: Inventory) :
        this(containerId, playerInventory, SimpleContainer(CargoPortBlockEntity.SLOTS), SimpleContainer(CargoPortBlockEntity.FILTER_SLOTS * 2), SimpleContainerData(1))

    val shownMode: CargoMode get() = CargoMode.entries.getOrElse(mode.get(0)) { CargoMode.BOTH }

    init {
        for (index in 0..<CargoPortBlockEntity.SLOTS) {
            addSlot(Slot(port, index, PORT_X + index % PORT_COLUMNS * SLOT_STEP, PORT_Y + index / PORT_COLUMNS * SLOT_STEP))
        }
        for (index in 0..<CargoPortBlockEntity.FILTER_SLOTS) addSlot(FilterSlot(filters, index, FILTER_X + index * SLOT_STEP, LOAD_FILTER_Y))
        for (index in 0..<CargoPortBlockEntity.FILTER_SLOTS) {
            addSlot(FilterSlot(filters, CargoPortBlockEntity.FILTER_SLOTS + index, FILTER_X + index * SLOT_STEP, UNLOAD_FILTER_Y))
        }
        addStandardInventorySlots(playerInventory, DeskSlots.INVENTORY_X, INVENTORY_Y)
        addDataSlots(mode)
    }

    override fun clicked(slotIndex: Int, buttonNum: Int, containerInput: ContainerInput, player: Player) {
        val slot = slots.getOrNull(slotIndex)
        if (slot !is FilterSlot) return super.clicked(slotIndex, buttonNum, containerInput, player)
        slot.set(if (carried.isEmpty) ItemStack.EMPTY else carried.copyWithCount(1))
    }

    override fun clickMenuButton(player: Player, id: Int): Boolean {
        if (id !in CargoMode.entries.indices) return false
        mode.set(0, id)
        return true
    }

    /** The port's items go to the inventory; the inventory's into the port. Filters take nothing this way. */
    override fun quickMoveStack(player: Player, index: Int): ItemStack {
        val slot = slots.getOrNull(index) ?: return ItemStack.EMPTY
        if (!slot.hasItem() || slot is FilterSlot) return ItemStack.EMPTY
        val moved = slot.item
        val original = moved.copy()
        val isThePorts = index < CargoPortBlockEntity.SLOTS
        val landed = if (isThePorts) {
            moveItemStackTo(moved, FIRST_INVENTORY_SLOT, slots.size, true)
        } else {
            moveItemStackTo(moved, 0, CargoPortBlockEntity.SLOTS, false)
        }
        if (!landed) return ItemStack.EMPTY
        if (moved.isEmpty) slot.setByPlayer(ItemStack.EMPTY) else slot.setChanged()
        return original
    }

    override fun stillValid(player: Player): Boolean = port.stillValid(player)

    private class FilterSlot(filters: Container, index: Int, x: Int, y: Int) : Slot(filters, index, x, y) {
        override fun mayPlace(stack: ItemStack): Boolean = false

        override fun mayPickup(player: Player): Boolean = false
    }

    private class ModeOf(private val port: CargoPortBlockEntity) : ContainerData {
        override fun get(index: Int): Int = port.mode.ordinal

        override fun set(index: Int, value: Int) {
            port.mode = CargoMode.entries.getOrElse(value) { port.mode }
        }

        override fun getCount(): Int = 1
    }

    companion object {
        private const val SLOT_STEP = 18
        private const val PORT_COLUMNS = 3
        private const val FIRST_INVENTORY_SLOT = CargoPortBlockEntity.SLOTS + CargoPortBlockEntity.FILTER_SLOTS * 2

        const val PORT_X = 8
        const val PORT_Y = 18
        const val FILTER_X = 72
        const val LOAD_FILTER_LABEL_Y = 18
        const val LOAD_FILTER_Y = 28
        const val UNLOAD_FILTER_LABEL_Y = 48
        const val UNLOAD_FILTER_Y = 58
        const val MODE_Y = 78
        const val MODE_HEIGHT = 16

        /** Room for the mode under the slots, then a chest's 83 for the inventory. */
        const val PANEL_HEIGHT = 190
        const val INVENTORY_Y = PANEL_HEIGHT - 83
        const val INVENTORY_LABEL_Y = INVENTORY_Y - 11
    }
}
