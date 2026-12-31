package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.BogeyBlock
import co.voik.agesandtheart.locomotion.body.CarriedBlocks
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
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.util.StringRepresentable
import io.netty.buffer.ByteBuf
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
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.StopSettings
import net.minecraft.core.component.DataComponentGetter
import net.minecraft.core.component.DataComponentMap
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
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
 * an anchor sees its block or can pick it out to work it.
 */
open class TrackAnchorBlock(properties: Properties) : BaseEntityBlock(properties) {

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = TrackAnchorBlockEntity(pos, state)

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.INVISIBLE

    /** Its own block to a player shown it; otherwise the car's block it carries, if any, and else nothing. */
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val player = (context as? EntityCollisionContext)?.entity as? Player
        if (player != null && isShownTo(player, state, pos)) return SHAPE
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

    /** A player breaking it is given back a track item for each span it ends, as those go with it. */
    override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
        if (level is ServerLevel && !player.preventsBlockDrops()) TrackSpent.dropForSpansAt(level, pos, Tracks.of(level).network)
        return super.playerWillDestroy(level, pos, state, player)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillAnAnchor = holdsTrack(level.getBlockState(pos))
        if (!isStillAnAnchor) Tracks.of(level).removeAnchor(pos, level)
    }

    /**
     * A turntable used on an anchor makes it a turntable's pivot, where it ends a straight span as a deck's half; a turntable's
     * pivot is not made anything else. Track and the track wrench used on any anchor are left to the item, so that laying to a
     * switch or a spinner never throws or sets it.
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
        return when {
            stack.item is TrackItem || stack.item is TrackWrenchItem -> InteractionResult.PASS
            state.block is TurntableBlock -> super.useItemOn(stack, state, level, pos, player, hand, hit)
            stack.`is`(LocomotionContent.TURNTABLE) -> placedATurntable(stack, level, pos, player, isSuspended = false)
            stack.`is`(LocomotionContent.SUSPENDED_TURNTABLE) -> placedATurntable(stack, level, pos, player, isSuspended = true)
            else -> super.useItemOn(stack, state, level, pos, player, hand, hit)
        }
    }

    /** A bogey it carries used as one standing by itself is. */
    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val carriesABogey = BogeyBlock.mountingOf(CarriedBlocks.stateAt(level, pos)) != null
        return if (carriesABogey) OfferRescuePayload.offerAt(player, pos) else super.useWithoutItem(state, level, pos, player, hit)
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
            TrackItem.tellOf(player, refusal.key)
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

        /** Whether [state] holds track: an anchor, or a dock. */
        fun holdsTrack(state: BlockState): Boolean = state.block is TrackAnchorBlock

        private fun carriedAt(level: BlockGetter, pos: BlockPos): BlockState? = (level.getBlockEntity(pos) as? TrackAnchorBlockEntity)?.carried

        /**
         * Whether [player] is shown the anchor [state] at [pos]: holding what works every anchor, or a turntable where one could
         * go over it, or a name tag to name a dock, or with the track view on.
         */
        fun isShownTo(player: Player, state: BlockState, pos: BlockPos): Boolean {
            val isNamingADock = SettableAnchorBlock.isADock(state) && InteractionHand.entries.any { player.getItemInHand(it).`is`(Items.NAME_TAG) }
            val hasTheViewOn = player.level().isClientSide && TrackView.isToggledOn
            val isWhereAHeldTurntableGoes = holdsATurntable(player) && networkSeenBy(player).takesATurntable(pos)
            return holdsWhatWorksEveryAnchor(player) || isWhereAHeldTurntableGoes || isNamingADock || hasTheViewOn
        }

        private fun networkSeenBy(player: Player): TrackNetwork {
            val level = player.level()
            return if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        }

        private fun holdsWhatWorksEveryAnchor(player: Player): Boolean = InteractionHand.entries.any { hand ->
            val item = player.getItemInHand(hand).item
            item is TrackItem || item is TrackWrenchItem || item == LocomotionContent.TRACK_ANCHOR
        }

        private fun holdsATurntable(player: Player): Boolean = InteractionHand.entries.any { hand ->
            val item = player.getItemInHand(hand).item
            item == LocomotionContent.TURNTABLE || item == LocomotionContent.SUSPENDED_TURNTABLE
        }

        /** Whether [player] holds what works anchors, and so is shown them: track, the track wrench, an anchor or a turntable. */
        fun isLookingForAnchors(player: Player): Boolean = holdsWhatWorksEveryAnchor(player) || holdsATurntable(player)
    }
}

/** What an anchor is to the cars on its track: only an anchor, a dock they stop at, or a holding dock they may wait at. */
enum class AnchorKind(private val key: String) : StringRepresentable {
    PLAIN("plain"),
    DOCK("station"),
    HOLDING_DOCK("holding_point"),
    ;

    override fun getSerializedName(): String = key

    companion object {
        val STREAM_CODEC: StreamCodec<ByteBuf, AnchorKind> = ByteBufCodecs.idMapper({ entries[it] }, AnchorKind::ordinal)

        /** The kind of the anchor [state] is; null for one that is something else of its own, as a turntable's pivot, or no anchor. */
        fun of(state: BlockState): AnchorKind? = when (val block = state.block) {
            is SettableAnchorBlock -> state.getValue(SettableAnchorBlock.KIND)
            is OldStopBlock -> block.kind
            else -> null
        }
    }
}

/**
 * The anchor track is laid to, whose [KIND] is set on its screen. A dock is where a car stops and lets its riders out, on the
 * side [FACING] says: toward whoever made it one, who stood on the platform. It is a stop, named and with the doors that open
 * there set on its screen; it is also named by a name tag used on it. A comparator reads it full while a car stands at it, and
 * powered, it holds that car there. A holding dock is where a car may wait for its way to clear, out of the way of others: no
 * stop, letting no one out. A car whose way is booked goes to one to wait nearer where it is going, and a car making way goes
 * to one first.
 */
