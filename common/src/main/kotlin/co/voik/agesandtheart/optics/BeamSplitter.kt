package co.voik.agesandtheart.optics

import co.voik.agesandtheart.client.LaserHums
import co.voik.agesandtheart.content.AstriteGolem
import co.voik.agesandtheart.optics.ReflectorBlock.Mirror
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
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult

/**
 * The faces of a splitter or merger, which are a half-silvered reflector: the straight face (`first`), on the axis a
 * beam carries straight along, and the turned face (`second`), at right angles to it. A splitter is placed and turned
 * as a reflector of the same plane is, but using the straight face, where its lens is, flips the pane across it: the
 * lens stays, and the turned face goes across to the opposite one.
 */
object HalfSilvered {
    val FACES: EnumProperty<Mirror> = EnumProperty.create("faces", Mirror::class.java)

    fun use(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult {
        val faces = state.getValue(FACES)
        val usedTheLens = hitResult.direction == faces.first
        val turned = if (usedTheLens) faces.flipped() else faces.turned(back = player.isSecondaryUseActive)
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(FACES, turned), Block.UPDATE_ALL)
            level.playSound(null, pos, SoundEvents.SPYGLASS_USE, SoundSource.BLOCKS, 1f, 1f)
        }
        return InteractionResult.SUCCESS
    }
}

/**
 * A beam splitter, in the horizontal or the vertical [plane]: a beam coming in at its straight face goes on through at
 * half its intensity, and the other half turns out of its turned face. A beam reaching any other face stops.
 */
class BeamSplitterBlock(properties: Properties, val plane: OpticPlane) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(HalfSilvered.FACES, OpticPlane.resting(plane)).setValue(ReflectorBlock.PIECE, OpticPiece.STAND))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(HalfSilvered.FACES, ReflectorBlock.PIECE)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = BeamSplitterBlockEntity(pos, state)

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(HalfSilvered.FACES, plane.placed(context))

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult =
        HalfSilvered.use(state, level, pos, player, hitResult)

    companion object {
        /** Where the turned half of a beam travelling [direction] into a splitter in [state] leaves it, or none where it stops. */
        fun turnedOut(state: BlockState, direction: Direction): Direction? {
            val faces = state.getValue(HalfSilvered.FACES)
            return if (direction.opposite == faces.first) faces.second else null
        }
    }
}

/**
 * A beam merger, in the horizontal or the vertical [plane]: beams coming in at its two inputs leave together by its
 * output, its straight face, their intensities added and their colours mixed. Unfocused only where everything
 * reaching it is. Placed with its output away from the player, one input toward them and the other at their left;
 * its output never moves, and using it goes round where its inputs stand ([TurningFocusers]), sneaking back. Housed as
 * a reflector is, its handle at one end of its pivot and its base at the other.
 */
