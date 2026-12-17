package co.voik.agesandtheart.optics

import com.mojang.serialization.Codec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.Identifier
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.RandomSource
import net.minecraft.util.datafix.DataFixTypes
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.RenderShape
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.saveddata.SavedData
import net.minecraft.world.level.saveddata.SavedDataType
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * A station for astrite boots (Jonah): a pad between two wings, two blocks tall, that whoever wears them stands inside.
 * Using it opens its screen, where it is named and any other named station its light leads to is chosen, and its wearer is
 * carried there ([LightPulse]) and let out inside that one.
 *
 * Both halves run as plain conduit does ([OpticalConduitBlock.runsLight]), joined to each other and to a conduit at the
 * port on the back of each, and to nothing else. Light, and whoever rides it somewhere else, goes on through.
 */
class LightStationBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(
            stateDefinition.any().setValue(HALF, DoubleBlockHalf.LOWER).setValue(FACING, Direction.NORTH).setValue(LIT, false),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(HALF, FACING, LIT)
    }

    /** Where there is room above for the upper half, open toward whoever places it, or its back to a conduit it is put against. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val above = context.clickedPos.above()
        val hasRoomAbove = above.y < context.level.maxY && context.level.getBlockState(above).canBeReplaced(context)
        if (!hasRoomAbove) return null
        return OpticalConduitBlock.turnedToJoin(defaultBlockState().setValue(FACING, context.horizontalDirection.opposite), context, FACING)
    }

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        level.setBlock(pos.above(), state.setValue(HALF, DoubleBlockHalf.UPPER), UPDATE_ALL)
    }

    /** Either half goes with the other. */
    override fun updateShape(
        state: BlockState,
        level: LevelReader,
        ticks: ScheduledTickAccess,
        pos: BlockPos,
        directionToNeighbour: Direction,
        neighbourPos: BlockPos,
        neighbourState: BlockState,
        random: RandomSource,
    ): BlockState {
        val isTowardTheOtherHalf = directionToNeighbour == towardItsOtherHalf(state)
        val lostIt = isTowardTheOtherHalf && !isItsOtherHalf(state, directionToNeighbour, neighbourState)
        return if (lostIt) Blocks.AIR.defaultBlockState() else state
    }

    /** Broken from above by somebody who takes no drops, the lower half goes without dropping, as a door's does. */
    override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
        val takesNoDrops = player.preventsBlockDrops() || !player.hasCorrectToolForDrops(state)
        val isTheUpperHalf = state.getValue(HALF) == DoubleBlockHalf.UPPER
        if (!level.isClientSide && takesNoDrops && isTheUpperHalf && isItsOtherHalf(state, Direction.DOWN, level.getBlockState(pos.below()))) {
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), UPDATE_ALL or UPDATE_SUPPRESS_DROPS)
        }
        return super.playerWillDestroy(level, pos, state, player)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = rotate(state, mirror.getRotation(state.getValue(FACING)))

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val shapes = if (state.getValue(HALF) == DoubleBlockHalf.LOWER) LOWER_SHAPES else UPPER_SHAPES
        return shapes.getValue(state.getValue(FACING))
    }

    override fun getRenderShape(state: BlockState): RenderShape = RenderShape.MODEL

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity? =
        if (state.getValue(HALF) == DoubleBlockHalf.LOWER) LightStationBlockEntity(pos, state) else null

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) null
        else createTickerHelper(type, Optics.STATION_ENTITY) { tickLevel, _, _, station ->
            (tickLevel as? ServerLevel)?.let(station::tick)
        }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult {
        if (level is ServerLevel && player is ServerPlayer) footAt(level, pos)?.let { LightStations.openFor(player, level, it) }
        return InteractionResult.SUCCESS
    }

    companion object {
        val HALF: EnumProperty<DoubleBlockHalf> = BlockStateProperties.DOUBLE_BLOCK_HALF

        /** The way it opens, its wings to either side. */
        val FACING: EnumProperty<Direction> = HorizontalDirectionalBlock.FACING

        /** Whether light that can be ridden runs through it. */
        val LIT: BooleanProperty = BlockStateProperties.LIT

        /** The side of either half its conduit port is on. */
        fun conduitSide(state: BlockState): Direction = state.getValue(FACING).opposite

        private fun towardItsOtherHalf(state: BlockState): Direction =
            if (state.getValue(HALF) == DoubleBlockHalf.LOWER) Direction.UP else Direction.DOWN

        /** Whether [neighbour], the block [toward] a station's half in [state], is the same station's other half. */
        fun isItsOtherHalf(state: BlockState, toward: Direction, neighbour: BlockState): Boolean =
            state.block is LightStationBlock && neighbour.block is LightStationBlock &&
                toward == towardItsOtherHalf(state) && neighbour.getValue(HALF) != state.getValue(HALF)

        /** Where the lower half is of the station either half of which is at [pos], or null where neither is. */
        fun footAt(level: BlockGetter, pos: BlockPos): BlockPos? {
            val state = level.getBlockState(pos)
            if (state.block !is LightStationBlock) return null
            return if (state.getValue(HALF) == DoubleBlockHalf.LOWER) pos else pos.below()
        }

        /** Where whoever is let out inside the station at [foot] stands. */
        fun insideOf(foot: BlockPos): Vec3 = Vec3(foot.x + MIDDLE, foot.y + PAD_THICKNESS / BLOCK, foot.z + MIDDLE)

        private const val BLOCK = 16.0
        private const val MIDDLE = 0.5
        private const val PAD_THICKNESS = 1.0

        /** What each half has above the pad, as the model: the back, its conduit port, and a wing curving round to either side. */
        private val BACK_AND_WINGS: VoxelShape = Shapes.or(
            box(3.0, 0.0, 13.0, 13.0, BLOCK, 15.0),
            box(4.0, 4.0, 15.0, 12.0, 12.0, BLOCK),
            box(1.0, 4.0, 12.0, 3.0, 12.0, 14.0),
            box(0.0, 4.0, 6.0, 1.0, 12.0, 12.0),
            box(13.0, 4.0, 12.0, 15.0, 12.0, 14.0),
            box(15.0, 4.0, 6.0, BLOCK, 12.0, 12.0),
        )
        private val LOWER_SHAPES: Map<Direction, VoxelShape> =
            Shapes.rotateHorizontal(Shapes.or(box(0.0, 0.0, 0.0, BLOCK, PAD_THICKNESS, BLOCK), BACK_AND_WINGS))
        private val UPPER_SHAPES: Map<Direction, VoxelShape> = Shapes.rotateHorizontal(BACK_AND_WINGS)
    }
}

