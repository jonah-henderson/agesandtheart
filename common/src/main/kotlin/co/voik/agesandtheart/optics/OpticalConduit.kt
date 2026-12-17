package co.voik.agesandtheart.optics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.redstone.Orientation
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** The stripe dyed onto an optical conduit, or none. */
enum class ConduitStripe(val dye: DyeColor?) : StringRepresentable {
    NONE(null),
    WHITE(DyeColor.WHITE),
    ORANGE(DyeColor.ORANGE),
    MAGENTA(DyeColor.MAGENTA),
    LIGHT_BLUE(DyeColor.LIGHT_BLUE),
    YELLOW(DyeColor.YELLOW),
    LIME(DyeColor.LIME),
    PINK(DyeColor.PINK),
    GRAY(DyeColor.GRAY),
    LIGHT_GRAY(DyeColor.LIGHT_GRAY),
    CYAN(DyeColor.CYAN),
    PURPLE(DyeColor.PURPLE),
    BLUE(DyeColor.BLUE),
    BROWN(DyeColor.BROWN),
    GREEN(DyeColor.GREEN),
    RED(DyeColor.RED),
    BLACK(DyeColor.BLACK),
    ;

    override fun getSerializedName(): String = dye?.serializedName ?: "none"

    /** Unstriped conduit joins every stripe; striped joins only its own. */
    fun joins(other: ConduitStripe): Boolean = this == NONE || other == NONE || this == other

    companion object {
        fun of(dye: DyeColor): ConduitStripe = entries.first { it.dye == dye }
    }
}

/** The side of a conduit an emitter's front is on, where its arm tapers in to the emitter's lens, or none. */
enum class ConduitTaper(val side: Direction?) : StringRepresentable {
    NONE(null),
    DOWN(Direction.DOWN),
    UP(Direction.UP),
    NORTH(Direction.NORTH),
    SOUTH(Direction.SOUTH),
    WEST(Direction.WEST),
    EAST(Direction.EAST),
    ;

    override fun getSerializedName(): String = side?.serializedName ?: "none"

    companion object {
        fun of(side: Direction?): ConduitTaper = entries.first { it.side == side }
    }
}

/**
 * An optical conduit: fibre optics, carrying light at once to everything joined to it ([LightNetworks]). It joins
 * conduits whose stripe it shares, or any where either is unstriped, and the emitters, receivers and collectors
 * facing it ([joinsEndpoint]). Dye used on it restripes it. A redstone signal blocks it: a powered conduit carries no
 * light, and a network is followed to it but not through it. A receiver's own signal does not count, or a receiver lit
 * by a beam would block the conduit it puts that light into.
 */
class OpticalConduitBlock(properties: Properties) : Block(properties) {

