package co.voik.agesandtheart.age.phenomena

import co.voik.agesandtheart.worldgen.feature.ImpactCrater
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.WorldGenLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB

/**
 * How a meteor's crater is cut: what it breaks drops, gathered into stacks as a blast gathers its own, and what a blast
 * of its strength could not break stands where it is.
 *
 * **A storm's drops are held to what a client can draw** ([letFall]): what it breaks tops up the piles already lying
 * near before any new one is dropped, and only a few new piles of the bulk of it are, as a tornado drops only some of
 * what it cannot hold; what it broke little of always falls.
 *
 * **A storm's craters remember the ground the storm found** ([footprint], from [StormFootprints]): a rim is raised only
 * from it and debris laid only on ground no crater of the storm has moved, so the first bodies make whole craters and
 * the rest dig them out into one basin, its rims standing round the outside.
 */
class MeteorCarving(
    private val level: ServerLevel,
    blast: Float,
    private val footprint: MutableMap<Long, Int>? = null,
) : ImpactCrater.Carving {

    override val flags: Int = Block.UPDATE_ALL

    private val gathered = mutableListOf<ItemStack>()

    /** The hardest block a blast of this strength breaks point-blank, from the explosion's own falloff. */
    private val breaksUpTo: Float = blast * STRONGEST_RAY / STEP - RESISTANCE_PADDING

    override fun set(level: WorldGenLevel, at: BlockPos, state: BlockState) {
        val was = this.level.getBlockState(at)
        if (was == state || !breaks(was, at)) return
        val isSomethingToDrop = !was.isAir && was.block !is LiquidBlock
        if (isSomethingToDrop) gather(was, at)
        this.level.setBlock(at, state, flags)
    }

    override fun groundBefore(x: Int, z: Int, now: Int): Int =
        footprint?.getOrPut(StormFootprints.columnOf(x, z)) { now } ?: now

    override fun laysEjectaOn(x: Int, z: Int): Boolean =
        footprint == null || StormFootprints.columnOf(x, z) !in footprint

    /**
     * Everything it broke, let fall at [at]: first onto the piles of it already lying near, then as new piles. A kind it
     * broke no more than a pile of always falls; of the bulk, only [MOST_BULK_A_CRATER] new piles do, and fewer once
     * [MOST_LYING_AROUND] lie near, past which only [OVERFLOW_DROP_CHANCE] of them are.
     */
    fun letFall(at: BlockPos) {
        val lying = level.getEntitiesOfClass(ItemEntity::class.java, AABB(at).inflate(LYING_WITHIN)) { it.isAlive }
        val pilesOfEachKind = gathered.groupingBy { it.item }.eachCount()
        var piles = lying.size
        var bulkDropped = 0
        for (stack in gathered) {
            topUp(lying, stack)
            if (stack.isEmpty) continue
            val isBulk = (pilesOfEachKind[stack.item] ?: 0) > 1
            if (isBulk) {
                val isCrowded = piles >= MOST_LYING_AROUND || bulkDropped >= MOST_BULK_A_CRATER
                if (isCrowded && level.random.nextFloat() >= OVERFLOW_DROP_CHANCE) continue
                bulkDropped++
            }
            Block.popResource(level, at, stack)
            piles++
        }
        gathered.clear()
    }

    /** [stack] added to the piles of the same in [lying] that have room, as far as it goes. */
    private fun topUp(lying: List<ItemEntity>, stack: ItemStack) {
        for (pile in lying) {
            if (stack.isEmpty) return
            if (!hasRoomFor(pile.item, stack)) continue
            pile.setItem(ItemEntity.merge(pile.item, stack, stack.maxStackSize))
        }
    }

    // NeoForge deprecates this for an extension of its own, which common cannot call.
    @Suppress("DEPRECATION")
    private fun breaks(state: BlockState, at: BlockPos): Boolean {
        if (state.block is LiquidBlock) return true
        val isUnbreakable = state.getDestroySpeed(level, at) < 0.0f
        return !isUnbreakable && state.block.explosionResistance <= breaksUpTo
    }

    private fun gather(state: BlockState, at: BlockPos) {
        val blockEntity = if (state.hasBlockEntity()) level.getBlockEntity(at) else null
        Block.getDrops(state, level, at, blockEntity).forEach(::mergeIn)
        state.spawnAfterBreak(level, at, ItemStack.EMPTY, true)
    }

    private fun mergeIn(stack: ItemStack) {
        for ((index, held) in gathered.withIndex()) {
            if (!hasRoomFor(held, stack)) continue
            gathered[index] = ItemEntity.merge(held, stack, held.maxStackSize)
            if (stack.isEmpty) return
        }
        gathered.add(stack)
    }

    /** Whether [pile] is of the same as [stack] and has room for some of it; vanilla's own test wants room for all. */
    private fun hasRoomFor(pile: ItemStack, stack: ItemStack): Boolean =
        pile.count < pile.maxStackSize && ItemStack.isSameItemSameComponents(pile, stack)

    private companion object {
        /** How much stronger than its power a blast's strongest ray starts. */
        const val STRONGEST_RAY = 1.3f

        /** How long a ray's step is, and the padding added to every block's resistance. */
        const val STEP = 0.3f
        const val RESISTANCE_PADDING = 0.3f

        /** How near a crater the piles it tops up and counts lie, in blocks. */
        const val LYING_WITHIN = 48.0

        /** How many piles may lie about a crater before only some new ones are dropped. */
        const val MOST_LYING_AROUND = 64

        /** How many new piles of the bulk of what it broke a crater may drop before only some are. */
        const val MOST_BULK_A_CRATER = 4

        /** How many of the new piles past [MOST_LYING_AROUND] are dropped, as a tornado's are past what it can hold. */
        const val OVERFLOW_DROP_CHANCE = 0.1f
    }
}
