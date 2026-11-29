package co.voik.agesandtheart.station

import net.minecraft.world.inventory.ContainerData
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.MenuProvider
import net.minecraft.network.chat.Component
import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.content.Arcs
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.NonNullList
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.world.Container
import net.minecraft.world.ContainerHelper
import net.minecraft.world.WorldlyContainer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.RecipeHolder
import net.minecraft.world.item.crafting.RecipeManager
import net.minecraft.world.item.crafting.SingleRecipeInput
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput

/**
 * A station's two slots, and how far through a run it is.
 *
 * **A furnace without the fuel**: a screen with an input and a result ([StationMenu]), and hoppers feed the
 * top and sides and take from the bottom, as a furnace's do.
 */
class StationBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(AgeContent.STATION_ENTITY, pos, state), WorldlyContainer, MenuProvider {

    val station: Station = (state.block as? StationBlock)?.station ?: error("A station entity on ${state.block}")

    private val items: NonNullList<ItemStack> = NonNullList.withSize(SLOT_COUNT, ItemStack.EMPTY)

    private var progress = 0

    /**
     * How its power stands, read every [POWER_READ_EVERY] ticks while it has work, since the crystal may be wired to it
     * through copper and reading it is a walk. Null when it must be read before the next tick's work.
     */
    private var power: NeedMet? = null

    private val isSupercharged: Boolean get() = power == NeedMet.SUPERCHARGED

    /** Supercharged runs still paid for by the last charge taken ([Station.RUNS_FOR_A_CHARGE] a charge). */
    private var paidRuns = 0

    private val recipes: RecipeManager.CachedCheck<SingleRecipeInput, StationRecipe> =
        RecipeManager.createCheck(StationRecipes.typeFor(station))

    val inputStack: ItemStack get() = items[INPUT]
    val outputStack: ItemStack get() = items[OUTPUT]

    fun accepts(stack: ItemStack): Boolean {
        val serverLevel = level as? ServerLevel ?: return false
        return !stack.isEmpty && recipeFor(stack, serverLevel) != null
    }

    /** One tick of work, answering what the station is doing now. */
    fun work(level: ServerLevel): StationActivity {
        val recipe = if (inputStack.isEmpty) null else recipeFor(inputStack, level)
        if (recipe == null) {
            progress = 0
            power = null
            return StationActivity.IDLE
        }
        val result = recipe.value().assemble(SingleRecipeInput(inputStack))
        val powerStands = readPower(level)
        val isMissingANeed = !powerStands.isMet || !station.hasItsOtherNeeds(level, blockPos)
        if (isMissingANeed || !outputHasRoomFor(result)) return StationActivity.STALLED
        progress += if (isSupercharged) Station.SUPERCHARGED_PACE else 1
        if (progress >= station.workTicks) finishRun(level, result)
        setChanged()
        return StationActivity.WORKING
    }

    private fun outputHasRoomFor(result: ItemStack): Boolean {
        val isSameItem = ItemStack.isSameItemSameComponents(outputStack, result)
        val fits = outputStack.count + result.count <= outputStack.maxStackSize
        return outputStack.isEmpty || (isSameItem && fits)
    }

    private fun finishRun(level: ServerLevel, result: ItemStack) {
        progress = 0
        inputStack.shrink(1)
        if (outputStack.isEmpty) items[OUTPUT] = result else outputStack.grow(result.count)
        station.spendNeeds(level, blockPos)
        if (isSupercharged) payForASuperchargedRun(level)
        level.playSound(null, blockPos, station.finishSound, SoundSource.BLOCKS, FINISH_VOLUME, FINISH_PITCH)
    }

    private fun readPower(level: ServerLevel): NeedMet {
        val stood = power
        val read = if (stood == null || level.gameTime % POWER_READ_EVERY == 0L) MachineNeed.POWER.howMetAround(level, listOf(blockPos)) else stood
        power = read
        return read
    }

    /** A charge is taken on the first supercharged run it pays for, so breaking the station never skips one. */
    private fun payForASuperchargedRun(level: ServerLevel) {
        if (paidRuns == 0) {
            Arcs.spendACharge(level, MachineNeed.POWER.meetingAround(level, listOf(blockPos)))
            paidRuns = Station.RUNS_FOR_A_CHARGE
        }
        paidRuns--
    }

