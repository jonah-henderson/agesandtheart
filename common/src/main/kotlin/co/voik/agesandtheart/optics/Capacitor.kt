package co.voik.agesandtheart.optics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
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
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import kotlin.math.ceil

/**
 * A capacitor (design §7.4): light stored from a conduit at its charge face, turned to whoever placed it, and given out
 * of a conduit at its discharge face, directly opposite. Capacitors side by side are one cluster sharing one store; what
 * each takes and gives is worked out by [LightNetworks]. A comparator reads the whole cluster, and how full it is shows
 * as [FILL].
 */
class CapacitorBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(FILL, 0))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, FILL)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = rotate(state, mirror.getRotation(state.getValue(FACING)))

    /** Its charge face toward whoever placed it, or discharging into a conduit it is put against. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        OpticalConduitBlock.turnedToJoin(defaultBlockState().setValue(FACING, context.nearestLookingDirection.opposite), context, FACING)

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = CapacitorBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) null
        else createTickerHelper(type, Optics.CAPACITOR_ENTITY) { tickedIn, _, _, capacitor -> capacitor.tick(tickedIn as ServerLevel) }

    override fun hasAnalogOutputSignal(state: BlockState): Boolean = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos, direction: Direction): Int =
        if (level is ServerLevel) signalFor(fullnessOf(level, pos)) else 0

    companion object {
        /** Its charge face. */
        val FACING: EnumProperty<Direction> = DirectionalBlock.FACING

        private const val TICKS_IN_A_MINUTE = 1200
        private const val FILL_STEPS = 4
        private const val STRONGEST_SIGNAL = 15

        /** How full its cluster is, in quarters rounded up: nought only when empty. */
        val FILL: IntegerProperty = IntegerProperty.create("fill", 0, FILL_STEPS)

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

        fun fillFor(fullness: Double): Int = ceil(fullness * FILL_STEPS).toInt().coerceIn(0, FILL_STEPS)

        fun signalFor(fullness: Double): Int = ceil(fullness * STRONGEST_SIGNAL).toInt().coerceIn(0, STRONGEST_SIGNAL)
    }
}

class CapacitorBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(Optics.CAPACITOR_ENTITY, pos, state), CarriesLight, RemembersForLight {

    /** Its share of its cluster's store, in percent-ticks. Lost with it when it is broken. */
    var stored: Int = 0
        private set

    override var carried: CarriedLight? = null
        private set

    /** What a comparator read off it last, so it tells its neighbours only when that changes. */
    private var lastSignal = -1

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
        carry(level, LightNetworks.carriedFrom(level, worldPosition))
        val fullness = CapacitorBlock.fullnessOf(level, worldPosition)
        val fill = CapacitorBlock.fillFor(fullness)
        if (blockState.getValue(CapacitorBlock.FILL) != fill) {
            level.setBlock(worldPosition, blockState.setValue(CapacitorBlock.FILL, fill), Block.UPDATE_ALL)
        }
        val signal = CapacitorBlock.signalFor(fullness)
        if (signal != lastSignal) {
            lastSignal = signal
            level.updateNeighbourForOutputSignal(worldPosition, blockState.block)
        }
    }

    private fun carry(level: ServerLevel, carriedNow: CarriedLight?) {
        if (carriedNow == carried) return
        carried = carriedNow
        setChanged()
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        stored = input.getIntOr(STORED_KEY, 0)
        carried = input.read(CARRIED_KEY, CarriedLight.CODEC).orElse(null)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.putInt(STORED_KEY, stored)
        carried?.let { output.store(CARRIED_KEY, CarriedLight.CODEC, it) }
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries)

    companion object {
        /** What it holds, by this name among what it saves. */
        const val STORED_KEY = "stored"
        private const val CARRIED_KEY = "carried"
    }
}
