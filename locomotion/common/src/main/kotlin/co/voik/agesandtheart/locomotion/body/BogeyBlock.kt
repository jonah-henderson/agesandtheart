package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.OfferRescuePayload
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Mounting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult

/** What of a bogey a state of it draws: all of it, as it stands in the world, or on a moving car its plate and its wheels each apart. */
enum class BogeyPart(private val key: String) : StringRepresentable {
    WHOLE("whole"),
    PLATE("plate"),
    WHEELS("wheels"),
    ;

    override fun getSerializedName(): String = key
}

/**
 * The wheels that hold a car to track of one [gauge], a block of the car's own. One put on track is [MOUNTED]: it stands in
 * the track's own cell, its wheels toward [RAIL] on the rails, the track running along [ALONG]. One put anywhere else is only
 * what it looks like, and the track wrench changes which gauge's bogey it looks like.
 */
open class BogeyBlock(val gauge: Gauge, properties: Properties) : Block(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(RAIL, Direction.DOWN).setValue(ALONG, Direction.Axis.Z).setValue(MOUNTED, false).setValue(PART, BogeyPart.WHOLE))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(RAIL, ALONG, MOUNTED, PART)
    }

    /** Wheels toward the face it was put against, or away from it where the player sneaks, running the way they face, or up a wall. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val rail = if (context.isSecondaryUseActive) context.clickedFace else context.clickedFace.opposite
        val along = if (rail.axis.isVertical) context.horizontalDirection.axis else Direction.Axis.Y
        return defaultBlockState().setValue(RAIL, rail).setValue(ALONG, along)
    }

    /** As it stands on track, its rail toward [rail] and the track along [along]. */
    open fun mountedState(rail: Direction, along: Direction.Axis, partner: Direction? = null): BlockState =
        defaultBlockState().setValue(RAIL, rail).setValue(ALONG, along).setValue(MOUNTED, true)

    /** Picked as the one bogey, whatever gauge it is. */
    override fun getCloneItemStack(level: LevelReader, pos: BlockPos, state: BlockState, includeData: Boolean): ItemStack =
        ItemStack(LocomotionContent.BOGEY)

    /** Used while sneaking on a car standing as blocks, it opens the screen for helping the car, as using a moving car's body does. */
    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult =
        OfferRescuePayload.offerAt(player, pos)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState {
        val along = state.getValue(ALONG)
        val isTurnedAQuarter = rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90
        val turnedAlong = if (isTurnedAQuarter && along.isHorizontal) otherHorizontal(along) else along
        return state.setValue(RAIL, rotation.rotate(state.getValue(RAIL))).setValue(ALONG, turnedAlong)
    }

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = state.setValue(RAIL, mirror.mirror(state.getValue(RAIL)))

    companion object {
        val RAIL: EnumProperty<Direction> = EnumProperty.create("rail", Direction::class.java)
        val ALONG: EnumProperty<Direction.Axis> = EnumProperty.create("along", Direction.Axis::class.java)
        val MOUNTED: BooleanProperty = BooleanProperty.create("mounted")
        val PART: EnumProperty<BogeyPart> = EnumProperty.create("part", BogeyPart::class.java)

        private fun otherHorizontal(axis: Direction.Axis) = if (axis == Direction.Axis.X) Direction.Axis.Z else Direction.Axis.X

        /** How [state] holds a car, in the space it stands in, if it is a bogey put on track. */
        fun mountingOf(state: BlockState): Mounting? {
            val bogey = state.block as? BogeyBlock ?: return null
            return if (state.getValue(MOUNTED)) Mounting(bogey.gauge, state.getValue(RAIL)) else null
        }
    }
}

/**
 * Wheels for wide track, whose line runs along a block's edge: two blocks side by side across it, as a bed is two, each
 * knowing the side its [PARTNER] is on. Broken, both go, and one of them drops.
 */
class WideBogeyBlock(properties: Properties) : BogeyBlock(Gauge.WIDE, properties) {

    init {
        registerDefaultState(defaultBlockState().setValue(PARTNER, Direction.EAST))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(PARTNER)
    }

    /** Its partner to the player's right, where that is free. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val state = super.getStateForPlacement(context) ?: return null
        val rail = state.getValue(RAIL)
        val partner = if (rail.axis.isVertical) context.horizontalDirection.clockWise else rail.clockWise
        val isFree = context.level.getBlockState(context.clickedPos.relative(partner)).canBeReplaced(context)
        return if (isFree) state.setValue(PARTNER, partner) else null
    }

    override fun mountedState(rail: Direction, along: Direction.Axis, partner: Direction?): BlockState =
        super.mountedState(rail, along, null).setValue(PARTNER, partner ?: Direction.EAST)

    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        super.setPlacedBy(level, pos, state, placer, stack)
        if (level.isClientSide) return
        val partner = state.getValue(PARTNER)
        level.setBlock(pos.relative(partner), state.setValue(PARTNER, partner.opposite), UPDATE_ALL)
    }

    override fun updateShape(
        state: BlockState,
        level: LevelReader,
        ticks: ScheduledTickAccess,
        pos: BlockPos,
        direction: Direction,
        neighbourPos: BlockPos,
        neighbourState: BlockState,
        random: RandomSource,
    ): BlockState {
        val isTowardItsPartner = direction == state.getValue(PARTNER)
        val partner = CarriedBlocks.stateAt(level, neighbourPos)
        val isItsPartner = partner.block === this && partner.getValue(PARTNER) == direction.opposite
        return if (isTowardItsPartner && !isItsPartner) Blocks.AIR.defaultBlockState()
        else super.updateShape(state, level, ticks, pos, direction, neighbourPos, neighbourState, random)
    }

    /** Its partner broken with it, dropping where only it drops; one an anchor carries is let go. */
    override fun playerWillDestroy(level: Level, pos: BlockPos, state: BlockState, player: Player): BlockState {
        if (!level.isClientSide) {
            val partner = pos.relative(state.getValue(PARTNER))
            when {
                CarriedBlocks.stateAt(level, partner).block !== this -> Unit
                CarriedBlocks.isCarriedAt(level, partner) -> CarriedBlocks.letGo(level, partner)
                else -> level.destroyBlock(partner, !player.preventsBlockDrops(), player)
            }
        }
        return super.playerWillDestroy(level, pos, state, player)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        super.rotate(state, rotation).setValue(PARTNER, rotation.rotate(state.getValue(PARTNER)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        super.mirror(state, mirror).setValue(PARTNER, mirror.mirror(state.getValue(PARTNER)))

    companion object {
        val PARTNER: EnumProperty<Direction> = EnumProperty.create("partner", Direction::class.java)

        /** The partner of [state] at [position], if it is a wide bogey, taken without a drop as [state] goes from an anchor. */
        fun partnerGoesWith(state: BlockState, position: BlockPos, level: Level) {
            if (state.block !is WideBogeyBlock) return
            val partner = position.relative(state.getValue(PARTNER))
            when {
                CarriedBlocks.stateAt(level, partner).block !is WideBogeyBlock -> Unit
                CarriedBlocks.isCarriedAt(level, partner) -> CarriedBlocks.letGo(level, partner)
                else -> level.destroyBlock(partner, false)
            }
        }
    }
}
