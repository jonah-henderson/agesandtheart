package co.voik.agesandtheart.locomotion

import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.util.ProblemReporter
import net.minecraft.world.level.storage.TagValueOutput
import net.minecraft.sounds.SoundSource
import net.minecraft.core.Direction
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import co.voik.agesandtheart.locomotion.body.GroundAtDocks
import co.voik.agesandtheart.locomotion.track.StopSettings
import co.voik.agesandtheart.platform.Services
import net.minecraft.core.component.DataComponentGetter
import net.minecraft.core.component.DataComponentMap
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.SimpleMenuProvider
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.EntityCollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * Where track is held. Placed anywhere a block may be; its spans are kept in [Tracks], which hears of it being placed and
 * taken away however that happens. It is drawn by its renderer, as a clamp on its track, and only a player holding track or
 * an anchor sees its block or can pick it out to work it. Used with an anchor in hand, it opens its screen, which shows a car
 * standing there; a dock's own screen does the same.
 */
open class TrackAnchorBlock(properties: Properties) : BaseEntityBlock(properties) {

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = TrackAnchorBlockEntity(pos, state)

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.INVISIBLE

    /** Its own block to a player shown it; otherwise the car's block it carries, if any, and else nothing. */
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val player = (context as? EntityCollisionContext)?.entity as? Player
        if (player != null && isShownTo(player, state)) return SHAPE
        return carriedAt(level, pos)?.getShape(level, pos, context) ?: Shapes.empty()
    }

    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        carriedAt(level, pos)?.getCollisionShape(level, pos, context) ?: Shapes.empty()

    /** Mined as the car's block it carries, which is all mining it takes. */
    override fun getDestroyProgress(state: BlockState, player: Player, level: BlockGetter, pos: BlockPos): Float =
        carriedAt(level, pos)?.getDestroyProgress(player, level, pos) ?: super.getDestroyProgress(state, player, level, pos)

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) Tracks.of(level).addAnchor(pos, level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillAnAnchor = holdsTrack(level.getBlockState(pos))
        if (!isStillAnAnchor) Tracks.of(level).removeAnchor(pos, level)
    }

    /**
     * A dock used on an anchor that is not one makes it a dock, its track kept, its platform toward whoever used it; a holding
     * dock used on a plain anchor makes it a holding dock; and a turntable used on one makes it a turntable's pivot, where it
     * ends a straight span as a deck's half. A turntable's pivot is not made anything else, and track used on it is left to
     * the track, which says it takes none.
     */
    override fun useItemOn(
        stack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hit: BlockHitResult,
    ): InteractionResult {
        if (stack.`is`(LocomotionContent.TRACK_ANCHOR)) {
            if (level is ServerLevel && player is ServerPlayer) {
                val shown = if (state.block is DockBlock) EditStopPayload(pos, Tracks.of(level).network.stopAt(pos)) else ShowCarPayload(pos)
                Services.NETWORK.sendToPlayer(player, shown)
            }
            return InteractionResult.SUCCESS
        }
        val made = when {
            state.block is TurntableBlock && stack.item is TrackItem -> return InteractionResult.PASS
            state.block is TurntableBlock -> return super.useItemOn(stack, state, level, pos, player, hand, hit)
            stack.`is`(LocomotionContent.DOCK) && state.block !is DockBlock ->
                LocomotionContent.DOCK_BLOCK.defaultBlockState().setValue(DockBlock.FACING, player.direction.opposite)
            stack.`is`(LocomotionContent.HOLDING_DOCK) && state.block === LocomotionContent.TRACK_ANCHOR_BLOCK ->
                LocomotionContent.HOLDING_DOCK_BLOCK.defaultBlockState()
            stack.`is`(LocomotionContent.TURNTABLE) -> return placedATurntable(stack, level, pos, player, isSuspended = false)
            stack.`is`(LocomotionContent.SUSPENDED_TURNTABLE) -> return placedATurntable(stack, level, pos, player, isSuspended = true)
            else -> return super.useItemOn(stack, state, level, pos, player, hand, hit)
        }
        if (level is ServerLevel) {
            level.setBlock(pos, made, UPDATE_ALL)
            made.block.setPlacedBy(level, pos, made, player, stack)
            val sound = made.soundType
            level.playSound(null, pos, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * PLACED_PITCH)
            stack.consume(1, player)
        }
        return InteractionResult.SUCCESS
    }

    /**
     * A turntable placed over the anchor at [pos] from [stack], carried from above where [isSuspended], where it ends a straight
     * span; the player told why not otherwise.
     */
    private fun placedATurntable(stack: ItemStack, level: Level, pos: BlockPos, player: Player, isSuspended: Boolean): InteractionResult {
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val tracks = Tracks.of(level)
        val refusal = tracks.turntableRefusal(pos)
        if (refusal != null) {
            (player as? ServerPlayer)?.sendOverlayMessage(TrackItem.message(refusal.key))
            return InteractionResult.FAIL
        }
        val made = (if (isSuspended) LocomotionContent.SUSPENDED_TURNTABLE_BLOCK else LocomotionContent.TURNTABLE_BLOCK).defaultBlockState()
        level.setBlock(pos, made, UPDATE_ALL)
        tracks.placeTurntable(pos, isSuspended, level)
        val sound = made.soundType
        level.playSound(null, pos, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * TURNTABLE_PITCH)
        stack.consume(1, player)
        return InteractionResult.SUCCESS
    }

    companion object {
        private val SHAPE: VoxelShape = box(5.0, 5.0, 5.0, 11.0, 11.0, 11.0)
        private const val TURNTABLE_PITCH = 0.6f
        private const val PLACED_PITCH = 0.8f

        /** Whether [state] holds track: an anchor, or a dock. */
        fun holdsTrack(state: BlockState): Boolean = state.block is TrackAnchorBlock

        private fun carriedAt(level: BlockGetter, pos: BlockPos): BlockState? = (level.getBlockEntity(pos) as? TrackAnchorBlockEntity)?.carried

        /** Whether [player] is shown the anchor at [state]: holding what works anchors, or a name tag to name a dock. */
        fun isShownTo(player: Player, state: BlockState): Boolean {
            val isNamingADock = state.block is DockBlock && InteractionHand.entries.any { player.getItemInHand(it).`is`(Items.NAME_TAG) }
            return isLookingForAnchors(player) || isNamingADock
        }

        /** Whether [player] holds what works anchors, and so is shown them: track, a transfer, an anchor, a dock, a holding dock or a turntable. */
        fun isLookingForAnchors(player: Player): Boolean = InteractionHand.entries.any { hand ->
            val item = player.getItemInHand(hand).item
            item is TrackItem || item is TransferItem || item == LocomotionContent.TRACK_ANCHOR || item == LocomotionContent.DOCK ||
                item == LocomotionContent.HOLDING_DOCK || item == LocomotionContent.TURNTABLE || item == LocomotionContent.SUSPENDED_TURNTABLE
        }
    }
}

