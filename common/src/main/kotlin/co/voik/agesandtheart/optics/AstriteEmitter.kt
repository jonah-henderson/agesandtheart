package co.voik.agesandtheart.optics

import co.voik.agesandtheart.client.LaserHums
import co.voik.agesandtheart.content.Arcs
import co.voik.agesandtheart.content.AstriteGolem
import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.station.MachineNeed
import co.voik.agesandtheart.station.NeedMet
import co.voik.agesandtheart.station.NeedReadings
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.Container
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.MenuProvider
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.DirectionalBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * An astrite emitter: light reaching it, by a beam at its back or through conduits joined to any of its other sides, is
 * focused through its lens into a laser out of its front, in the colour it was fed or that of a rime crystal slotted in
 * on its screen ([AstriteEmitterMenu]), and armed by arc crystal joined to it ([ArmedBeams]). A redstone signal puts it
 * out.
 *
 * With a conduit at its front it fires nothing and puts what it is fed into that conduit's network instead, in its
 * crystal's colour and never armed, which conduits do not carry. It passes on light from its own network only where no
 * emitter feeds that network, so emitters can never pass light round a loop and multiply it.
 */
class AstriteEmitterBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        val facingNorth = stateDefinition.any().setValue(FACING, Direction.NORTH)
        registerDefaultState(facingNorth.setValue(CRYSTAL, SlottedCrystal.NONE).setValue(CONDUIT_AT_FRONT, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING, CRYSTAL, CONDUIT_AT_FRONT)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES.getValue(state.getValue(FACING))

    /** Shining away from its placer, so its back is toward them. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.nearestLookingDirection)

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = AstriteEmitterBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) createTickerHelper(type, Optics.EMITTER_ENTITY) { tickedIn, _, _, emitter ->
            ArmedBeams.sparkAlong(tickedIn, emitter.path, tickedIn.random)
            OpticPorts.fizzleAt(tickedIn, emitter.path, tickedIn.random)
            LaserHums.tick(emitter)
        }
        else createTickerHelper(type, Optics.EMITTER_ENTITY) { tickedIn, _, _, emitter -> emitter.tick(tickedIn as ServerLevel) }

    /** A rime crystal used on it goes straight in, handing back the one it held; anything else opens its screen. */
    override fun useItemOn(
        itemStack: ItemStack,
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hand: InteractionHand,
        hitResult: BlockHitResult,
    ): InteractionResult {
        if (CrystalHolder.colourOf(itemStack) == null) return InteractionResult.TRY_WITH_EMPTY_HAND
        val emitter = level.getBlockEntity(pos) ?: return InteractionResult.TRY_WITH_EMPTY_HAND
        val used = CrystalHolder.use(emitter, itemStack, player, level, pos)
        if (!level.isClientSide) level.sendBlockUpdated(pos, state, state, Block.UPDATE_CLIENTS)
        return used
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult {
        if (level.isClientSide) return InteractionResult.SUCCESS
        val emitter = level.getBlockEntity(pos) as? AstriteEmitterBlockEntity ?: return InteractionResult.PASS
        player.openMenu(emitter)
        return InteractionResult.CONSUME
    }

    companion object {
        val FACING: EnumProperty<Direction> = DirectionalBlock.FACING

        /** The crystal it shows slotted in, kept in step with the one it holds. */
        val CRYSTAL: EnumProperty<SlottedCrystal> = SlottedCrystal.CRYSTAL

        /** Whether a conduit is at its front, which its model meets with a joint. */
        val CONDUIT_AT_FRONT: BooleanProperty = BooleanProperty.create("conduit_at_front")

        /** The sides conduits draw light into it by: all but its front. */
        fun drawingSides(state: BlockState): List<Direction> = Direction.entries.filter { it != state.getValue(FACING) }

        private const val MIDDLE = 8.0
        private const val EDGE = 16.0
        private val CAGE: VoxelShape = box(4.0, 4.0, 4.0, 12.0, 12.0, 12.0)

        /**
         * A box on the line through the middle of [side], [halfWidth] about it, from [near] to [far] in from that side,
         * in pixels.
         */
        private fun inFrom(side: Direction, near: Double, far: Double, halfWidth: Double): VoxelShape {
            fun along(axis: Direction.Axis): Pair<Double, Double> = when {
                axis != side.axis -> MIDDLE - halfWidth to MIDDLE + halfWidth
                side.axisDirection == Direction.AxisDirection.POSITIVE -> EDGE - far to EDGE - near
                else -> near to far
            }
            val (x1, x2) = along(Direction.Axis.X)
            val (y1, y2) = along(Direction.Axis.Y)
            val (z1, z2) = along(Direction.Axis.Z)
            return box(x1, y1, z1, x2, y2, z2)
        }

        /** Its cage, its lens at its front, and an arm out to a conduit port on each other side. */
        private fun shapeFacing(front: Direction): VoxelShape {
            val lens = inFrom(front, near = 0.0, far = 4.0, halfWidth = 3.0)
            val armsAndPorts = Direction.entries.filter { it != front }.map { side ->
                val port = inFrom(side, near = 0.0, far = 1.0, halfWidth = 4.0)
                val arm = inFrom(side, near = 1.0, far = 4.0, halfWidth = 2.0)
                Shapes.or(port, arm)
            }
            return armsAndPorts.fold(Shapes.or(CAGE, lens), Shapes::or)
        }

        private val SHAPES: Map<Direction, VoxelShape> = Direction.entries.associateWith(::shapeFacing)
    }
}

class AstriteEmitterBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Optics.EMITTER_ENTITY, pos, state), CrystalHolder, ShinesABeam, TakesBeams, CarriesLight, MenuProvider {

