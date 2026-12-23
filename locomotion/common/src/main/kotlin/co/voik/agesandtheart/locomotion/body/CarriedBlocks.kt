package co.voik.agesandtheart.locomotion.body

import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.TurntableBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtOps
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.Containers
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.LevelEvent
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState

/**
 * A car's block standing in an anchor's cell, which the anchor carries and wears as its look while the car stands, since the
 * anchor cannot leave its track: bogeys sit in the track's own cells, where anchors and docks are too.
 */
object CarriedBlocks {
    /** The car's block an anchor at [position] carries, or the block there where there is no anchor. */
    fun stateAt(level: BlockGetter, position: BlockPos): BlockState = carriedAt(level, position) ?: level.getBlockState(position)

    /**
     * The block at [position] that may be a car's: the one an anchor there carries, nothing for an anchor carrying none, and
     * otherwise the block there.
     */
    fun carsStateAt(level: BlockGetter, position: BlockPos): BlockState? {
        val state = level.getBlockState(position)
        if (!TrackAnchorBlock.holdsTrack(state)) return state
        return carriedAt(level, position)
    }

    /** What the block a car has at [position] held: the carried block's, for an anchor, and otherwise the block entity's own. */
    fun dataAt(level: ServerLevel, position: BlockPos): CompoundTag? {
        val anchor = level.getBlockEntity(position) as? TrackAnchorBlockEntity ?: return level.getBlockEntity(position)?.saveWithoutMetadata(level.registryAccess())
        return anchor.carriedData
    }

    /** Whether a car's block may be put at [position] by carrying it: an anchor carrying none that is not a turntable's pivot. */
    fun mayCarryAt(level: BlockGetter, position: BlockPos): Boolean {
        val state = level.getBlockState(position)
        val isAnAnchor = TrackAnchorBlock.holdsTrack(state) && state.block !is TurntableBlock
        return isAnAnchor && carriedAt(level, position) == null
    }

    fun isCarriedAt(level: BlockGetter, position: BlockPos): Boolean = carriedAt(level, position) != null

    /** Puts [state], having held [data], in the anchor at [position] to carry. */
    fun carry(level: Level, position: BlockPos, state: BlockState, data: CompoundTag?) {
        (level.getBlockEntity(position) as? TrackAnchorBlockEntity)?.carry(state, data)
    }

    /** Takes the car's block the anchor at [position] carries out of it, with what it held. */
    fun letGo(level: Level, position: BlockPos): Pair<BlockState, CompoundTag?>? =
        (level.getBlockEntity(position) as? TrackAnchorBlockEntity)?.letGo()

    /**
     * A player breaking an anchor at [position] that carries a car's block breaks that block alone, as if it stood there, and
     * leaves the anchor; true where that is what happened, so the loader's own breaking is called off.
     */
    fun brokeTheCarried(level: Level, position: BlockPos, player: Player): Boolean {
        if (level !is ServerLevel) return false
        val (state, data) = letGo(level, position) ?: return false
        level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, position, Block.getId(state))
        if (!player.preventsBlockDrops()) drop(state, data, position, level, by = player)
        WideBogeyBlock.partnerGoesWith(state, position, level)
        return true
    }

    /** [state], having held [data], dropped at [position] as if broken there, by [by] if anyone, with what it held. */
    fun drop(state: BlockState, data: CompoundTag?, position: BlockPos, level: ServerLevel, by: Player?) {
        val blockEntity = data?.let { BlockEntity.loadStatic(position, state, it, level.registryAccess()) }
        val tool = by?.mainHandItem ?: ItemStack.EMPTY
        val drops = Block.getDrops(state, level, position, blockEntity, by, tool)
        drops.forEach { Block.popResource(level, position, it) }
        state.spawnAfterBreak(level, position, tool, true)
        spillHeld(blockEntity, data, drops, position, level)
    }

    /**
     * What [blockEntity], loaded from [data], held, dropped at [position] as breaking it in place would: a vanilla container's
     * slots, but a shulker box's, which it keeps; and otherwise the stacks a mod's storage saves as its `Inventory`, as
     * Create's item vault does, unless what the block itself dropped, [drops], carries its contents.
     */
    fun spillHeld(blockEntity: BlockEntity?, data: CompoundTag?, drops: List<ItemStack>, position: BlockPos, level: ServerLevel) {
        if (blockEntity is Container) {
            if (blockEntity !is ShulkerBoxBlockEntity) Containers.dropContents(level, position, blockEntity)
            return
        }
        if (data == null || drops.any(::carriesContents)) return
        storedStacks(data, level).forEach { Block.popResource(level, position, it) }
    }

    private const val INVENTORY = "Inventory"
    private const val ITEMS = "Items"

    /** The stacks [data] saves as its `Inventory`: a list of them, or a handler's `Items` within it. */
    private fun storedStacks(data: CompoundTag, level: ServerLevel): List<ItemStack> {
        val inventory = data.get(INVENTORY)
        val stacks = when (inventory) {
            is ListTag -> inventory.toList()
            is CompoundTag -> inventory.getListOrEmpty(ITEMS).toList()
            else -> emptyList()
        }
        val ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE)
        return stacks.mapNotNull { ItemStack.CODEC.parse(ops, it).result().orElse(null) }.filterNot { it.isEmpty }
    }

    /** Whether [stack] carries a block's contents with it, as a shulker box or a block saved whole does. */
    private fun carriesContents(stack: ItemStack): Boolean =
        stack.has(DataComponents.CONTAINER) || stack.has(DataComponents.BUNDLE_CONTENTS) || stack.has(DataComponents.BLOCK_ENTITY_DATA)

    private fun carriedAt(level: BlockGetter, position: BlockPos): BlockState? = (level.getBlockEntity(position) as? TrackAnchorBlockEntity)?.carried
}
