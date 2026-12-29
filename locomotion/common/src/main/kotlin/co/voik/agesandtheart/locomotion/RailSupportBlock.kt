package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.RailSupport
import co.voik.agesandtheart.locomotion.track.RailSupports
import co.voik.agesandtheart.locomotion.track.SupportGrip
import co.voik.agesandtheart.locomotion.track.SupportPlace
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.util.RandomSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.ScheduledTickAccess
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.IronBarsBlock
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.SupportType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * A rail support's squared part: a cap against the side of its cell the rail it grips is on, with arms out to what is beside
 * it and a leg to what is beyond it, away from the rail: whatever a fence, a wall or a pane would join, the guy wire
 * hooks hung on it, and the supports gripping the same way. Its bracket and spars are drawn with the span, and its arms on to a post in the next cell. It is
 * kept by the track, and pops off when its span goes or moves off it.
 */
class RailSupportBlock(properties: Properties) : Block(properties) {

    init {
        registerDefaultState(
            Direction.entries.fold(stateDefinition.any().setValue(GRIPS, SupportGrip.BOTTOM).setValue(LOOKED, false)) { state, direction ->
                state.setValue(joinedToward(direction), false)
            },
        )
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(GRIPS, LOOKED, *PipeBlock.PROPERTY_BY_DIRECTION.values.toTypedArray())
    }

    /** The support gripping [grip] as it stands in [cell], joined to what is round it. */
    fun placedState(level: BlockGetter, cell: BlockPos, grip: SupportGrip): BlockState =
        Direction.entries.fold(defaultBlockState().setValue(GRIPS, grip)) { state, direction ->
            state.setValue(joinedToward(direction), joins(level, cell, direction, grip))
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
    ): BlockState = state.setValue(joinedToward(directionToNeighbour), joins(level, pos, directionToNeighbour, state.getValue(GRIPS)))

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = shapeOf(state)

    override fun isRandomlyTicking(state: BlockState): Boolean = true

