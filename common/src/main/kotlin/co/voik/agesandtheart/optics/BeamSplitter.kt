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
import net.minecraft.world.level.block.Mirror as BlockMirror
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

/**
 * The faces of a splitter or merger: the straight face (`first`), where its fixed focuser is, on the axis a beam
 * carries straight along, and the turned face (`second`), at right angles to it.
 */
object HalfSilvered {
    val FACES: EnumProperty<Mirror> = EnumProperty.create("faces", Mirror::class.java)
}

/**
 * A splitter or merger, in the horizontal or the vertical [plane], housed as a reflector is, its handle at one end of
 * its pivot and its base at the other. Its fixed focuser never moves once placed, pointing away from the player
 * where it [fixedFacesAway] and toward them otherwise; its two turning focusers start one opposite it and the other at
 * the player's left, and using it goes round where they stand ([TurningFocusers]), sneaking back.
 */
abstract class FocusedOpticBlock(
    properties: Properties,
    val plane: OpticPlane,
    private val fixedFacesAway: Boolean,
) : BaseEntityBlock(properties) {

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

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = ReflectorBlock.carried(state, HalfSilvered.FACES, rotation::rotate)

    override fun mirror(state: BlockState, mirror: BlockMirror): BlockState = ReflectorBlock.carried(state, HalfSilvered.FACES, mirror::mirror)

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val faces = TurningFocusers.placed(plane, context, fixedFacesAway)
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

    fun focusing(state: BlockState): Focusing {
        val faces = state.getValue(HalfSilvered.FACES)
        val left = TurningFocusers.leftOf(faces, state.getValue(ReflectorBlock.INVERTED), fixedFacesAway)
        return TurningFocusers.focusingOf(faces, left, state.getValue(TurningFocusers.ACROSS))
    }

    /** [state] with its turning focusers where [focusing] puts them. */
    fun focused(state: BlockState, focusing: Focusing): BlockState {
        val faces = state.getValue(HalfSilvered.FACES)
        val left = TurningFocusers.leftOf(faces, state.getValue(ReflectorBlock.INVERTED), fixedFacesAway)
        return TurningFocusers.focused(state, faces, left, focusing)
    }

    /** The faces its turning focusers stand at in [state]. */
    fun turningFaces(state: BlockState): List<Direction> {
        val faces = state.getValue(HalfSilvered.FACES)
        val left = TurningFocusers.leftOf(faces, state.getValue(ReflectorBlock.INVERTED), fixedFacesAway)
        return TurningFocusers.facesOf(faces, left, focusing(state))
    }
}

/**
 * A beam splitter: a beam coming in at its input, its fixed focuser, leaves by its two outputs at half its intensity
 * each. A beam reaching any other face stops. Placed with its input toward the player.
 */
class BeamSplitterBlock(properties: Properties, plane: OpticPlane) :
    FocusedOpticBlock(properties, plane, fixedFacesAway = false) {

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = BeamSplitterBlockEntity(pos, state)

    companion object {
        /** Where a beam travelling [direction] into a splitter in [state] leaves it, or null where it stops. */
        fun waysOut(state: BlockState, direction: Direction): List<Direction>? {
            val splitter = state.block as? BeamSplitterBlock ?: return null
            val cameInByTheInput = direction.opposite == state.getValue(HalfSilvered.FACES).first
            return if (cameInByTheInput) splitter.turningFaces(state) else null
        }
    }
}

/**
 * A beam merger: beams coming in at its two inputs, its turning focusers, leave together by its output, its fixed
 * focuser, their intensities added and their colours mixed. Unfocused only where everything reaching it is. Placed
 * with its output away from the player.
 */
class BeamMergerBlock(properties: Properties, plane: OpticPlane) :
    FocusedOpticBlock(properties, plane, fixedFacesAway = true) {

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = BeamMergerBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(
        level: Level,
        state: BlockState,
        type: BlockEntityType<T>,
    ): BlockEntityTicker<T>? =
        if (level.isClientSide) createTickerHelper(type, Optics.MERGER_ENTITY) { tickedIn, _, _, merger ->
            ArmedBeams.sparkAlong(tickedIn, merger.path.segments, tickedIn.random)
            OpticPorts.fizzleAt(tickedIn, merger.path, tickedIn.random)
            LaserHums.tick(merger)
        }
        else createTickerHelper(type, Optics.MERGER_ENTITY) { tickedIn, _, _, merger ->
            merger.tick(tickedIn as ServerLevel)
        }
}

/** A block entity drawn with its focusers turning ([FocuserTurning]). */
interface TurnsFocusers {
    /** The client's record of its turning focusers turning. Never saved. */
    val focuserTurning: FocuserTurning
}

/** Only so the client can draw a splitter's outputs turning; it keeps nothing. */
class BeamSplitterBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Optics.SPLITTER_ENTITY, pos, state), TurnsFocusers {
    override val focuserTurning = FocuserTurning(leftTurn = -FocuserTurning.QUARTER_TURN)
}

class BeamMergerBlockEntity(pos: BlockPos, state: BlockState) :
    BlockEntity(Optics.MERGER_ENTITY, pos, state), ShinesABeam, TakesBeams, TurnsFocusers {

    override val focuserTurning = FocuserTurning(leftTurn = FocuserTurning.QUARTER_TURN)

    override var path: BeamPath = BeamPath.DARK
        private set

    private val coming = IncomingBeams()

    private val burning = ArmedBeams.Burning()

    private val faces: Mirror get() = blockState.getValue(HalfSilvered.FACES)

    /** A beam coming in at either of the faces it takes light by ([OpticPorts]). */
    override fun takeBeam(source: BlockPos, travelling: Direction, light: Light, diffuse: Boolean, until: Long) {
        if (!OpticPorts.refuses(blockState, travelling)) coming.take(source, travelling, light, diffuse, until)
    }

    fun tick(level: ServerLevel) {
        OpticsMap.of(level).sourceTicked(level, worldPosition)
        val traced = traced(level)
        Beam.deliver(level, worldPosition, traced)
        ArmedBeams.harm(level, traced.segments)
        Daylight.burnAlong(level, traced.segments)
        AstriteGolem.chargeAlong(level, traced.segments)
        burning.tick(level, traced)
        if (traced.segments == path.segments) return
        path = traced
        setChanged()
        level.sendBlockUpdated(worldPosition, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    private fun traced(level: ServerLevel): BeamPath {
        val merged = coming.lightAt(level.gameTime) ?: return BeamPath.DARK
        val diffuse = coming.isAllDiffuseAt(level.gameTime)
        val range = if (diffuse) Beam.DIFFUSE_RANGE else Beam.LASER_RANGE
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
    }
}