/**
 * An anchor where a car stops and lets its riders out, on the side [FACING] says: toward whoever placed it, who stood on
 * the platform. It is a stop, named and with the doors that open there set on its own screen, opened by using it with a
 * dock in hand; it is also named by a name tag used on it, and takes both from the dock it was placed from. A comparator
 * reads it full while a car stands at it, and powered, it holds that car there.
 */
class DockBlock(properties: Properties) : TrackAnchorBlock(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = state.rotate(mirror.getRotation(state.getValue(FACING)))

    /**
     * Remembers the ground about it as it is placed, however that happens, which is never part of a car made here; and makes
     * it a stop on the track.
     */
    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        val wasADockAlready = oldState.block is DockBlock
        if (level !is ServerLevel || wasADockAlready) return
        GroundAtDocks.of(level).remember(pos, level, except = RailLines.of(level).cellsStandingAsBlocks(level))
        val stop = (level.getBlockEntity(pos) as? TrackAnchorBlockEntity)?.stop ?: StopSettings.PLAIN
        Tracks.of(level).learnOfDock(pos, stop)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillADock = level.getBlockState(pos).block is DockBlock
        if (isStillADock) return
        GroundAtDocks.of(level).forget(pos)
        Tracks.of(level).removeStop(pos, level)
    }

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        super.setPlacedBy(level, pos, state, placer, stack)
        val name = stack.get(DataComponents.CUSTOM_NAME)?.string
        val doors = stack.get(LocomotionContent.STOP_DOORS) ?: StopSettings.ALL_DOORS
        if (level is ServerLevel) Docks.setStop(level, pos, StopSettings(name, doors))
    }

    override fun useItemOn(
        stack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hit: BlockHitResult,
    ): InteractionResult {
        if (stack.`is`(LocomotionContent.DOCK)) {
            if (level is ServerLevel && player is ServerPlayer) {
                Services.NETWORK.sendToPlayer(player, EditStopPayload(pos, Tracks.of(level).network.stopAt(pos)))
            }
            return InteractionResult.SUCCESS
        }
        val name = stack.get(DataComponents.CUSTOM_NAME)
        if (!stack.`is`(Items.NAME_TAG) || name == null) return super.useItemOn(stack, state, level, pos, player, hand, hit)
        if (level is ServerLevel) {
            Docks.setStop(level, pos, Tracks.of(level).network.stopAt(pos).copy(name = name.string))
            stack.consume(1, player)
            player.sendOverlayMessage(CallButtonBlock.message("stop_named", name))
        }
        return InteractionResult.SUCCESS
    }

    override fun hasAnalogOutputSignal(state: BlockState): Boolean = true

    /** Full while a car stands at it, as a comparator reads it. */
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos, direction: Direction): Int {
        val isStoodAt = level is ServerLevel && RailLines.of(level).isStoodAt(pos)
        return if (isStoodAt) FULL_SIGNAL else 0
    }

    companion object {
        private const val FULL_SIGNAL = 15

        val FACING: EnumProperty<Direction> = BlockStateProperties.HORIZONTAL_FACING

        /** The way riders get out of a car at [state], if it is a dock. */
        fun exitSideOf(state: BlockState): Direction? = if (state.block is DockBlock) state.getValue(FACING) else null
    }
}

