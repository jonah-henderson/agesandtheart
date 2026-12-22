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
import net.minecraft.world.level.block.PipeBlock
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
 * A rail support's squared part: a cap at the top of its cell, under the rail it grips, or at the bottom, over it, with arms
 * out to the solid blocks and the supports gripping the same way beside it and a leg to what is beyond it, away from the
 * rail. Its bracket and spars are drawn with the span. It is kept by the track, and pops off when its span goes or moves off it.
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

        /** The way from a support gripping [grip] away from its rail. */
        fun awayFromTheRail(grip: SupportGrip): Direction = when (grip) {
            SupportGrip.BOTTOM -> Direction.DOWN
            SupportGrip.TOP -> Direction.UP
        }

        /** Whether a support gripping [grip] in [cell] joins what is toward [direction]: a solid face, or a support. */
        private fun joins(level: BlockGetter, cell: BlockPos, direction: Direction, grip: SupportGrip): Boolean {
            val isUpOrDown = direction.axis.isVertical
            if (isUpOrDown && direction != awayFromTheRail(grip)) return false
            val neighbourCell = cell.relative(direction)
            val neighbour = level.getBlockState(neighbourCell)
            val isASupportGrippingAlike = neighbour.block is RailSupportBlock && (isUpOrDown || neighbour.getValue(GRIPS) == grip)
            val isASolidFace = !Block.isExceptionForConnection(neighbour) && neighbour.isFaceSturdy(level, neighbourCell, direction.opposite)
            return isASupportGrippingAlike || isASolidFace
        }

        /** Its parts in pixels, for a support gripping the bottom of its rail; one gripping the top is the same upside down. */
        private const val CAP_LOW = 5.0
        private const val CAP_HIGH = 11.0
        private const val CAP_BOTTOM = 11.0
        private const val ARM_LOW = 6.0
        private const val ARM_HIGH = 10.0
        private const val ARM_BOTTOM = 12.0
        private const val ARM_TOP = 15.0
        private const val LEG_LOW = 6.0
        private const val LEG_HIGH = 10.0
        private const val CELL = 16.0

        private fun boxUpright(grip: SupportGrip, x1: Double, y1: Double, z1: Double, x2: Double, y2: Double, z2: Double): VoxelShape = when (grip) {
            SupportGrip.BOTTOM -> Block.box(x1, y1, z1, x2, y2, z2)
            SupportGrip.TOP -> Block.box(x1, CELL - y2, z1, x2, CELL - y1, z2)
        }

        private fun armToward(direction: Direction, grip: SupportGrip): VoxelShape = when (direction) {
            Direction.NORTH -> boxUpright(grip, ARM_LOW, ARM_BOTTOM, 0.0, ARM_HIGH, ARM_TOP, CAP_LOW)
            Direction.SOUTH -> boxUpright(grip, ARM_LOW, ARM_BOTTOM, CAP_HIGH, ARM_HIGH, ARM_TOP, CELL)
            Direction.WEST -> boxUpright(grip, 0.0, ARM_BOTTOM, ARM_LOW, CAP_LOW, ARM_TOP, ARM_HIGH)
            Direction.EAST -> boxUpright(grip, CAP_HIGH, ARM_BOTTOM, ARM_LOW, CELL, ARM_TOP, ARM_HIGH)
            Direction.UP, Direction.DOWN -> boxUpright(grip, LEG_LOW, 0.0, LEG_LOW, LEG_HIGH, CAP_BOTTOM, LEG_HIGH)
        }

        private val SHAPES = HashMap<BlockState, VoxelShape>()

        private fun shapeOf(state: BlockState): VoxelShape = synchronized(SHAPES) {
            SHAPES.getOrPut(state) {
                val grip = state.getValue(GRIPS)
                val cap = boxUpright(grip, CAP_LOW, CAP_BOTTOM, CAP_LOW, CAP_HIGH, CELL, CAP_HIGH)
                Direction.entries.filter { state.getValue(joinedToward(it)) }.fold(cap) { shape, direction -> Shapes.or(shape, armToward(direction, grip)) }
            }
        }

        /** The face of [grip]'s cap its spars leave from, in [cell]: the top of one gripping the bottom of its rail. */
        fun capFaceOf(cell: BlockPos, grip: SupportGrip): Vec3 = when (grip) {
            SupportGrip.BOTTOM -> Vec3(cell.x + 0.5, cell.y + 1.0, cell.z + 0.5)
            SupportGrip.TOP -> Vec3(cell.x + 0.5, cell.y.toDouble(), cell.z + 0.5)
        }

        /** Where [grip]'s cap stands in [cell], in the world. */
        fun capOf(cell: BlockPos, grip: SupportGrip): AABB = boxUpright(grip, CAP_LOW, CAP_BOTTOM, CAP_LOW, CAP_HIGH, CELL, CAP_HIGH).bounds().move(cell)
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
            RailSupports.placesAlong(Track(network.pointsOf(link)), RailSupports.gripsOn(link.gauge)).filter { isNear(it) && isFree(it) }.map { Free(link, it) }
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
