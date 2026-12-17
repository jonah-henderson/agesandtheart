package co.voik.agesandtheart.optics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import kotlin.math.ceil

/**
 * A capacitor (design §7.4): light stored from a conduit at its charge face, turned to whoever placed it, and given out
 * of a conduit at its discharge face, directly opposite. Capacitors side by side are one cluster sharing one store; what
 * each takes and gives is worked out by [LightNetworks]. A comparator reads the whole cluster, and how full it is shows
 * as [FILL]. It is drawn joined to a capacitor on its left or right; every other side meets its neighbour as it is.
 */
class CapacitorBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        val facingNorth = stateDefinition.any().setValue(FACING, Direction.NORTH)
        registerDefaultState(facingNorth.setValue(FILL, 0).setValue(JOINED_LEFT, false).setValue(JOINED_RIGHT, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, FILL, JOINED_LEFT, JOINED_RIGHT)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = carried(state, rotation::rotate)

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = carried(state, mirror::mirror)

    /** [state] with each of its sides where [to] carries it. */
    private fun carried(state: BlockState, to: (Direction) -> Direction): BlockState {
        val joinedSides = listOf(JOINED_LEFT to leftOf(state), JOINED_RIGHT to leftOf(state).opposite)
            .filter { (joined, _) -> state.getValue(joined) }
            .map { (_, side) -> to(side) }
        return joinedWhere(state.setValue(FACING, to(state.getValue(FACING)))) { side -> side in joinedSides }
    }

    /** Its charge face toward whoever placed it, or discharging into a conduit it is put against. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val towardThePlacer = defaultBlockState().setValue(FACING, context.nearestLookingDirection.opposite)
        val turned = OpticalConduitBlock.turnedToJoin(towardThePlacer, context, FACING)
        return joinedWhere(turned) { side -> context.level.getBlockState(context.clickedPos.relative(side)).block is CapacitorBlock }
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
        val isBesideACapacitor = neighbourState.block is CapacitorBlock
        return when (directionToNeighbour) {
            leftOf(state) -> state.setValue(JOINED_LEFT, isBesideACapacitor)
            leftOf(state).opposite -> state.setValue(JOINED_RIGHT, isBesideACapacitor)
            else -> state
        }
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape {
        val joinedSides = listOfNotNull(
            leftOf(state).takeIf { state.getValue(JOINED_LEFT) },
            leftOf(state).opposite.takeIf { state.getValue(JOINED_RIGHT) },
        )
        return SHAPES.getValue(leftOf(state).axis).getValue(joinedSides.toSet())
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = CapacitorBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) null
        else createTickerHelper(type, Optics.CAPACITOR_ENTITY) { tickedIn, _, _, capacitor -> capacitor.tick(tickedIn as ServerLevel) }

    override fun hasAnalogOutputSignal(state: BlockState): Boolean = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos, direction: Direction): Int =
        if (level is ServerLevel) fillFor(fullnessOf(level, pos)) else 0

    companion object {
        /** Its charge face. */
        val FACING: EnumProperty<Direction> = DirectionalBlock.FACING

        private const val TICKS_IN_A_MINUTE = 1200

        /** How full its cluster is at most, as a comparator reads it and as it glows. */
        const val FULLEST = 15

        /** How full its cluster is, in fifteenths rounded up: nought only when empty. */
        val FILL: IntegerProperty = IntegerProperty.create("fill", 0, FULLEST)

        /** Whether another capacitor is beside it, to the left or right of the way it faces ([leftOf]). */
        val JOINED_LEFT: BooleanProperty = BooleanProperty.create("joined_left")
        val JOINED_RIGHT: BooleanProperty = BooleanProperty.create("joined_right")

        /** What one capacitor holds: a minute of 100% light, in percent-ticks. */
        const val CAPACITY = Light.FULL * TICKS_IN_A_MINUTE

        /** Past this many capacitors a cluster is not followed further. */
        const val MOST_IN_A_CLUSTER = 64

        fun chargeFace(state: BlockState): Direction = state.getValue(FACING)

        fun dischargeFace(state: BlockState): Direction = state.getValue(FACING).opposite

        /** The capacitors joined to the one at [start], itself first, each touching another face to face. */
        fun clusterAt(level: BlockGetter, start: BlockPos): List<BlockPos> {
            val found = linkedSetOf(start)
            val waiting = ArrayDeque(listOf(start))
            while (waiting.isNotEmpty() && found.size < MOST_IN_A_CLUSTER) {
                val at = waiting.removeFirst()
                for (direction in Direction.entries) {
                    val next = at.relative(direction)
                    val isAnotherCapacitor = next !in found && level.getBlockState(next).block is CapacitorBlock
                    if (!isAnotherCapacitor || found.size >= MOST_IN_A_CLUSTER) continue
                    found += next
                    waiting += next
                }
            }
            return found.toList()
        }

        /** How full the cluster at [pos] is, from nought to one. */
        fun fullnessOf(level: ServerLevel, pos: BlockPos): Double {
            val view = OpticsView(level, OpticsMap.of(level))
            val cluster = clusterAt(view, pos)
            val stored = cluster.sumOf { view.storedIn(it).toLong() }
            return stored.toDouble() / (cluster.size.toLong() * CAPACITY)
        }

        fun fillFor(fullness: Double): Int = ceil(fullness * FULLEST).toInt().coerceIn(0, FULLEST)

        /** The side to the left of the way it faces, which facing up or down is the east: its model turns no other way. */
        private fun leftOf(state: BlockState): Direction {
            val facing = state.getValue(FACING)
            return if (facing.axis.isHorizontal) facing.counterClockWise else Direction.EAST
        }

        private fun joinedWhere(state: BlockState, isJoinedToward: (Direction) -> Boolean): BlockState = state
            .setValue(JOINED_LEFT, isJoinedToward(leftOf(state)))
            .setValue(JOINED_RIGHT, isJoinedToward(leftOf(state).opposite))

        private const val EDGE = 16.0
        private const val BODY_NEAR = 2.0
        private const val JOIN_NEAR = 4.0

        /** Its body, with what reaches from it to each side joined, by the axis those sides lie on. */
        private val SHAPES: Map<Direction.Axis, Map<Set<Direction>, VoxelShape>> =
            listOf(Direction.EAST, Direction.SOUTH).associate { side ->
                val body = if (side == Direction.EAST) Block.box(BODY_NEAR, 0.0, 0.0, EDGE - BODY_NEAR, EDGE, EDGE)
                else Block.box(0.0, 0.0, BODY_NEAR, EDGE, EDGE, EDGE - BODY_NEAR)
                val joins = listOf(setOf(), setOf(side), setOf(side.opposite), setOf(side, side.opposite))
                side.axis to joins.associateWith { joined -> joined.map(::joinToward).fold(body, Shapes::or) }
            }

        private fun joinToward(side: Direction): VoxelShape = when (side) {
            Direction.WEST -> Block.box(0.0, JOIN_NEAR, JOIN_NEAR, BODY_NEAR, EDGE - JOIN_NEAR, EDGE - JOIN_NEAR)
            Direction.EAST -> Block.box(EDGE - BODY_NEAR, JOIN_NEAR, JOIN_NEAR, EDGE, EDGE - JOIN_NEAR, EDGE - JOIN_NEAR)
            Direction.NORTH -> Block.box(JOIN_NEAR, JOIN_NEAR, 0.0, EDGE - JOIN_NEAR, EDGE - JOIN_NEAR, BODY_NEAR)
            Direction.SOUTH -> Block.box(JOIN_NEAR, JOIN_NEAR, EDGE - BODY_NEAR, EDGE - JOIN_NEAR, EDGE - JOIN_NEAR, EDGE)
            Direction.UP, Direction.DOWN -> error("a capacitor joins to its left and right, which are never up or down")
        }
    }
}

class CapacitorBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(Optics.CAPACITOR_ENTITY, pos, state), RemembersForLight {

    /** Its share of its cluster's store, in percent-ticks. Lost with it when it is broken. */
    var stored: Int = 0
        private set

    override fun addTo(remembered: RememberedOptic): RememberedOptic = remembered.copy(stored = stored)

    /** Its share of its cluster's store, as [LightNetworks] last settled it. */
    fun storeShare(share: Int) {
        if (share == stored) return
        stored = share
        setChanged()
    }

    fun tick(level: ServerLevel) {
        LevelLight.of(level).ticked(level, worldPosition)
        LightNetworks.settleAround(level, worldPosition)
        val fill = CapacitorBlock.fillFor(CapacitorBlock.fullnessOf(level, worldPosition))
        if (blockState.getValue(CapacitorBlock.FILL) != fill) {
            level.setBlock(worldPosition, blockState.setValue(CapacitorBlock.FILL, fill), Block.UPDATE_ALL)
        }
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        stored = input.getIntOr(STORED_KEY, 0)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.putInt(STORED_KEY, stored)
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries)

    companion object {
        /** What it holds, by this name among what it saves. */
        const val STORED_KEY = "stored"
    }
}