    override var crystal: RimeColour? = null

    override var path: BeamPath = BeamPath.DARK
        private set

    private val atItsBack = IncomingBeams()

    private val burning = ArmedBeams.Burning()

    /** Blocks its light has burnt through since its crystal last paid a charge. */
    private var burntSincePaid = 0

    /** What the crystal joined to it arms its laser with, as last counted. */
    private var arc: Arc? = null

    /** What it put into the conduit at its front last tick, or null while it feeds none. Never saved. */
    var fedOn: Light? = null
        private set

    override var carried: CarriedLight? = null
        private set

    /** A beam travelling the way it faces has come in at its back. */
    override fun takeBeam(source: BlockPos, travelling: Direction, light: Light, diffuse: Boolean, until: Long) {
        if (travelling == blockState.getValue(AstriteEmitterBlock.FACING)) atItsBack.take(source, travelling, light, diffuse, until)
    }

    fun tick(level: ServerLevel) {
        val feedsAConduit = level.getBlockState(worldPosition.relative(blockState.getValue(AstriteEmitterBlock.FACING))).block is OpticalConduitBlock
        showInState(level, feedsAConduit)
        fedOn = if (feedsAConduit) fed(level)?.copy(arc = null) else null
        carry(level, if (feedsAConduit) LightNetworks.carriedFrom(level, worldPosition) else null)
        val traced = if (feedsAConduit) BeamPath.DARK else traced(level)
        Beam.deliver(level, worldPosition, traced)
        ArmedBeams.harm(level, traced)
        Daylight.burnAlong(level, traced)
        AstriteGolem.chargeAlong(level, traced)
        burning.tick(level, traced)
        if (traced.segments == path.segments) return
        path = traced
        setChanged()
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    private fun traced(level: ServerLevel): BeamPath {
        val laser = fed(level) ?: return BeamPath.DARK
        return Beam.trace(level, worldPosition, blockState.getValue(AstriteEmitterBlock.FACING), laser, RANGE, diffuse = false)
    }

    /**
     * The light it gives this tick, by a beam at its back that it has not focused already and from the network it draws on
     * where it does not feed that network itself, or null while dark or put out.
     */
    private fun fed(level: ServerLevel): Light? {
        val fromTheNetwork = LightNetworks.lightFor(level, worldPosition)
        val fromItsBack = atItsBack.lightAt(level.gameTime, refusing = setOf(worldPosition))
        val fed = Light.together(listOfNotNull(fromItsBack, fromTheNetwork))
        val isPutOut = level.hasNeighborSignal(worldPosition)
        if (fed == null || isPutOut) return null
        if (level.gameTime % ArmedBeams.COUNTED_EVERY == 0L) arc = ArmedBeams.arcFrom(level, worldPosition)
        return fed.copy(colour = crystal ?: fed.colour, arc = arc, focusedBy = fed.focusedBy + worldPosition)
    }

    /**
     * Shows in its state the crystal it holds, however it was slotted in or taken out, and whether a conduit is at its
     * front, however it came or went.
     */
    private fun showInState(level: ServerLevel, conduitAtFront: Boolean) {
        val shown = blockState
            .setValue(AstriteEmitterBlock.CRYSTAL, SlottedCrystal.of(crystal))
            .setValue(AstriteEmitterBlock.CONDUIT_AT_FRONT, conduitAtFront)
        if (shown != blockState) level.setBlock(worldPosition, shown, Block.UPDATE_ALL)
    }

    private fun carry(level: ServerLevel, carriedNow: CarriedLight?) {
        if (carriedNow == carried) return
        carried = carriedNow
        setChanged()
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    /** A block its light burnt through, paid for with a charge from the crystal powering it every so many. */
    fun burntThrough(level: ServerLevel) {
        burntSincePaid++
        if (burntSincePaid < ArmedBeams.BURNT_FOR_A_CHARGE) return
        burntSincePaid = 0
        spendACharge(level)
    }

    /** One charge from the crystal powering it, for burning done — and the arc it gives counted again. */
    fun spendACharge(level: ServerLevel) {
        Arcs.spendACharge(level, MachineNeed.POWER.meetingAround(level, listOf(worldPosition)))
        arc = ArmedBeams.arcFrom(level, worldPosition)
    }

    override fun getDisplayName(): Component = blockState.block.name

    override fun createMenu(containerId: Int, inventory: Inventory, player: Player): AbstractContainerMenu =
        AstriteEmitterMenu(containerId, inventory, lens, needReadings)

    private val lens = CrystalSlotContainer(this, { Container.stillValidBlockEntity(this, it) }) {
        setChanged()
        level?.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    /** Light, which it reads itself, and the power arming it. Read live, so it needs no syncing of its own. */
    private val needReadings = NeedReadings { need ->
        val level = level as? ServerLevel
        when {
            level == null -> null
            need == MachineNeed.LIGHT -> if (isFed(level)) NeedMet.MET else NeedMet.MISSING
            need == MachineNeed.POWER -> need.howMetAround(level, listOf(worldPosition))
            else -> null
        }
    }

    /** Whether light reaches it now, by a beam at its back or its network, whether or not a signal puts it out. */
    private fun isFed(level: ServerLevel): Boolean =
        atItsBack.lightAt(level.gameTime, refusing = setOf(worldPosition)) != null || LightNetworks.lightFor(level, worldPosition) != null

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        level?.let {
            CrystalHolder.drop(this, it, pos)
            burning.stopAll(it)
        }
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        crystal = CrystalHolder.load(input)
        burntSincePaid = input.getIntOr(BURNT_KEY, 0)
        path = BeamPath(input.read(SEGMENTS_KEY, BeamSegment.CODEC.listOf()).orElse(emptyList()), emptyList())
        carried = input.read(CARRIED_KEY, CarriedLight.CODEC).orElse(null)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        CrystalHolder.save(this, output)
        if (burntSincePaid > 0) output.putInt(BURNT_KEY, burntSincePaid)
        if (path.segments.isNotEmpty()) output.store(SEGMENTS_KEY, BeamSegment.CODEC.listOf(), path.segments)
        carried?.let { output.store(CARRIED_KEY, CarriedLight.CODEC, it) }
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries)

    private companion object {
        const val SEGMENTS_KEY = "beam"
        const val BURNT_KEY = "burnt_since_paid"
        const val CARRIED_KEY = "carried"
        const val RANGE = 32
    }
}
