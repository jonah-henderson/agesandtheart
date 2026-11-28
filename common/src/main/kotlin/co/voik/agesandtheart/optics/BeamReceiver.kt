package co.voik.agesandtheart.optics

import co.voik.agesandtheart.content.RimeColour
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult

/**
 * A beam receiver: a full redstone signal on every side while full light reaches it, by a beam into its receiving face
 * or through the conduit on its one conduit side, of exactly the colour of the rime crystal slotted in, or of any colour
 * without one. A beam reaching it is also light put into that conduit's network. Its conduit side is any face but the
 * receiving one, opposite it unless placed beside a conduit, and turns toward a conduit beside it whenever none is on it,
 * so it joins one network at most and joins one wherever it can.
 */
class BeamReceiverBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(
            stateDefinition.any().setValue(POWERED, false).setValue(FACING, Direction.NORTH).setValue(CONDUIT, Direction.SOUTH),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(POWERED, FACING, CONDUIT)
    }

    /** Its receiving face toward whoever placed it, and its conduit side opposite or toward a conduit beside it. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val receiving = context.nearestLookingDirection.opposite
        val side = conduitSideAround(context.level, context.clickedPos, receiving) ?: receiving.opposite
        return defaultBlockState().setValue(FACING, receiving).setValue(CONDUIT, side)
    }

    /** Its conduit side turns toward a conduit beside it whenever none is on that side. */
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
        val side = conduitSide(state)
        if (side != null && isAConduit(level.getBlockState(pos.relative(side)))) return state
        return conduitSideAround(level, pos, state.getValue(FACING))?.let { state.setValue(CONDUIT, it) } ?: state
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = BeamReceiverBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) null
        else createTickerHelper(type, Optics.RECEIVER_ENTITY) { tickedIn, _, _, receiver -> receiver.tick(tickedIn as ServerLevel) }

    override fun isSignalSource(state: BlockState): Boolean = true

    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction): Int =
        if (state.getValue(POWERED)) FULL_SIGNAL else 0

    override fun useItemOn(
        itemStack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hitResult: BlockHitResult,
    ): InteractionResult {
        val receiver = level.getBlockEntity(pos) ?: return InteractionResult.TRY_WITH_EMPTY_HAND
        val used = CrystalHolder.use(receiver, itemStack, player, level, pos)
        return if (used == InteractionResult.PASS) InteractionResult.TRY_WITH_EMPTY_HAND else used
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult {
        val receiver = level.getBlockEntity(pos) ?: return InteractionResult.PASS
        return CrystalHolder.use(receiver, ItemStack.EMPTY, player, level, pos)
    }

    companion object {
        val POWERED: BooleanProperty = BlockStateProperties.POWERED

        /** Its receiving face. */
        val FACING: EnumProperty<Direction> = DirectionalBlock.FACING

        /** Its conduit side, which is never its receiving face. */
        val CONDUIT: EnumProperty<Direction> = EnumProperty.create("conduit", Direction::class.java)
        private const val FULL_SIGNAL = 15

        /** The side of [state] a conduit joins, or null where it is set on the receiving face. */
        fun conduitSide(state: BlockState): Direction? = state.getValue(CONDUIT).takeIf { it != state.getValue(FACING) }

        /** Whether light travelling [travelling] into a receiver in [state] comes in at its receiving face. */
        fun takesBeamTravelling(state: BlockState, travelling: Direction): Boolean = travelling == state.getValue(FACING).opposite

        private fun isAConduit(state: BlockState): Boolean = state.block is OpticalConduitBlock

        /**
         * A side of [pos] but [receiving] with a conduit on it, the one opposite [receiving] where it has one, or null
         * where none does.
         */
        private fun conduitSideAround(level: BlockGetter, pos: BlockPos, receiving: Direction): Direction? {
            fun hasAConduit(side: Direction) = side != receiving && isAConduit(level.getBlockState(pos.relative(side)))
            return if (hasAConduit(receiving.opposite)) receiving.opposite else Direction.entries.firstOrNull(::hasAConduit)
        }
    }
}

class BeamReceiverBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Optics.RECEIVER_ENTITY, pos, state), CrystalHolder, TakesBeams, CarriesLight {

    override var crystal: RimeColour? = null

    override var carried: CarriedLight? = null
        private set

    private val reaching = IncomingBeams()

    override fun takeBeam(source: BlockPos, travelling: Direction, light: Light, diffuse: Boolean, until: Long) {
        if (!BeamReceiverBlock.takesBeamTravelling(blockState, travelling)) return
        reaching.take(source, travelling, light, diffuse, until)
    }

    /** The light of the beams reaching it, or null where none is. */
    fun beamLight(level: Level): Light? = reaching.lightAt(level.gameTime)

    fun tick(level: ServerLevel) {
        val fromABeam = beamLight(level)
        carry(level, if (fromABeam != null) LightNetworks.carriedFrom(level, worldPosition) else null)
        val light = fromABeam ?: LightNetworks.lightFor(level, worldPosition)
        val isLit = light != null && isLitBy(light)
        if (blockState.getValue(BeamReceiverBlock.POWERED) == isLit) return
        level.setBlock(worldPosition, blockState.setValue(BeamReceiverBlock.POWERED, isLit), Block.UPDATE_ALL)
    }

    private fun carry(level: ServerLevel, carriedNow: CarriedLight?) {
        if (carriedNow == carried) return
        carried = carriedNow
        setChanged()
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    private fun isLitBy(light: Light): Boolean {
        val isTheColourAsked = crystal == null || light.colour == crystal
        return light.isStrongEnough && isTheColourAsked
    }

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        level?.let { CrystalHolder.drop(this, it, pos) }
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        crystal = CrystalHolder.load(input)
        carried = input.read(CARRIED_KEY, CarriedLight.CODEC).orElse(null)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        CrystalHolder.save(this, output)
        carried?.let { output.store(CARRIED_KEY, CarriedLight.CODEC, it) }
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries)

    private companion object {
        const val CARRIED_KEY = "carried"
    }
}