/**
 * An anchor where a car may wait for its way to clear, out of the way of others: no stop, letting no one out, and placed on
 * its own or over a plain anchor. A car whose way is booked goes to one to wait nearer where it is going, and a car making
 * way goes to one first.
 */
class HoldingDockBlock(properties: Properties) : TrackAnchorBlock(properties) {

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) Tracks.of(level).addHoldingDock(pos, level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillAHoldingDock = level.getBlockState(pos).block is HoldingDockBlock
        if (!isStillAHoldingDock) Tracks.of(level).removeHoldingDock(pos, level)
    }
}

/**
 * The anchor a turntable pivots about, made from one by using a turntable on it ([Tracks.placeTurntable]), and from one
 * carried from above where [isSuspended]. Its block can always be picked out, though nothing collides with it, and used opens
 * the turntable's screen, whose one slot holds the block its platform is drawn in.
 */
class TurntableBlock(properties: Properties, val isSuspended: Boolean) : TrackAnchorBlock(properties) {

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = PIVOT_SHAPE

    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = Shapes.empty()

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level is ServerLevel) {
            player.openMenu(SimpleMenuProvider({ id, inventory, _ -> TurntableMenu(id, inventory, TurntablePlatform(level, pos)) }, name))
        }
        return InteractionResult.SUCCESS
    }

    /** Its platform's block is dropped with it. */
    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        val platform = Tracks.of(level).network.turntableAt(pos)?.platform
        val isStillATurntable = level.getBlockState(pos).block is TurntableBlock
        if (!isStillATurntable && platform != null) popResource(level, pos, ItemStack(platform))
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
    }

    private companion object {
        val PIVOT_SHAPE: VoxelShape = box(4.0, 4.0, 4.0, 12.0, 12.0, 12.0)
    }
}

/**
 * There so the spans an anchor begins are drawn with it; and a dock's holds what it says of itself as a stop, so a dock
 * broken keeps it on its item. [Tracks] keeps the same, to be read without loading the dock. It also holds the block of a car
 * standing as blocks whose cell is the anchor's, with what that block held, worn as the anchor's look until the car takes it
 * back ([body.CarriedBlocks]); clients are told the block alone.
 */
class TrackAnchorBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.TRACK_ANCHOR_ENTITY, pos, state) {

    var stop: StopSettings = StopSettings.PLAIN
        private set

    /** The car's block standing in the anchor's cell, as it stands in the world. */
    var carried: BlockState? = null
        private set