/** A station's lower half: its name, and the light running through it. */
class LightStationBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(Optics.STATION_ENTITY, pos, state) {

    /** What it is called, empty until somebody names it. */
    var name: String = ""
        private set

    fun rename(level: ServerLevel, to: String) {
        name = to
        setChanged()
        NamedStations.of(level).call(blockPos, name)
    }

    /**
     * Keeps the line it stands on worked while it is loaded, however far off the light on it comes from, so that what its
     * screen says is lit is.
     */
    fun tick(level: ServerLevel) {
        LevelLight.of(level).ridden(level, blockPos)
        if ((level.gameTime + blockPos.asLong()) % LOOKS_EVERY != 0L) return
        NamedStations.of(level).call(blockPos, name)
        val isLit = LightNetworks.carriedIn(level, blockPos)?.isStrongEnough == true
        for (half in listOf(blockPos, blockPos.above())) {
            val state = level.getBlockState(half)
            val isOutOfDate = state.block is LightStationBlock && state.getValue(LightStationBlock.LIT) != isLit
            if (isOutOfDate) level.setBlock(half, state.setValue(LightStationBlock.LIT, isLit), Block.UPDATE_CLIENTS)
        }
    }

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        super.preRemoveSideEffects(pos, state)
        (level as? ServerLevel)?.let { NamedStations.of(it).forget(pos) }
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        name = input.getStringOr(NAME_KEY, "")
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        if (name.isNotEmpty()) output.putString(NAME_KEY, name)
    }

    private companion object {
        const val NAME_KEY = "name"
        const val LOOKS_EVERY = 10L
    }
}

/**
 * Every named station in a level by where its lower half is, loaded or not. Each station keeps its own name and says it
 * here again while it ticks, so one moved or copied with its name is found again.
 */
class NamedStations private constructor(private val names: MutableMap<BlockPos, String>) : SavedData() {

    constructor() : this(mutableMapOf())

    fun call(station: BlockPos, name: String) {
        if (name.isEmpty()) return forget(station)
        if (names.put(station.immutable(), name) != name) setDirty()
    }

    fun forget(station: BlockPos) {
        if (names.remove(station) != null) setDirty()
    }

    /** Every one still standing in [level], as far as what is loaded can say. */
    fun standing(level: ServerLevel): Map<BlockPos, String> {
        val gone = names.keys.filter { level.isLoaded(it) && LightStationBlock.footAt(level, it) != it }
        gone.forEach(::forget)
        return names.toMap()
    }

    companion object {
        private const val NAME = "agesandtheart_astrite_terminals"

        private val STATION_CODEC: Codec<Pair<BlockPos, String>> = RecordCodecBuilder.create { instance ->
            instance.group(
                BlockPos.CODEC.fieldOf("at").forGetter { it.first },
                Codec.STRING.fieldOf("name").forGetter { it.second },
            ).apply(instance, ::Pair)
        }

        private val CODEC: Codec<NamedStations> =
            STATION_CODEC.listOf().xmap({ NamedStations(it.toMap(mutableMapOf())) }, { it.names.toList() })

        /** [DataFixTypes.LEVEL] because the record demands one, as `AgeSavedData` names it. */
        private val TYPE: SavedDataType<NamedStations> =
            SavedDataType(Identifier.withDefaultNamespace(NAME), ::NamedStations, CODEC, DataFixTypes.LEVEL)

        fun of(level: ServerLevel): NamedStations = level.dataStorage.computeIfAbsent(TYPE)
    }
}
