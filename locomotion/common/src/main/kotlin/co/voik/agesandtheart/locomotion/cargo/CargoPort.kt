package co.voik.agesandtheart.locomotion.cargo

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.LocomotionContent
import com.mojang.serialization.Codec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.NonNullList
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.StringRepresentable
import net.minecraft.world.Container
import net.minecraft.world.ContainerHelper
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult

/** Which way a dock's cargo port moves items between itself and a car standing against it. */
enum class CargoMode(private val key: String) : StringRepresentable {
    LOAD("load"),
    UNLOAD("unload"),
    BOTH("both");

    val loads: Boolean get() = this != UNLOAD
    val unloads: Boolean get() = this != LOAD

    override fun getSerializedName(): String = key

    companion object {
        val CODEC: Codec<CargoMode> = StringRepresentable.fromEnum(::values)
    }
}

/** Five items a port lets through one way; none lets everything through. Matched by item alone. */
data class CargoFilter(val items: List<ItemStack>) {
    val isEmpty: Boolean get() = items.all(ItemStack::isEmpty)

    fun allows(stack: ItemStack): Boolean = isEmpty || items.any { !it.isEmpty && ItemStack.isSameItem(it, stack) }
}

/** A port's mode and filters, the dock's and the car's put together by [filledFrom]. */
data class CargoRules(val mode: CargoMode, val loadFilter: CargoFilter, val unloadFilter: CargoFilter) {
    /**
     * These rules, a dock port's, with what [car]'s port says where these leave a gap: its mode where these do both, and each of
     * its filters where these leave that one empty.
     */
    fun filledFrom(car: CargoRules): CargoRules = CargoRules(
        mode = if (mode == CargoMode.BOTH) car.mode else mode,
        loadFilter = if (loadFilter.isEmpty) car.loadFilter else loadFilter,
        unloadFilter = if (unloadFilter.isEmpty) car.unloadFilter else unloadFilter,
    )
}

/** A cargo transfer port: a block holding nine slots, a mode and two filters, opened to change them. */
class CargoPortBlock(properties: Properties) : BaseEntityBlock(properties) {
    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = CargoPortBlockEntity(pos, state)

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val port = level.getBlockEntity(pos) as? CargoPortBlockEntity ?: return InteractionResult.PASS
        if (level is ServerLevel && player is ServerPlayer) {
            player.openMenu(port)
            CargoStations.offer(player, port, level)
        }
        return InteractionResult.SUCCESS
    }

    override fun hasAnalogOutputSignal(state: BlockState): Boolean = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos, direction: Direction): Int =
        AbstractContainerMenu.getRedstoneSignalFromBlockEntity(level.getBlockEntity(pos))
}

/** What a cargo port holds, which way it works and what it lets through each way. */
class CargoPortBlockEntity(pos: BlockPos, state: BlockState) :
    BaseContainerBlockEntity(LocomotionContent.CARGO_PORT_ENTITY, pos, state) {

    private var items: NonNullList<ItemStack> = NonNullList.withSize(SLOTS, ItemStack.EMPTY)

    /** The load filter's five slots, then the unload filter's, each holding a copy of one item or nothing. */
    private val filterSlots: NonNullList<ItemStack> = NonNullList.withSize(FILTER_SLOTS * 2, ItemStack.EMPTY)

    var mode: CargoMode = CargoMode.BOTH
        set(value) {
            field = value
            setChanged()
        }

    val loadFilter: CargoFilter get() = CargoFilter(filterSlots.subList(0, FILTER_SLOTS).toList())
    val unloadFilter: CargoFilter get() = CargoFilter(filterSlots.subList(FILTER_SLOTS, FILTER_SLOTS * 2).toList())

    val rules: CargoRules get() = CargoRules(mode, loadFilter, unloadFilter)

    /** The stations, by dock, where this port, on a car, has been told to do nothing. */
    private var stationsSkipped: Set<BlockPos> = emptySet()

    fun worksAt(dock: BlockPos): Boolean = dock !in stationsSkipped

    fun setWorksAt(dock: BlockPos, works: Boolean) {
        stationsSkipped = if (works) stationsSkipped - dock else stationsSkipped + dock
        setChanged()
    }

    /** Both filters as one container of ten slots, for the menu to show and set. */
    val filters: Container = object : Container {
        override fun getContainerSize(): Int = filterSlots.size

        override fun isEmpty(): Boolean = filterSlots.all(ItemStack::isEmpty)

        override fun getItem(slot: Int): ItemStack = filterSlots[slot]

        override fun removeItem(slot: Int, count: Int): ItemStack = removeItemNoUpdate(slot)

        override fun removeItemNoUpdate(slot: Int): ItemStack = filterSlots[slot].also { filterSlots[slot] = ItemStack.EMPTY; setChanged() }

        override fun setItem(slot: Int, stack: ItemStack) {
            filterSlots[slot] = stack.copyWithCount(1)
            setChanged()
        }

        override fun setChanged() = this@CargoPortBlockEntity.setChanged()

        override fun stillValid(player: Player): Boolean = this@CargoPortBlockEntity.stillValid(player)

        override fun clearContent() {
            filterSlots.fill(ItemStack.EMPTY)
            setChanged()
        }
    }

    override fun getContainerSize(): Int = SLOTS

    override fun getItems(): NonNullList<ItemStack> = items

    override fun setItems(items: NonNullList<ItemStack>) {
        this.items = items
    }

    override fun getDefaultName(): Component = Component.translatable("container.${Locomotion.MOD_ID}.cargo_port")

    override fun createMenu(containerId: Int, inventory: Inventory): AbstractContainerMenu = CargoPortMenu(containerId, inventory, this)

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        items = NonNullList.withSize(SLOTS, ItemStack.EMPTY)
        ContainerHelper.loadAllItems(input, items)
        filterSlots.fill(ItemStack.EMPTY)
        input.read(FILTERS_KEY, ItemStack.OPTIONAL_CODEC.listOf()).ifPresent { saved ->
            saved.take(filterSlots.size).forEachIndexed { index, stack -> filterSlots[index] = stack }
        }
        mode = input.read(MODE_KEY, CargoMode.CODEC).orElse(CargoMode.BOTH)
        stationsSkipped = input.read(SKIPS_KEY, BlockPos.CODEC.listOf()).map { it.toSet() }.orElse(emptySet())
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        ContainerHelper.saveAllItems(output, items)
        output.store(FILTERS_KEY, ItemStack.OPTIONAL_CODEC.listOf(), filterSlots.toList())
        output.store(MODE_KEY, CargoMode.CODEC, mode)
        if (stationsSkipped.isNotEmpty()) output.store(SKIPS_KEY, BlockPos.CODEC.listOf(), stationsSkipped.toList())
    }

    companion object {
        const val SLOTS = 9
        const val FILTER_SLOTS = 5
        private const val FILTERS_KEY = "filters"
        private const val MODE_KEY = "mode"
        private const val SKIPS_KEY = "skips_stations"
    }
}
