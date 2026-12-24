package co.voik.agesandtheart.locomotion.body

import org.slf4j.LoggerFactory
import net.minecraft.util.ProblemReporter
import net.minecraft.world.level.storage.TagValueInput
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.core.HolderLookup
import co.voik.agesandtheart.Constants
import co.voik.agesandtheart.locomotion.GuyWireHookBlockEntity
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.TrackAnchorBlockEntity
import co.voik.agesandtheart.locomotion.TurntableBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtOps
import net.minecraft.resources.Identifier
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
    private val LOG = LoggerFactory.getLogger(CarriedBlocks::class.java)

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

    /** The block entity of [state] at [position] holding [data] as [dataAt] gives it, which does not name its type; null where it has none or cannot be made. */
    fun blockEntityOf(state: BlockState, data: CompoundTag, position: BlockPos, registries: HolderLookup.Provider): BlockEntity? = try {
        (state.block as? EntityBlock)?.newBlockEntity(position, state)
            ?.also { it.loadWithComponents(TagValueInput.create(ProblemReporter.DISCARDING, registries, data)) }
    } catch (failure: RuntimeException) {
        LOG.warn("What a car's {} held could not be read", state.block, failure)
        null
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
        val blockEntity = data?.let { blockEntityOf(state, it, position, level.registryAccess()) }
        val tool = by?.mainHandItem ?: ItemStack.EMPTY
        val drops = Block.getDrops(state, level, position, blockEntity, by, tool)
        drops.forEach { Block.popResource(level, position, it) }
        state.spawnAfterBreak(level, position, tool, true)
        spillHeld(blockEntity, data, drops, position, level)
    }

    /**
     * What [blockEntity], loaded from [data], held, dropped at [position] as breaking it in place would. Vanilla's blocks and
     * ours drop it themselves. Another mod's own code is not run, since it may reach for blocks about it in the world: it
     * drops a container's slots, or the stacks saved as its `Inventory`, as Create's item vault saves them, unless what the
     * block itself dropped, [drops], carries its contents.
     */
    fun spillHeld(blockEntity: BlockEntity?, data: CompoundTag?, drops: List<ItemStack>, position: BlockPos, level: ServerLevel) {
        // A wire is kept by the hooks at both its ends, and each would drop its spools.
        if (blockEntity == null || blockEntity is GuyWireHookBlockEntity) return
        if (isVanillasOrOurs(blockEntity)) {
            blockEntity.setLevel(level)
            blockEntity.preRemoveSideEffects(position, blockEntity.blockState)
            return
        }
        if (drops.any(::carriesContents)) return
        if (blockEntity is Container) return Containers.dropContents(level, position, blockEntity)
        if (data != null) storedStacks(data, level).forEach { Block.popResource(level, position, it) }
    }

    private fun isVanillasOrOurs(blockEntity: BlockEntity): Boolean {
        val namespace = BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(blockEntity.type)?.namespace ?: return false
        return namespace == Identifier.DEFAULT_NAMESPACE || namespace.startsWith(Constants.MOD_ID)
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
        stack.get(DataComponents.CONTAINER)?.nonEmptyItems()?.any() == true || stack.has(DataComponents.BUNDLE_CONTENTS) || stack.has(DataComponents.BLOCK_ENTITY_DATA)

    private fun carriedAt(level: BlockGetter, position: BlockPos): BlockState? = (level.getBlockEntity(position) as? TrackAnchorBlockEntity)?.carried
}