    init {
        registerDefaultState(
            PipeBlock.PROPERTY_BY_DIRECTION.values.fold(stateDefinition.any()) { state, joined -> state.setValue(joined, false) }
                .setValue(STRIPE, ConduitStripe.NONE)
                .setValue(POWERED, false)
                .setValue(TAPERS, ConduitTaper.NONE),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(STRIPE, POWERED, TAPERS, *PipeBlock.PROPERTY_BY_DIRECTION.values.toTypedArray())
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = carried(state, rotation::rotate)

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = carried(state, mirror::mirror)

    /** [state] with each arm, and the side it tapers to, on the side [to] carries it to. */
    private fun carried(state: BlockState, to: (Direction) -> Direction): BlockState {
        val tapers = ConduitTaper.of(state.getValue(TAPERS).side?.let(to))
        return Direction.entries.fold(state.setValue(TAPERS, tapers)) { carried, side ->
            carried.setValue(joinedProperty(to(side)), state.getValue(joinedProperty(side)))
        }
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        joinedAround(defaultBlockState(), context.level, context.clickedPos)
            .setValue(POWERED, isBlockedAt(context.level, context.clickedPos))

    override fun neighborChanged(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        neighbour: Block,
        orientation: Orientation?,
        movedByPiston: Boolean,
    ) {
        if (level.isClientSide) return
        val isPowered = isBlockedAt(level, pos)
        if (state.getValue(POWERED) != isPowered) level.setBlock(pos, state.setValue(POWERED, isPowered), UPDATE_CLIENTS)
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) SeenConduits.placed(level, pos)
    }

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
        fun neighbourToward(side: Direction) = if (side == directionToNeighbour) neighbourState else level.getBlockState(pos.relative(side))
        return state.setValue(joinedProperty(directionToNeighbour), joins(state, directionToNeighbour, neighbourState))
            .setValue(TAPERS, taperAround(::neighbourToward))
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val joinedMask = Direction.entries.sumOf { direction -> if (state.getValue(joinedProperty(direction))) 1 shl direction.ordinal else 0 }
        return SHAPES[joinedMask]
    }

    override fun useItemOn(
        itemStack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hitResult: BlockHitResult,
    ): InteractionResult {
        val dye = itemStack.get(DataComponents.DYE) ?: return InteractionResult.TRY_WITH_EMPTY_HAND
        val stripe = ConduitStripe.of(dye)
        if (state.getValue(STRIPE) == stripe) return InteractionResult.TRY_WITH_EMPTY_HAND
        if (level.isClientSide) return InteractionResult.SUCCESS
        level.setBlock(pos, joinedAround(state.setValue(STRIPE, stripe), level, pos), UPDATE_ALL)
        itemStack.consume(1, player)
        level.playSound(null, pos, SoundEvents.DYE_USE, SoundSource.BLOCKS, 1f, 1f)
        return InteractionResult.SUCCESS
    }

    companion object {
        val STRIPE: EnumProperty<ConduitStripe> = EnumProperty.create("stripe", ConduitStripe::class.java)

        /** Whether a redstone signal reaches it, which blocks it. */
        val POWERED: BooleanProperty = BlockStateProperties.POWERED

        /** The side its arm tapers in to an emitter's lens on. */
        val TAPERS: EnumProperty<ConduitTaper> = EnumProperty.create("tapers", ConduitTaper::class.java)

        /** Whether a redstone signal from anything but a receiver reaches [pos]. */
        private fun isBlockedAt(level: Level, pos: BlockPos): Boolean = Direction.entries.any { direction ->
            val neighbour = pos.relative(direction)
            val isAReceiver = level.getBlockState(neighbour).block is BeamReceiverBlock
            val signals = level.getSignal(neighbour, direction) > 0
            signals && !isAReceiver
        }

        /** Whether [state] is a conduit light can pass through: a conduit with no redstone signal. */
        fun carriesLight(state: BlockState): Boolean = state.block is OpticalConduitBlock && !state.getValue(POWERED)

        /** Whether a network is laid through [state]: a conduit, or a station, which is laid through as a plain one. */
        fun isLaidThrough(state: BlockState): Boolean = state.block is OpticalConduitBlock || state.block is LightStationBlock

        /** Whether a network's light runs on through [state]: a conduit with no redstone signal, or a station. */
        fun runsLight(state: BlockState): Boolean = carriesLight(state) || state.block is LightStationBlock

        private const val NEAR = 4.0
        private const val FAR = 12.0
        private const val EDGE = 16.0
        private val CORE: VoxelShape = box(NEAR, NEAR, NEAR, FAR, FAR, FAR)
        private val ARMS: Map<Direction, VoxelShape> = mapOf(
            Direction.DOWN to box(NEAR, 0.0, NEAR, FAR, NEAR, FAR),
            Direction.UP to box(NEAR, FAR, NEAR, FAR, EDGE, FAR),
            Direction.NORTH to box(NEAR, NEAR, 0.0, FAR, FAR, NEAR),
            Direction.SOUTH to box(NEAR, NEAR, FAR, FAR, FAR, EDGE),
            Direction.WEST to box(0.0, NEAR, NEAR, NEAR, FAR, FAR),
            Direction.EAST to box(FAR, NEAR, NEAR, EDGE, FAR, FAR),
        )

        /** Every shape a conduit takes, by which of its sides are joined, each side a bit at its direction's ordinal. */
        private val SHAPES: List<VoxelShape> = List(1 shl Direction.entries.size) { joinedMask ->
            Direction.entries.filter { joinedMask and (1 shl it.ordinal) != 0 }
                .fold(CORE) { shape, direction -> Shapes.or(shape, ARMS.getValue(direction)) }
        }

        fun joinedProperty(direction: Direction): BooleanProperty = PipeBlock.PROPERTY_BY_DIRECTION.getValue(direction)

        /**
         * Whether a conduit or a station in [state] joins [neighbour], the block toward [direction]. A station joins a conduit
         * at its back and its own other half, and nothing else.
         */
        fun joins(state: BlockState, direction: Direction, neighbour: BlockState): Boolean {
            val isAStation = state.block is LightStationBlock
            val isBesideAConduit = neighbour.block is OpticalConduitBlock
            return when {
                isAStation && isBesideAConduit -> direction in joiningSides(state)
                isAStation -> LightStationBlock.isItsOtherHalf(state, direction, neighbour)
                isBesideAConduit -> state.getValue(STRIPE).joins(neighbour.getValue(STRIPE))
                else -> joinsEndpoint(direction, neighbour)
            }
        }

        /** Whether a conduit joins [endpoint], the block toward [towardEndpoint]: only on one of the endpoint's [joiningSides]. */
        fun joinsEndpoint(towardEndpoint: Direction, endpoint: BlockState): Boolean = towardEndpoint.opposite in joiningSides(endpoint)

        /**
         * Every side of an optical block a conduit joins: a capacitor's charge and discharge faces, every side of an
         * emitter, every side of a receiver but its receiving face, the back of either half of a station, or the one
         * [joiningSide].
         */
        fun joiningSides(endpoint: BlockState): Set<Direction> = when (endpoint.block) {
            is CapacitorBlock -> setOf(CapacitorBlock.chargeFace(endpoint), CapacitorBlock.dischargeFace(endpoint))
            is AstriteEmitterBlock -> Direction.entries.toSet()
            is BeamReceiverBlock -> BeamReceiverBlock.conduitSides(endpoint).toSet()
            is LightStationBlock -> setOf(LightStationBlock.conduitSide(endpoint))
            else -> setOfNotNull(joiningSide(endpoint))
        }

        /**
         * The one side of an optical block a conduit joins: the face a collector's light leaves by, and the back of a
         * dispersion lens. Null for any other block, a capacitor, an emitter or a receiver among them, which have more
         * ([joiningSides]).
         */
        fun joiningSide(endpoint: BlockState): Direction? = when (endpoint.block) {
            is DispersionLensBlock -> DispersionLensBlock.conduitSide(endpoint)
            is SunlightCollectorBlock -> endpoint.getValue(SunlightCollectorBlock.FACING)
            else -> null
        }

        /**
         * [placed], an optical block being put against a conduit, turned by its [facing] to join it where it would not have:
         * away from the conduit if that joins them, or else whichever way does. As it was where no way does, or where its
         * placer sneaks (Jonah, 2026-12-16).
         */
        fun turnedToJoin(placed: BlockState, context: BlockPlaceContext, facing: EnumProperty<Direction>): BlockState {
            val outOfTheConduit = context.clickedFace
            val against = context.level.getBlockState(context.clickedPos.relative(outOfTheConduit.opposite))
            if (against.block !is OpticalConduitBlock || context.isSecondaryUseActive || joinsEndpoint(outOfTheConduit, placed)) return placed
            return (listOf(outOfTheConduit) + Direction.entries)
                .filter { it in facing.possibleValues }
                .map { placed.setValue(facing, it) }
                .firstOrNull { joinsEndpoint(outOfTheConduit, it) } ?: placed
        }

        private fun joinedAround(state: BlockState, level: BlockGetter, pos: BlockPos): BlockState {
            fun neighbourToward(side: Direction) = level.getBlockState(pos.relative(side))
            val joined = Direction.entries.fold(state) { joined, direction ->
                joined.setValue(joinedProperty(direction), joins(state, direction, neighbourToward(direction)))
            }
            return joined.setValue(TAPERS, taperAround(::neighbourToward))
        }

        /** The taper toward the first side with an emitter's front on it, or none. */
        private fun taperAround(neighbourToward: (Direction) -> BlockState): ConduitTaper {
            fun hasAnEmittersFront(side: Direction): Boolean {
                val neighbour = neighbourToward(side)
                return neighbour.block is AstriteEmitterBlock && neighbour.getValue(AstriteEmitterBlock.FACING) == side.opposite
            }
            return ConduitTaper.of(Direction.entries.firstOrNull(::hasAnEmittersFront))
        }
    }
}
