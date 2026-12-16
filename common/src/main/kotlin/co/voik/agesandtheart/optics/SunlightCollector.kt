package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.AstriteGolem
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape
import kotlin.math.ceil

/**
 * Which of a collector's models: the base and collar the world draws, which never move, or one its renderer moves
 * ([CollectorMotion]): the focuser turned to the output face, the neck turned toward the sun, the centre of the dish
 * tilted on top of it, and one of the dish's leaves.
 */
enum class CollectorPiece(private val serializedName: String) : StringRepresentable {
    BASE("base"),
    FOCUSER("focuser"),
    NECK("neck"),
    CENTRE("centre"),
    LEAF("leaf"),
    ;

    override fun getSerializedName(): String = serializedName
}

/**
 * A sunlight collector: the light of the suns over it ([GatheredSunlight]), sent out of the face away from whoever placed
 * it, into a conduit there or else as a diffuse beam, which is not focused enough to be a laser until an emitter focuses
 * it. Using it pushes its focuser a quarter turn round to the next face, the way the look would turn it, as a book
 * wheel is pushed.
 */
class SunlightCollectorBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PIECE, CollectorPiece.BASE))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, PIECE)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = rotate(state, mirror.getRotation(state.getValue(FACING)))

    /** Facing away from whoever places it, or into a conduit it is put against, wherever it has room to unfold ([CollectorRoom]). */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val hasRoom = CollectorRoom.hasRoomToPlaceAt(context.level, context.clickedPos)
        if (!hasRoom) return null
        return OpticalConduitBlock.turnedToJoin(defaultBlockState().setValue(FACING, context.horizontalDirection), context, FACING)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPE

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult {
        val turnsBack = ReflectorBlock.pushTurnsBack(Direction.Axis.Y, Vec3.atCenterOf(pos), player.eyePosition, hitResult.location)
            ?: return InteractionResult.PASS
        val facing = state.getValue(FACING)
        val turned = if (turnsBack) facing.counterClockWise else facing.clockWise
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(FACING, turned), UPDATE_ALL)
            level.playSound(null, pos, SoundEvents.SPYGLASS_USE, SoundSource.BLOCKS, 1f, 1f)
        }
        return InteractionResult.SUCCESS
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = SunlightCollectorBlockEntity(pos, state)

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, by: LivingEntity?, itemStack: ItemStack) {
        super.setPlacedBy(level, pos, state, by, itemStack)
        (level.getBlockEntity(pos) as? SunlightCollectorBlockEntity)?.placedNow(level)
    }

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) createTickerHelper(type, Optics.COLLECTOR_ENTITY) { tickedIn, _, _, collector ->
            OpticPorts.fizzleAt(tickedIn, collector.path, tickedIn.random)
        }
        else createTickerHelper(type, Optics.COLLECTOR_ENTITY) { tickedIn, _, _, collector -> collector.tick(tickedIn as ServerLevel) }

    companion object {
        /** The face its light leaves by. */
        val FACING: EnumProperty<Direction> = HorizontalDirectionalBlock.FACING
        val PIECE: EnumProperty<CollectorPiece> = EnumProperty.create("piece", CollectorPiece::class.java)

        private val SHAPE: VoxelShape = box(0.0, 0.0, 0.0, 16.0, 10.0, 16.0)
    }
}

class SunlightCollectorBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Optics.COLLECTOR_ENTITY, pos, state), ShinesABeam, CarriesLight, RemembersForLight {

    override var path: BeamPath = BeamPath.DARK
        private set

    override var carried: CarriedLight? = null
        private set

    /** The client's record of its focuser turning and its dish unfolding. Never saved. */
    val motion = CollectorMotion()

    /** The game time it was placed at, sent to clients so they show it unfolding; never saved. */
    private var placedAtGameTime = NEVER_PLACED

    /**
     * Whether its dish is open, as the server decides: room to unfold ([CollectorRoom]) and sunlight to gather. Its
     * clients unfold and fold the dish by it. Sent to them; never saved.
     */
    var isOpen = false
        private set

    /**
     * How far its dish has unfolded, in ticks, run on the server as its clients show it ([CollectorMotion]): on while it
     * is open and back while it is not. Unknown until its first tick, and again after any it was too far off to have, when
     * one with sunlight to gather is taken to have unfolded.
     */
    private var unfoldedTicks = UNFOLDED_UNKNOWN
    private var lastUnfoldedAt = NEVER_PLACED

    /** Whether it gives light: open, and unfolded all the way, so none is given while it unfolds or folds. */
    private val isUnfolded: Boolean get() = isOpen && unfoldedTicks >= UNFOLDING_TICKS