class BeamMergerBlock(properties: Properties, val plane: OpticPlane) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(
            stateDefinition.any()
                .setValue(HalfSilvered.FACES, OpticPlane.resting(plane))
                .setValue(ReflectorBlock.PIECE, OpticPiece.STAND)
                .setValue(ReflectorBlock.INVERTED, false)
                .setValue(TurningFocusers.ACROSS, false),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(HalfSilvered.FACES, ReflectorBlock.PIECE, ReflectorBlock.INVERTED, TurningFocusers.ACROSS)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val faces = TurningFocusers.placed(plane, context, fixedFacesAway = true)
        val inverted = ReflectorBlock.isPlacedInverted(context, faces.pivot)
        val placed = defaultBlockState().setValue(HalfSilvered.FACES, faces).setValue(ReflectorBlock.INVERTED, inverted)
        return focused(placed, Focusing.LEFT)
    }

    override fun useWithoutItem(
        state: BlockState,
        level: Level,
        pos: BlockPos,
        player: Player,
        hitResult: BlockHitResult,
    ): InteractionResult {
        val next = focusing(state).next(back = player.isSecondaryUseActive)
        if (!level.isClientSide) {
            level.setBlock(pos, focused(state, next), Block.UPDATE_ALL)
            level.playSound(null, pos, SoundEvents.SPYGLASS_USE, SoundSource.BLOCKS, 1f, 1f)
        }
        return InteractionResult.SUCCESS
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = BeamMergerBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? =
        if (level.isClientSide) createTickerHelper(type, Optics.MERGER_ENTITY) { tickedIn, _, _, merger ->
            ArmedBeams.sparkAlong(tickedIn, merger.path, tickedIn.random)
            OpticPorts.fizzleAt(tickedIn, merger.path, tickedIn.random)
            LaserHums.tick(merger)
        }
        else createTickerHelper(type, Optics.MERGER_ENTITY) { tickedIn, _, _, merger -> merger.tick(tickedIn as ServerLevel) }

    companion object {
        fun focusing(state: BlockState): Focusing {
            val faces = state.getValue(HalfSilvered.FACES)
            return focusingOf(faces, state.getValue(ReflectorBlock.INVERTED), state.getValue(TurningFocusers.ACROSS))
        }

        /** [state] with its inputs where [focusing] puts them. */
        fun focused(state: BlockState, focusing: Focusing): BlockState {
            val faces = state.getValue(HalfSilvered.FACES)
            return TurningFocusers.focused(state, faces, leftOf(faces, state.getValue(ReflectorBlock.INVERTED)), focusing)
        }

        /** Its left, looking out along its output, the [first][Mirror.first] of its [faces], with its handle up. */
        fun leftOf(faces: Mirror, inverted: Boolean): Direction =
            leftLookingAlong(faces.first, ReflectorBlock.handleAt(faces.pivot, inverted))

        fun focusingOf(faces: Mirror, inverted: Boolean, across: Boolean): Focusing =
            TurningFocusers.focusingOf(faces, leftOf(faces, inverted), across)

        fun facesFor(faces: Mirror, inverted: Boolean, focusing: Focusing): Mirror =
            TurningFocusers.facesFor(faces, leftOf(faces, inverted), focusing)

        /** The faces it takes light in at. */
        fun inputsOf(faces: Mirror, inverted: Boolean, focusing: Focusing): List<Direction> =
            TurningFocusers.facesOf(faces, leftOf(faces, inverted), focusing)
    }
}

/** Only so the client can draw a splitter's mirror turning; it keeps nothing. */
class BeamSplitterBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(Optics.SPLITTER_ENTITY, pos, state), HoldsAMirror {
    override val faces: Mirror get() = blockState.getValue(HalfSilvered.FACES)
    override val isHalfSilvered: Boolean get() = true
    override val turning = MirrorTurning()
}

class BeamMergerBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Optics.MERGER_ENTITY, pos, state), ShinesABeam, TakesBeams {

    /** The client's record of its input focusers turning. Never saved. */
    val focuserTurning = FocuserTurning(leftTurn = FocuserTurning.QUARTER_TURN)

    override var path: BeamPath = BeamPath.DARK
        private set

    private val coming = IncomingBeams()

    private val burning = ArmedBeams.Burning()

    val faces: Mirror get() = blockState.getValue(HalfSilvered.FACES)

    val isInverted: Boolean get() = blockState.getValue(ReflectorBlock.INVERTED)

    /** A beam coming in at either of the faces it takes light by ([OpticPorts]). */
    override fun takeBeam(source: BlockPos, travelling: Direction, light: Light, diffuse: Boolean, until: Long) {
        if (!OpticPorts.refuses(blockState, travelling)) coming.take(source, travelling, light, diffuse, until)
    }

    fun tick(level: ServerLevel) {
        val traced = traced(level)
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
        val merged = coming.lightAt(level.gameTime) ?: return BeamPath.DARK
        val diffuse = coming.isAllDiffuseAt(level.gameTime)
        val range = if (diffuse) DIFFUSE_RANGE else LASER_RANGE
        return Beam.trace(level, worldPosition, faces.first, merged, range, diffuse, startsInTheMiddle = true)
    }

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        level?.let(burning::stopAll)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        path = BeamPath(input.read(SEGMENTS_KEY, BeamSegment.CODEC.listOf()).orElse(emptyList()), emptyList())
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        if (path.segments.isNotEmpty()) output.store(SEGMENTS_KEY, BeamSegment.CODEC.listOf(), path.segments)
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries)

    private companion object {
        const val SEGMENTS_KEY = "beam"
        const val LASER_RANGE = 32
        const val DIFFUSE_RANGE = 16
    }
}