    /** A support the track does not keep, gripping as it does, is popped off: one whose span went while it was not loaded. */
    override fun randomTick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        val kept = Tracks.of(level).network.supports[pos]
        if (kept?.grip != state.getValue(GRIPS)) level.destroyBlock(pos, true)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        Tracks.of(level).removeSupport(pos)
    }

    companion object {
        val GRIPS: EnumProperty<SupportGrip> = EnumProperty.create("grips", SupportGrip::class.java)

        /** Whether it has a look set by hand, so that its model draws nothing and it is drawn with its span instead. */
        val LOOKED: BooleanProperty = BooleanProperty.create("looked")

        private fun joinedToward(direction: Direction): BooleanProperty =
            requireNotNull(PipeBlock.PROPERTY_BY_DIRECTION[direction]) { "every direction has a property" }

        /** Whether a support gripping [grip] in [cell] joins what is toward [direction]. */
        private fun joins(level: BlockGetter, cell: BlockPos, direction: Direction, grip: SupportGrip): Boolean {
            if (direction == grip.away.opposite) return false
            val neighbourCell = cell.relative(direction)
            val neighbour = level.getBlockState(neighbourCell)
            if (neighbour.block is RailSupportBlock) return direction == grip.away || neighbour.getValue(GRIPS) == grip
            val hasAFaceToMeet = !isExceptionForConnection(neighbour) && neighbour.isFaceSturdy(level, neighbourCell, direction.opposite, supportWanted(direction))
            return hasAFaceToMeet || isAPostToward(neighbour, direction) || isAHookHungOnIt(neighbour, direction)
        }

        /** Whether [neighbour], toward [direction] from a support, is a guy wire hook hanging on that support. */
        private fun isAHookHungOnIt(neighbour: BlockState, direction: Direction): Boolean =
            neighbour.block is GuyWireHookBlock && neighbour.getValue(GuyWireHookBlock.FACING) == direction

        /** What is above or below need only hold up a post, as a fence's top does; what is beside must be a whole face, as fences ask. */
        private fun supportWanted(direction: Direction): SupportType = if (direction.axis.isVertical) SupportType.CENTER else SupportType.FULL

        /** Whether [neighbour], toward [direction], is a post, or a pane or a gate, that a fence, a wall or a pane would join from beside it. */
        private fun isAPostToward(neighbour: BlockState, direction: Direction): Boolean {
            if (direction.axis.isVertical) return false
            val block = neighbour.block
            val isAGateAcross = block is FenceGateBlock && FenceGateBlock.connectsToDirection(neighbour, direction)
            return neighbour.`is`(BlockTags.FENCES) || neighbour.`is`(BlockTags.WALLS) || block is IronBarsBlock || isAGateAcross
        }

        /** Its parts in pixels: how far off its cell's sides each keeps, and how far toward the rail or a neighbour it reaches, from the far side of the cell. */
        private const val CAP_INSET = 5.0
        private const val CAP_FROM = 11.0
        private const val ARM_INSET = 6.0
        private const val ARM_FROM_THE_FAR_SIDE = 12.0
        private const val ARM_TO_THE_RAIL_SIDE = 15.0
        private const val CELL = 16.0
        private const val HALF_A_CELL = 0.5

        /** A part reaching [from] to [to] pixels across its cell [toward] a side of it. */
        private class Reach(val toward: Direction, val from: Double, val to: Double) {
            val isPositive: Boolean get() = toward.axisDirection == Direction.AxisDirection.POSITIVE
            val least: Double get() = if (isPositive) from else CELL - to
            val most: Double get() = if (isPositive) to else CELL - from
        }

        /** A box as each of [reaches] says, and [inset] pixels off its cell's sides any other way. */
        private fun boxOf(inset: Double, vararg reaches: Reach): VoxelShape {
            fun along(axis: Direction.Axis) = reaches.firstOrNull { it.toward.axis == axis }
            fun least(axis: Direction.Axis) = along(axis)?.least ?: inset
            fun most(axis: Direction.Axis) = along(axis)?.most ?: (CELL - inset)
            return Block.box(
                least(Direction.Axis.X), least(Direction.Axis.Y), least(Direction.Axis.Z),
                most(Direction.Axis.X), most(Direction.Axis.Y), most(Direction.Axis.Z),
            )
        }

        private fun capOf(grip: SupportGrip): VoxelShape = boxOf(CAP_INSET, Reach(grip.away.opposite, CAP_FROM, CELL))

        private fun armToward(direction: Direction, grip: SupportGrip): VoxelShape {
            if (direction == grip.away) return boxOf(ARM_INSET, Reach(grip.away.opposite, 0.0, CAP_FROM))
            return boxOf(ARM_INSET, Reach(direction, CAP_FROM, CELL), Reach(grip.away.opposite, ARM_FROM_THE_FAR_SIDE, ARM_TO_THE_RAIL_SIDE))
        }

        private val SHAPES = HashMap<BlockState, VoxelShape>()

        private fun shapeOf(state: BlockState): VoxelShape = synchronized(SHAPES) {
            SHAPES.getOrPut(state) {
                val grip = state.getValue(GRIPS)
                Direction.entries.filter { state.getValue(joinedToward(it)) }.fold(capOf(grip)) { shape, direction -> Shapes.or(shape, armToward(direction, grip)) }
            }
        }

        /** The middle of the face of [grip]'s cap its spars leave from, in [cell]: the side of its cell its rail is on. */
        fun capFaceOf(cell: BlockPos, grip: SupportGrip): Vec3 = Vec3.atCenterOf(cell).subtract(grip.away.unitVec3.scale(HALF_A_CELL))

        /** Where [grip]'s cap stands in [cell], in the world. */
        fun capOf(cell: BlockPos, grip: SupportGrip): AABB = capOf(grip).bounds().move(cell)

        /**
         * What each arm of the support standing in [cell] as [state] is short of the post beside it that it joins, in the world:
         * no fence puts out an arm to a support, so the support's goes on to its post.
         */
        fun gapsToPosts(state: BlockState, cell: BlockPos, level: BlockGetter): List<AABB> {
            val grip = state.getValue(GRIPS)
            return Direction.entries.filter { state.getValue(joinedToward(it)) }.mapNotNull { direction ->
                val neighbourCell = cell.relative(direction)
                val neighbour = level.getBlockState(neighbourCell)
                if (!isAPostToward(neighbour, direction)) return@mapNotNull null
                val arm = armToward(direction, grip).bounds().move(cell)
                val length = arm.max(direction.axis) - arm.min(direction.axis)
                val outward = direction.unitVec3
                val from = arm.center.add(outward.scale(length / 2))
                val middle = from.add(outward.scale(HALF_A_CELL))
                val met = neighbour.getShape(level, neighbourCell).clip(from, middle, neighbourCell)?.location ?: middle
                val gap = met.distanceTo(from)
                val toItsEnd = outward.scale(-length)
                val endOfTheArm = arm.contract(toItsEnd.x, toItsEnd.y, toItsEnd.z)
                if (gap < SMALLEST_GAP) null else endOfTheArm.expandTowards(outward.scale(gap))
            }
        }

        private const val SMALLEST_GAP = 1.0 / 64
    }
}