    fun placedNow(level: Level) {
        placedAtGameTime = level.gameTime
        lastUnfoldedAt = level.gameTime
        unfoldedTicks = 0
        if (level is ServerLevel) level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    private var roomCheckedAtGameTime = NEVER_CHECKED
    private var hadRoom = true

    /** Whether it has room and open sky, and whether rain falls on it, as last looked at, or null before its first look. */
    private var seesTheSky: Boolean? = null
    private var isRainedOn: Boolean? = null

    override fun addTo(remembered: RememberedOptic): RememberedOptic = remembered.copy(
        seesTheSky = seesTheSky ?: remembered.seesTheSky,
        isRainedOn = isRainedOn ?: remembered.isRainedOn,
    )

    /** Whether nothing stands where its dish may sweep ([CollectorRoom]), looked at once a second. */
    fun hasRoomNow(level: Level): Boolean {
        val isFirstLook = roomCheckedAtGameTime == NEVER_CHECKED
        val isDue = level.gameTime - roomCheckedAtGameTime >= ROOM_CHECK_TICKS
        if (isFirstLook || isDue) {
            roomCheckedAtGameTime = level.gameTime
            hadRoom = CollectorRoom.isClearAround(level, worldPosition)
            seesTheSky = hadRoom && GatheredSunlight.seesTheSky(level, worldPosition)
            isRainedOn = GatheredSunlight.isRainedOn(level, worldPosition.above())
        }
        return hadRoom
    }

    fun wasJustPlaced(gameTime: Long): Boolean {
        val hasBeenPlaced = placedAtGameTime != NEVER_PLACED
        return hasBeenPlaced && gameTime - placedAtGameTime in 0..JUST_PLACED_TICKS
    }

    /** What it gathers from the sky now, or null; nothing until its dish has unfolded, nor once it starts to fold. */
    fun gathered(level: Level): Light? = if (isUnfolded) GatheredSunlight.at(level, worldPosition) else null

    fun tick(level: ServerLevel) {
        LevelLight.of(level).ticked(level, worldPosition)
        val fromTheSky = if (hasRoomNow(level)) GatheredSunlight.at(level, worldPosition) else null
        unfold(level, shouldBeOpen = fromTheSky != null)
        val facing = blockState.getValue(SunlightCollectorBlock.FACING)
        val feedsAConduit = level.getBlockState(worldPosition.relative(facing)).block is OpticalConduitBlock
        val light = fromTheSky.takeIf { isUnfolded }
        val traced = if (light == null || feedsAConduit) BeamPath.DARK
        else Beam.trace(level, worldPosition, facing, light, Beam.DIFFUSE_RANGE, diffuse = true)
        Beam.deliver(level, worldPosition, traced)
        Daylight.burnAlong(level, traced.segments)
        AstriteGolem.chargeAlong(level, traced.segments)
        val carriedNow = if (feedsAConduit) LightNetworks.carriedFrom(level, worldPosition) else null
        if (traced.segments == path.segments && carriedNow == carried) return
        path = traced
        carried = carriedNow
        setChanged()
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    /** Opens or closes its dish, telling its clients, and runs its unfolding on a tick. */
    private fun unfold(level: ServerLevel, shouldBeOpen: Boolean) {
        val hasMissedTicks = level.gameTime - 1 > lastUnfoldedAt
        val isFirstTick = unfoldedTicks == UNFOLDED_UNKNOWN || hasMissedTicks
        lastUnfoldedAt = level.gameTime
        unfoldedTicks = when {
            isFirstTick -> if (shouldBeOpen) UNFOLDING_TICKS else 0
            shouldBeOpen -> minOf(unfoldedTicks + 1, UNFOLDING_TICKS)
            else -> maxOf(unfoldedTicks - 1, 0)
        }
        if (shouldBeOpen == isOpen) return
        isOpen = shouldBeOpen
        setChanged()
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        path = BeamPath(input.read(SEGMENTS_KEY, BeamSegment.CODEC.listOf()).orElse(emptyList()), emptyList())
        carried = input.read(CARRIED_KEY, CarriedLight.CODEC).orElse(null)
        placedAtGameTime = input.getLongOr(PLACED_KEY, NEVER_PLACED)
        isOpen = input.getBooleanOr(OPEN_KEY, false)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        if (path.segments.isNotEmpty()) output.store(SEGMENTS_KEY, BeamSegment.CODEC.listOf(), path.segments)
        carried?.let { output.store(CARRIED_KEY, CarriedLight.CODEC, it) }
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag =
        saveCustomOnly(registries).also {
            it.putLong(PLACED_KEY, placedAtGameTime)
            it.putBoolean(OPEN_KEY, isOpen)
        }

    private companion object {
        const val SEGMENTS_KEY = "beam"
        const val CARRIED_KEY = "carried"
        const val PLACED_KEY = "placed_at"
        const val OPEN_KEY = "open"
        const val UNFOLDED_UNKNOWN = -1
        const val TICKS_PER_SECOND = 20

        /** How long its dish takes to unfold, in ticks, as its clients show it. */
        val UNFOLDING_TICKS: Int = ceil(CollectorMotion.UNFOLDING_SECONDS * TICKS_PER_SECOND).toInt()
        const val NEVER_PLACED = Long.MIN_VALUE
        const val NEVER_CHECKED = Long.MIN_VALUE
        const val ROOM_CHECK_TICKS = 20L

        /** How long after it is placed a collector seen for the first time is taken to have just been placed. */
        const val JUST_PLACED_TICKS = 40L
    }
}