class SettableAnchorBlock(properties: Properties) : TrackAnchorBlock(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(KIND, AnchorKind.PLAIN).setValue(FACING, Direction.NORTH))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(KIND, FACING)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = state.rotate(mirror.getRotation(state.getValue(FACING)))

    /** One made from the block a dock or a holding dock once was keeps all that held. */
    override fun shouldChangedStateKeepBlockEntity(oldState: BlockState): Boolean = oldState.block is OldStopBlock

    /**
     * Makes it known to the track as the kind it is now, and no longer as the kind it was. One made a dock remembers the ground
     * about it, which is never part of a car made here.
     */
    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level !is ServerLevel) return
        val was = AnchorKind.of(oldState)
        val now = state.getValue(KIND)
        if (was == now) return
        if (was != null) noLongerA(was, pos, level)
        when (now) {
            AnchorKind.PLAIN -> Unit
            AnchorKind.DOCK -> {
                GroundAtDocks.of(level).remember(pos, level, except = RailLines.of(level).cellsStandingAsBlocks(level))
                val stop = (level.getBlockEntity(pos) as? TrackAnchorBlockEntity)?.stop ?: StopSettings.PLAIN
                Tracks.of(level).learnOfDock(pos, stop)
            }
            AnchorKind.HOLDING_DOCK -> Tracks.of(level).addHoldingDock(pos, level)
        }
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        noLongerA(state.getValue(KIND), pos, level)
    }

    private fun noLongerA(kind: AnchorKind, pos: BlockPos, level: ServerLevel) {
        when (kind) {
            AnchorKind.PLAIN -> Unit
            AnchorKind.DOCK -> {
                GroundAtDocks.of(level).forget(pos)
                Tracks.of(level).removeStop(pos, level)
            }
            AnchorKind.HOLDING_DOCK -> Tracks.of(level).removeHoldingDock(pos, level)
        }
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
        val name = stack.get(DataComponents.CUSTOM_NAME)
        val isNamingADock = isADock(state) && stack.`is`(Items.NAME_TAG) && name != null
        if (!isNamingADock || name == null) return super.useItemOn(stack, state, level, pos, player, hand, hit)
        if (level is ServerLevel) {
            Docks.setStop(level, pos, Tracks.of(level).network.stopAt(pos).copy(name = name.string))
            stack.consume(1, player)
        }
        return InteractionResult.SUCCESS
    }

    override fun hasAnalogOutputSignal(state: BlockState): Boolean = isADock(state)

    /** Full while a car stands at it, as a comparator reads it. */
    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos, direction: Direction): Int {
        val isStoodAt = isADock(state) && level is ServerLevel && RailLines.of(level).isStoodAt(pos)
        return if (isStoodAt) FULL_SIGNAL else 0
    }

    companion object {
        private const val FULL_SIGNAL = 15

        val KIND: EnumProperty<AnchorKind> = EnumProperty.create("kind", AnchorKind::class.java)
        val FACING: EnumProperty<Direction> = BlockStateProperties.HORIZONTAL_FACING

        fun isADock(state: BlockState): Boolean = AnchorKind.of(state) == AnchorKind.DOCK

        /** The way riders get out of a car at [state], if it is a dock. */
        fun exitSideOf(state: BlockState): Direction? = if (isADock(state)) state.getValue(FACING) else null

        /** An anchor of [kind], a dock letting riders out toward [facing]. */
        fun stateOf(kind: AnchorKind, facing: Direction = Direction.NORTH): BlockState =
            LocomotionContent.TRACK_ANCHOR_BLOCK.defaultBlockState().setValue(KIND, kind).setValue(FACING, facing)
    }
}

/**
 * The block of its own a dock or a holding dock was in worlds saved before they were kinds of anchor. Each met is made the anchor
 * it stands for the next tick ([Tracks.renewOldStops]), and counts as that until then.
 */
class OldStopBlock(properties: Properties, val kind: AnchorKind) : TrackAnchorBlock(properties) {

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(SettableAnchorBlock.FACING)
    }

    /** The anchor [state] stands for. */
    fun renewed(state: BlockState): BlockState = SettableAnchorBlock.stateOf(kind, state.getValue(SettableAnchorBlock.FACING))
}

/**
 * The anchor a turntable pivots about, made from one by using a turntable on it ([Tracks.placeTurntable]), and from one
 * carried from above where [isSuspended]. Its block can always be picked out, though nothing collides with it. How its parts
 * look is set by hand ([HandLooks]).
 */
class TurntableBlock(properties: Properties, val isSuspended: Boolean) : TrackAnchorBlock(properties) {

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = PIVOT_SHAPE

    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = Shapes.empty()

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
        if (level !is ServerLevel) return
        if (SettableAnchorBlock.isADock(blockState)) Tracks.of(level).learnOfDock(blockPos, stop)
        if (blockState.block is OldStopBlock) Tracks.of(level).metOldStop(blockPos)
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
        val shown = carriedData?.let { CarriedBlocks.blockEntityOf(state, it, blockPos, registries) }?.getUpdateTag(registries)
        shown?.let { output.store(CARRIED_SHOWN, CompoundTag.CODEC, it) }
        return output.buildResult()
    }

    override fun applyImplicitComponents(components: DataComponentGetter) {
        super.applyImplicitComponents(components)
        val name = components.get(DataComponents.CUSTOM_NAME)?.string
        stop = StopSettings(name, components.get(LocomotionContent.STOP_DOORS) ?: StopSettings.ALL_DOORS)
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