/** A rail support, put only by using it on a span: in the place along it aimed at, where one of the ghosts shown stands. */
class RailSupportItem(private val support: RailSupportBlock, properties: Properties) : BlockItem(support, properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return InteractionResult.FAIL
        val reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition)
        return placed(context.level, player, context.hand, reachedABlockAt) ?: InteractionResult.FAIL
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult =
        placed(level, player, hand, reachedABlockAt = null) ?: InteractionResult.PASS

    private fun placed(level: Level, player: Player, hand: InteractionHand, reachedABlockAt: Double?): InteractionResult? {
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val aimed = SupportPlacing.aimed(Aim.of(player), network, level, reachedABlockAt) ?: return null
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val cell = aimed.place.cell
        val state = support.placedState(level, cell, aimed.place.grip)
        level.setBlock(cell, state, Block.UPDATE_ALL)
        Tracks.of(level).addSupport(cell, RailSupport(aimed.link.spanned, aimed.place.grip))
        val sound = state.soundType
        level.playSound(null, cell, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch * PITCHED)
        player.getItemInHand(hand).consume(1, player)
        return InteractionResult.SUCCESS
    }

    companion object {
        private const val PITCHED = 0.8f
    }
}

/** Where a rail support can go near a player, and which of those places they aim at; the same on both sides. */
object SupportPlacing {
    /** How far behind the block aimed at a place may be, and how much bigger than its cap it is to aim at. */
    private const val BEHIND_A_BLOCK = 0.1
    private const val EASED_BY = 0.06

    /** A place a support can go beside [link]. */
    class Free(val link: Link, val place: SupportPlace) {
        val marker: AABB get() = RailSupportBlock.capOf(place.cell, place.grip)
    }

    /** Every place within [aim]'s reach, beside a span other than a turntable's spoke, a support can go: its cell free. */
    fun freeNear(aim: Aim, network: TrackNetwork, level: Level): List<Free> {
        fun isWithinReach(link: Link): Boolean {
            val from = network.pointOf(link.from.anchor)
            val to = network.pointOf(link.to.anchor)
            val span = from.distanceTo(to)
            return from.distanceTo(aim.eye) < span + aim.reach + 1 || to.distanceTo(aim.eye) < span + aim.reach + 1
        }
        fun isNear(place: SupportPlace) = place.cell.distToCenterSqr(aim.eye) < (aim.reach + 1) * (aim.reach + 1)
        fun isFree(place: SupportPlace) = place.cell !in network.supports && level.getBlockState(place.cell).canBeReplaced()
        return network.links.filter { !network.isASpoke(it) && isWithinReach(it) }.flatMap { link ->
            RailSupports.placesAlong(network.spanTrackOf(link), link.gauge, near = aim.eye, within = aim.reach + 1).filter { isNear(it) && isFree(it) }.map { Free(link, it) }
        }
    }

    /** The free place [aim] meets first, not behind a block it reached [reachedABlockAt] away. */
    fun aimed(aim: Aim, network: TrackNetwork, level: Level, reachedABlockAt: Double?): Free? = aimedAmong(freeNear(aim, network, level), aim, reachedABlockAt)

    fun aimedAmong(free: List<Free>, aim: Aim, reachedABlockAt: Double?): Free? {
        val nearerThan = reachedABlockAt?.plus(BEHIND_A_BLOCK) ?: aim.reach
        return free.mapNotNull { place -> place.marker.inflate(EASED_BY).clip(aim.eye, aim.end).orElse(null)?.let { place to it.distanceTo(aim.eye) } }
            .filter { (_, distance) -> distance <= nearerThan }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    }
}