    private fun recipeFor(stack: ItemStack, level: ServerLevel): RecipeHolder<StationRecipe>? =
        recipes.getRecipeFor(SingleRecipeInput(stack), level).orElse(null)

    override fun getContainerSize(): Int = SLOT_COUNT

    override fun isEmpty(): Boolean = items.all { it.isEmpty }

    override fun getItem(slot: Int): ItemStack = items[slot]

    override fun removeItem(slot: Int, count: Int): ItemStack =
        ContainerHelper.removeItem(items, slot, count).also { if (!it.isEmpty) setChanged() }

    override fun removeItemNoUpdate(slot: Int): ItemStack = ContainerHelper.takeItem(items, slot)

    /** A different input starts the run again; more of the same one does not, as in a furnace. */
    override fun setItem(slot: Int, itemStack: ItemStack) {
        val isAnotherInput = slot == INPUT && !ItemStack.isSameItemSameComponents(items[INPUT], itemStack)
        items[slot] = itemStack
        itemStack.limitSize(getMaxStackSize(itemStack))
        if (isAnotherInput) progress = 0
        setChanged()
    }

    override fun getDisplayName(): Component = blockState.block.name

    override fun createMenu(containerId: Int, inventory: Inventory, player: Player): AbstractContainerMenu =
        StationMenu(containerId, inventory, this, runSoFar, needReadings)

    /** What the screen's arrow is drawn from. Read live, so it needs no syncing of its own. */
    private val runSoFar = object : ContainerData {
        override fun get(index: Int): Int = when (index) {
            StationMenu.PROGRESS -> progress
            else -> station.workTicks
        }

        override fun set(index: Int, value: Int) {
            if (index == StationMenu.PROGRESS) progress = value
        }

        override fun getCount(): Int = StationMenu.DATA_COUNT
    }

    /** How each need stands, for the screen's panel. Read live, as [runSoFar] is. */
    private val needReadings = NeedReadings { need ->
        val level = level
        val isAsked = need in station.needs
        if (level == null || !isAsked) null else need.howMetAround(level, listOf(blockPos))
    }

    override fun stillValid(player: Player): Boolean = Container.stillValidBlockEntity(this, player)

    override fun clearContent() {
        items.clear()
    }

    override fun canPlaceItem(slot: Int, itemStack: ItemStack): Boolean = slot == INPUT && accepts(itemStack)

    override fun canTakeItem(into: Container, slot: Int, itemStack: ItemStack): Boolean = slot == OUTPUT

    override fun getSlotsForFace(direction: Direction): IntArray =
        if (direction == Direction.DOWN) SLOTS_FOR_BOTTOM else SLOTS_FOR_TOP_AND_SIDES

    /** A hopper's own insert path passes no direction, and is let through. */
    override fun canPlaceItemThroughFace(slot: Int, itemStack: ItemStack, direction: Direction?): Boolean =
        direction != Direction.DOWN && canPlaceItem(slot, itemStack)

    override fun canTakeItemThroughFace(slot: Int, itemStack: ItemStack, direction: Direction): Boolean =
        direction == Direction.DOWN && slot == OUTPUT

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        items.clear()
        ContainerHelper.loadAllItems(input, items)
        progress = input.getIntOr(PROGRESS_KEY, 0)
        paidRuns = input.getIntOr(PAID_RUNS_KEY, 0)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        ContainerHelper.saveAllItems(output, items)
        output.putInt(PROGRESS_KEY, progress)
        output.putInt(PAID_RUNS_KEY, paidRuns)
    }

    companion object {
        const val INPUT = 0
        const val OUTPUT = 1
        const val SLOT_COUNT = 2

        private val SLOTS_FOR_BOTTOM = intArrayOf(OUTPUT)
        private val SLOTS_FOR_TOP_AND_SIDES = intArrayOf(INPUT)

        private const val PROGRESS_KEY = "progress"
        private const val PAID_RUNS_KEY = "paid_runs"

        /** As often as an emitter counts its crystal: reading it walks the pile. */
        private const val POWER_READ_EVERY = 10L
        private const val FINISH_VOLUME = 0.6f
        private const val FINISH_PITCH = 1.0f
    }
}