    /** What [carried]'s block entity held, if it has one. */
    var carriedData: CompoundTag? = null
        private set

    /** On a client, what [carried]'s block entity would tell it of itself, for drawing it. */
    var carriedShown: CompoundTag? = null
        private set

    fun carry(state: BlockState, data: CompoundTag?) {
        carried = state
        carriedData = data
        changedForClients()
    }

    /** Gives back the car's block it carried, and what it held. */
    fun letGo(): Pair<BlockState, CompoundTag?>? {
        val state = carried ?: return null
        val given = state to carriedData
        carried = null
        carriedData = null
        changedForClients()
        return given
    }

    private fun changedForClients() {
        setChanged()
        level?.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    /** What it carries dropped where it is, as that block broken there would drop, should the anchor go first. */
    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        super.preRemoveSideEffects(pos, state)
        val level = level as? ServerLevel ?: return
        val (held, data) = letGo() ?: return
        co.voik.agesandtheart.locomotion.body.CarriedBlocks.drop(held, data, pos, level, by = null)
    }

    fun keep(stop: StopSettings) {
        this.stop = stop
        setChanged()
    }

    /** A dock met as its chunk loads is made known to the track, where it was kept before every dock was. */
    override fun setLevel(level: Level) {
        super.setLevel(level)
        if (level is ServerLevel && blockState.block is DockBlock) Tracks.of(level).learnOfDock(blockPos, stop)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        if (!stop.isPlain) output.store(STOP, StopSettings.CODEC, stop)
        carried?.let { output.store(CARRIED, BlockState.CODEC, it) }
        carriedData?.let { output.store(CARRIED_DATA, CompoundTag.CODEC, it) }
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        stop = input.read(STOP, StopSettings.CODEC).orElse(StopSettings.PLAIN)
        carried = input.read(CARRIED, BlockState.CODEC).orElse(null)
        carriedData = input.read(CARRIED_DATA, CompoundTag.CODEC).orElse(null)
        carriedShown = input.read(CARRIED_SHOWN, CompoundTag.CODEC).orElse(null)
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    /** The block it carries, and what that block's own block entity would tell a client, rather than all it held. */
    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag {
        val output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, registries)
        val state = carried ?: return output.buildResult()
        output.store(CARRIED, BlockState.CODEC, state)
        val shown = carriedData?.let { BlockEntity.loadStatic(blockPos, state, it, registries) }?.getUpdateTag(registries)
        shown?.let { output.store(CARRIED_SHOWN, CompoundTag.CODEC, it) }
        return output.buildResult()
    }

    override fun applyImplicitComponents(components: DataComponentGetter) {
        super.applyImplicitComponents(components)
        val name = components.get(DataComponents.CUSTOM_NAME)?.string
        stop = StopSettings(name, components.get(LocomotionContent.STOP_DOORS) ?: StopSettings.ALL_DOORS, stop.building)
    }

    override fun collectImplicitComponents(components: DataComponentMap.Builder) {
        super.collectImplicitComponents(components)
        stop.name?.let { components.set(DataComponents.CUSTOM_NAME, Component.literal(it)) }
        if (stop.doors != StopSettings.ALL_DOORS) components.set(LocomotionContent.STOP_DOORS, stop.doors)
    }

    override fun removeComponentsFromTag(output: ValueOutput) {
        super.removeComponentsFromTag(output)
        output.discard(STOP)
    }

    private companion object {
        const val STOP = "stop"
        const val CARRIED = "carried"
        const val CARRIED_DATA = "carried_data"
        const val CARRIED_SHOWN = "carried_shown"
    }
}

/** Where a change to what a dock says of itself as a stop goes through, so its block and the track keep the same. */
object Docks {
    /** Sets what the dock at [pos] says of itself, its name tidied and cut short, a blank one taken away. */
    fun setStop(level: ServerLevel, pos: BlockPos, stop: StopSettings) {
        val name = stop.name?.trim()?.take(StopSettings.LONGEST_NAME)?.takeIf(String::isNotEmpty)
        val tidied = stop.copy(name = name)
        (level.getBlockEntity(pos) as? TrackAnchorBlockEntity)?.keep(tidied)
        Tracks.of(level).setStop(pos, tidied, level)
    }
}
