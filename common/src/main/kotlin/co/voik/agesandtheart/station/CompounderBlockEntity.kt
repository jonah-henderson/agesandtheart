package co.voik.agesandtheart.station

import co.voik.agesandtheart.content.Arcs
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.NonNullList
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.Container
import net.minecraft.world.ContainerHelper
import net.minecraft.world.MenuProvider
import net.minecraft.world.WorldlyContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.crafting.RecipeHolder
import net.minecraft.world.item.crafting.RecipeManager
import net.minecraft.world.level.block.LevelEvent
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.HopperBlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.Vec3

/**
 * The fusion-compounder's four input stacks, and the result they make (design §7.1.2).
 *
 * **The result is worked out, not stored.** Its slot shows what the inputs make while what the recipe
 * needs stands beside the compounder, and taking it spends them — at once, which is the machine's whole
 * offer. A redstone signal does the same and puts the result out of the front ([compoundOutOfTheFront]).
 * Hoppers may fill the inputs but never take the result: a hopper puts back what it cannot hold, and the
 * loaders' transfer APIs take a slot's stack without asking the container to remove it, so a taken result
 * would be inputs spent for nothing or a result got for free.
 */
class CompounderBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Compounder.ENTITY, pos, state), WorldlyContainer, MenuProvider {

    private val inputs: NonNullList<ItemStack> = NonNullList.withSize(INPUT_SLOTS, ItemStack.EMPTY)

    private val recipes: RecipeManager.CachedCheck<CompounderInput, CompoundingRecipe> =
        RecipeManager.createCheck(Compounding.TYPE)

    /** The recipe the inputs make, whether or not what it needs is there. */
    private fun recipeForTheInputs(level: ServerLevel): RecipeHolder<CompoundingRecipe>? =
        if (inputs.all { it.isEmpty }) null else recipes.getRecipeFor(CompounderInput(inputs), level).orElse(null)

    /** What [recipe] needs that no face of the compounder has. */
    fun missingNeeds(recipe: CompoundingRecipe): List<MachineNeed> {
        val level = level ?: return recipe.needs
        return recipe.needs.filterNot { it.isMetAround(level, listOf(blockPos)) }
    }

    /** What taking the result would give now, or nothing. */
    private fun result(): ItemStack {
        val level = level as? ServerLevel ?: return ItemStack.EMPTY
        val recipe = recipeForTheInputs(level)?.value() ?: return ItemStack.EMPTY
        return if (missingNeeds(recipe).isEmpty()) yieldOf(recipe, recipe.assemble(CompounderInput(inputs)), level) else ItemStack.EMPTY
    }

    /**
     * What [made] comes to here: twice over while the crystal powering the machine is supercharged, but for a recipe
     * behind a server's switch (design §7.1.2).
     */
    private fun yieldOf(recipe: CompoundingRecipe, made: ItemStack, level: ServerLevel): ItemStack {
        val doubles = recipe.allowedBy.isEmpty && isSupercharged(level)
        return if (doubles) made.copyWithCount(minOf(made.count * 2, made.maxStackSize)) else made
    }

    private fun isSupercharged(level: ServerLevel): Boolean =
        MachineNeed.POWER.howMetAround(level, listOf(blockPos)) == NeedMet.SUPERCHARGED

    /** Spends the inputs and answers what they made, or nothing where they make nothing here. */
    private fun compound(): ItemStack {
        val level = level as? ServerLevel ?: return ItemStack.EMPTY
        val recipe = recipeForTheInputs(level)?.value() ?: return ItemStack.EMPTY
        if (missingNeeds(recipe).isNotEmpty()) return ItemStack.EMPTY
        val input = CompounderInput(inputs)
        val slots = recipe.slotsFor(input) ?: return ItemStack.EMPTY
        val assembled = recipe.assemble(input)
        val made = yieldOf(recipe, assembled, level)
        if (made.count > assembled.count) Arcs.spendACharge(level, MachineNeed.POWER.meetingAround(level, listOf(blockPos)))
        for ((ingredient, slot) in recipe.ingredients.zip(slots)) inputs[slot].shrink(ingredient.count)
        setChanged()
        level.playSound(null, blockPos, SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.BLOCKS, VOLUME, PITCH)
        return made
    }

