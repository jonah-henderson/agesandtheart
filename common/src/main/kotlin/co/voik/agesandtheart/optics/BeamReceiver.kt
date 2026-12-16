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
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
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
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * A beam receiver: a full redstone signal on every side while full light reaches it, by a beam into its receiving face
 * or through conduits joined to any of its other sides, of exactly the colour of the rime crystal slotted in, or of any
 * colour without one. A beam reaching it is also light put into the networks of those conduits, shared equally between
 * them.
 */
class BeamReceiverBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(
            stateDefinition.any().setValue(POWERED, false).setValue(FACING, Direction.NORTH).setValue(CRYSTAL, SlottedCrystal.NONE),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(POWERED, FACING, CRYSTAL)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = rotate(state, mirror.getRotation(state.getValue(FACING)))

    /** Its receiving face toward whoever placed it. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.nearestLookingDirection.opposite)

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = BeamReceiverBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) null
        else createTickerHelper(type, Optics.RECEIVER_ENTITY) { tickedIn, _, _, receiver -> receiver.tick(tickedIn as ServerLevel) }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES.facing(state.getValue(FACING))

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

        /** The crystal it shows slotted in, kept in step with the one it holds. */
        val CRYSTAL: EnumProperty<SlottedCrystal> = SlottedCrystal.CRYSTAL
        private const val FULL_SIGNAL = 15

        /** The sides of [state] conduits join: all but its receiving face. */
        fun conduitSides(state: BlockState): List<Direction> = Direction.entries.filter { it != state.getValue(FACING) }

        /** Whether light travelling [travelling] into a receiver in [state] comes in at its receiving face. */
        fun takesBeamTravelling(state: BlockState, travelling: Direction): Boolean = travelling == state.getValue(FACING).opposite

        /** Its cage, its receiving face at its front, and an arm out to a conduit port on each other side. */
        private val SHAPES = HousedShapes(frontNear = 2.0, frontFar = 4.0, frontHalfWidth = 3.0)
    }
}

class BeamReceiverBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Optics.RECEIVER_ENTITY, pos, state), CrystalHolder, TakesBeams, CarriesLight, RemembersForLight {

    override var crystal: RimeColour? = null

    override var carried: CarriedLight? = null
        private set

    private val reaching = IncomingBeams()

    override fun addTo(remembered: RememberedOptic): RememberedOptic = remembered.copy(crystal = crystal)

    override fun takeBeam(source: BlockPos, travelling: Direction, light: Light, diffuse: Boolean, until: Long) {
        if (!BeamReceiverBlock.takesBeamTravelling(blockState, travelling)) return
        reaching.take(source, travelling, light, diffuse, until)
    }

    /** The light of the beams reaching it, or null where none is, leaving out any beam already focused by one of [refusing]. */
    fun beamLight(level: Level, refusing: Set<BlockPos> = emptySet()): Light? = reaching.lightAt(level.gameTime, refusing)

    /**
     * What it puts into each network joined to it, from the beams reaching it: their light, leaving out any focused by one
     * of [refusing], shared equally between the conduits carrying light on its sides.
     */
    fun lightPutIntoEach(level: Level, refusing: Set<BlockPos>): Light? {
        fun carriesLight(side: Direction) = OpticalConduitBlock.carriesLight(level.getBlockState(worldPosition.relative(side)))
        val ways = BeamReceiverBlock.conduitSides(blockState).count(::carriesLight)
        return beamLight(level, refusing)?.sharedBetween(ways)
    }

    fun tick(level: ServerLevel) {
        val fromABeam = beamLight(level)
        carry(level, if (fromABeam != null) LightNetworks.carriedFrom(level, worldPosition) else null)
        val light = fromABeam ?: LightNetworks.lightFor(level, worldPosition)
        val isLit = light != null && isLitBy(light)
        showInState(level, isLit)
    }

    /** Shows in its state whether it is lit, and the crystal it holds, however it was slotted in or taken out. */
    private fun showInState(level: ServerLevel, isLit: Boolean) {
        val shown = blockState
            .setValue(BeamReceiverBlock.POWERED, isLit)
            .setValue(BeamReceiverBlock.CRYSTAL, SlottedCrystal.of(crystal))
        if (shown != blockState) level.setBlock(worldPosition, shown, Block.UPDATE_ALL)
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
