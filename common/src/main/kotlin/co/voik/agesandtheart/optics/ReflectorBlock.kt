package co.voik.agesandtheart.optics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Mirror as BlockMirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * Two open faces at right angles, joined by a mirror: a beam entering by one leaves by the other, and a beam meeting
 * any other face stops. Its [plane] says which faces it is placed joining. Using it pushes the mirror a quarter turn
 * about its pivot, the way the player's look would turn it, as a book wheel is pushed. Its base stands at one end of
 * the pivot and its handle at the other, the base against what it was placed on where that lies along the pivot.
 */
class ReflectorBlock(properties: Properties, val plane: OpticPlane) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(
            stateDefinition.any()
                .setValue(MIRROR, OpticPlane.resting(plane))
                .setValue(PIECE, OpticPiece.STAND)
                .setValue(INVERTED, false),
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(MIRROR, PIECE, INVERTED)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = carried(state, MIRROR, rotation::rotate)

    override fun mirror(state: BlockState, mirror: BlockMirror): BlockState = carried(state, MIRROR, mirror::mirror)

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = ReflectorBlockEntity(pos, state)

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val mirror = plane.placed(context)
        val inverted = isPlacedInverted(context, mirror.pivot)
        return defaultBlockState().setValue(MIRROR, mirror).setValue(INVERTED, inverted)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult {
        val mirror = state.getValue(MIRROR)
        val turnsBack = pushTurnsBack(mirror.pivot, Vec3.atCenterOf(pos), player.eyePosition, hitResult.location)
            ?: return InteractionResult.PASS
        val turned = mirror.turned(back = turnsBack)
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(MIRROR, turned), UPDATE_ALL)
            level.playSound(null, pos, SoundEvents.SPYGLASS_USE, SoundSource.BLOCKS, 1f, 1f)
        }
        return InteractionResult.SUCCESS
    }

    /** The faces a mirror joins; which is [first] matters only to a splitter or merger, whose straight face it is. */
    enum class Mirror(val first: Direction, val second: Direction) : StringRepresentable {
        DOWN_NORTH(Direction.DOWN, Direction.NORTH),
        DOWN_SOUTH(Direction.DOWN, Direction.SOUTH),
        DOWN_WEST(Direction.DOWN, Direction.WEST),
        DOWN_EAST(Direction.DOWN, Direction.EAST),
        UP_NORTH(Direction.UP, Direction.NORTH),
        UP_SOUTH(Direction.UP, Direction.SOUTH),
        UP_WEST(Direction.UP, Direction.WEST),
        UP_EAST(Direction.UP, Direction.EAST),
        NORTH_DOWN(Direction.NORTH, Direction.DOWN),
        NORTH_UP(Direction.NORTH, Direction.UP),
        NORTH_WEST(Direction.NORTH, Direction.WEST),
        NORTH_EAST(Direction.NORTH, Direction.EAST),
        SOUTH_DOWN(Direction.SOUTH, Direction.DOWN),
        SOUTH_UP(Direction.SOUTH, Direction.UP),
        SOUTH_WEST(Direction.SOUTH, Direction.WEST),
        SOUTH_EAST(Direction.SOUTH, Direction.EAST),
        WEST_DOWN(Direction.WEST, Direction.DOWN),
        WEST_UP(Direction.WEST, Direction.UP),
        WEST_NORTH(Direction.WEST, Direction.NORTH),
        WEST_SOUTH(Direction.WEST, Direction.SOUTH),
        EAST_DOWN(Direction.EAST, Direction.DOWN),
        EAST_UP(Direction.EAST, Direction.UP),
        EAST_NORTH(Direction.EAST, Direction.NORTH),
        EAST_SOUTH(Direction.EAST, Direction.SOUTH),
        ;

        override fun getSerializedName(): String = "${first.serializedName}_${second.serializedName}"

        /** The axis it turns about, square to both its faces. */
        val pivot: Direction.Axis get() = Direction.Axis.entries.first { it != first.axis && it != second.axis }

        /** A quarter turn about its [pivot], or [back] the other way, which never takes it out of its plane. */
        fun turned(back: Boolean): Mirror {
            fun turn(face: Direction) = if (back) face.getCounterClockWise(pivot) else face.getClockWise(pivot)
            return of(turn(first), turn(second))
        }

        companion object {
            fun of(first: Direction, second: Direction): Mirror =
                entries.first { it.first == first && it.second == second }
        }
    }

    companion object {
        val MIRROR: EnumProperty<Mirror> = EnumProperty.create("mirror", Mirror::class.java)
        val PIECE: EnumProperty<OpticPiece> = EnumProperty.create("piece", OpticPiece::class.java)

        /** Whether its handle is at its pivot's negative end (down, north or west) and its base at the positive. */
        val INVERTED: BooleanProperty = BooleanProperty.create("inverted")

        /**
         * Whether a housed optic pivoting about [pivot] is placed [INVERTED]: where what it was placed against lies
         * along its pivot, its base stands against that, and its handle at the other end.
         */
        fun isPlacedInverted(context: BlockPlaceContext, pivot: Direction.Axis): Boolean {
            val handle = context.clickedFace
            val placedAgainstAnEnd = handle.axis == pivot
            return placedAgainstAnEnd && handle.axisDirection == Direction.AxisDirection.NEGATIVE
        }

        /** The end of [pivot] a housed optic's handle is at. */
        fun handleAt(pivot: Direction.Axis, inverted: Boolean): Direction {
            val end = if (inverted) Direction.AxisDirection.NEGATIVE else Direction.AxisDirection.POSITIVE
            return Direction.fromAxisAndDirection(pivot, end)
        }

        /** A housed optic in [state], whose faces are its [faces], with each face and its handle where [to] carries them. */
        fun carried(state: BlockState, faces: EnumProperty<Mirror>, to: (Direction) -> Direction): BlockState {
            val was = state.getValue(faces)
            val handle = to(handleAt(was.pivot, state.getValue(INVERTED)))
            return state.setValue(faces, Mirror.of(to(was.first), to(was.second)))
                .setValue(INVERTED, handle.axisDirection == Direction.AxisDirection.NEGATIVE)
        }

        /**
         * Whether a push at [point], looked at from [eye], turns a mirror pivoting about [pivot] through [middle] back
         * ([Mirror.turned]): its turn about the pivot taken the positive way, which is back, since a turn clockwise
         * about an axis is a negative one. None where the look meets the pivot.
         */
        fun pushTurnsBack(pivot: Direction.Axis, middle: Vec3, eye: Vec3, point: Vec3): Boolean? {
            val positiveEnd = Direction.fromAxisAndDirection(pivot, Direction.AxisDirection.POSITIVE).unitVec3
            val turn = point.subtract(middle).cross(point.subtract(eye).normalize()).dot(positiveEnd)
            return if (abs(turn) < EDGE_ON) null else turn > 0.0
        }

        private const val EDGE_ON = 1e-6

        /** Where a beam travelling [direction] into a reflector in [state] leaves it, or none where it stops. */
        fun turn(state: BlockState, direction: Direction): Direction? {
            val mirror = state.getValue(MIRROR)
            val enteredBy = direction.opposite
            return when (enteredBy) {
                mirror.first -> mirror.second
                mirror.second -> mirror.first
                else -> null
            }
        }
    }
}

/** Only so the client can draw a reflector's mirror turning; it keeps nothing. */
class ReflectorBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(Optics.REFLECTOR_ENTITY, pos, state), HoldsAMirror {
    override val faces: ReflectorBlock.Mirror get() = blockState.getValue(ReflectorBlock.MIRROR)
    override val isInverted: Boolean get() = blockState.getValue(ReflectorBlock.INVERTED)
    override val turning = MirrorTurning()
}