    /**
     * Compounds once, on a redstone signal, and puts the result out of the face towards [front]: into a
     * container there as far as it will go, as a crafter does, and the rest thrown out onto the floor.
     * Where the inputs make nothing here, it says so with the crafter's failing click.
     */
    fun compoundOutOfTheFront(level: ServerLevel, front: Direction) {
        val made = compound()
        if (made.isEmpty) {
            level.levelEvent(LevelEvent.SOUND_CRAFTER_FAIL, blockPos, 0)
            return
        }
        // NeoForge deprecates this for an extension of its own, which common cannot call.
        @Suppress("DEPRECATION")
        val into = HopperBlockEntity.getContainerAt(level, blockPos.relative(front))
        var left = made
        if (into != null) {
            while (!left.isEmpty) {
                val before = left.count
                left = HopperBlockEntity.addItem(this, into, left, front.opposite)
                if (left.count == before) break
            }
            into.setChanged()
        }
        if (left.isEmpty) return
        val outOfTheFront = Vec3.atCenterOf(blockPos).relative(front, OUT_OF_THE_FRONT)
        DefaultDispenseItemBehavior.spawnItem(level, left, THROWN_ACCURACY, front, outOfTheFront)
        level.levelEvent(LevelEvent.PARTICLES_SHOOT_WHITE_SMOKE, blockPos, front.get3DDataValue())
    }

    /**
     * The needs the panel shows: power always, and heat and cold where the inputs' recipe asks for them or something
     * stands beside the machine for them, so a player who has set them up sees it.
     */
    private fun shownNeed(need: MachineNeed): NeedMet? {
        val level = level ?: return null
        if (need !in CompounderBlock.NEEDS) return null
        val met = need.howMetAround(level, listOf(blockPos))
        val recipe = (level as? ServerLevel)?.let(::recipeForTheInputs)?.value()
        val isAsked = need == MachineNeed.POWER || recipe?.needs?.contains(need) == true
        return if (isAsked || met != NeedMet.MISSING) met else null
    }

    override fun getContainerSize(): Int = SLOT_COUNT

    override fun isEmpty(): Boolean = inputs.all { it.isEmpty }

    override fun getItem(slot: Int): ItemStack = if (slot == RESULT) result() else inputs[slot]

    override fun removeItem(slot: Int, count: Int): ItemStack =
        if (slot == RESULT) compound()
        else ContainerHelper.removeItem(inputs, slot, count).also { if (!it.isEmpty) setChanged() }

    override fun removeItemNoUpdate(slot: Int): ItemStack =
        if (slot == RESULT) ItemStack.EMPTY else ContainerHelper.takeItem(inputs, slot)

    override fun setItem(slot: Int, itemStack: ItemStack) {
        if (slot == RESULT) return
        inputs[slot] = itemStack
        itemStack.limitSize(getMaxStackSize(itemStack))
        setChanged()
    }

    override fun getDisplayName(): Component = blockState.block.name

    override fun createMenu(containerId: Int, inventory: Inventory, player: Player): AbstractContainerMenu =
        CompounderMenu(containerId, inventory, this, needReadings)

    /** Read live, so it needs no syncing of its own. */
    private val needReadings = NeedReadings(::shownNeed)

    override fun stillValid(player: Player): Boolean = Container.stillValidBlockEntity(this, player)

    override fun clearContent() {
        inputs.clear()
    }

    override fun canPlaceItem(slot: Int, itemStack: ItemStack): Boolean = slot != RESULT

    override fun canTakeItem(into: Container, slot: Int, itemStack: ItemStack): Boolean = false

    override fun getSlotsForFace(direction: Direction): IntArray = INPUT_SLOT_INDICES

    override fun canPlaceItemThroughFace(slot: Int, itemStack: ItemStack, direction: Direction?): Boolean =
        canPlaceItem(slot, itemStack)

    override fun canTakeItemThroughFace(slot: Int, itemStack: ItemStack, direction: Direction): Boolean = false

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        inputs.clear()
        ContainerHelper.loadAllItems(input, inputs)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        ContainerHelper.saveAllItems(output, inputs)
    }

    companion object {
        const val INPUT_SLOTS = 4
        const val RESULT = INPUT_SLOTS
        const val SLOT_COUNT = INPUT_SLOTS + 1

        private val INPUT_SLOT_INDICES = IntArray(INPUT_SLOTS) { it }

        /** A crafter's: where a thrown result starts, and how true it flies. */
        private const val OUT_OF_THE_FRONT = 0.7
        private const val THROWN_ACCURACY = 6

        private const val VOLUME = 0.8f
        private const val PITCH = 0.6f
    }
}
