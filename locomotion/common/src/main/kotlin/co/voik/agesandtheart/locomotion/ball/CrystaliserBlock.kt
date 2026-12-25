package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.Locomotion
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.item.BlockItem
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.optics.CrystalHolder
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.level.block.state.properties.RotationSegment
import net.minecraft.world.level.redstone.Orientation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Makes a crystal ball and drops it onto the gravity track beneath, at rest, when used or when a signal arrives: one at a time,
 * so none is made while the last still sits under it. One that [hasAHarness] keeps one beneath it: used, it seats its user there,
 * and used again or powered, it forms the ball about them.
 */
class CrystaliserBlock(properties: Properties, val hasAHarness: Boolean) : Block(properties), EntityBlock {

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = CrystaliserBlockEntity(pos, state)

    init {
        registerDefaultState(defaultBlockState().setValue(TRIGGERED, false).setValue(ROTATION, 0))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(TRIGGERED, ROTATION)
    }

    override fun rotate(state: BlockState, rotation: Rotation): BlockState =
        state.setValue(ROTATION, rotation.rotate(state.getValue(ROTATION), ROTATIONS))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState =
        state.setValue(ROTATION, mirror.mirror(state.getValue(ROTATION), ROTATIONS))

    /** It as put at [pos] by a player turned to [yaw], in line with any track beneath. */
    fun placedFacing(network: TrackNetwork, pos: BlockPos, yaw: Float): BlockState {
        val facing = facingAlongTrack(network, pos, angleOf(yaw))
        return defaultBlockState().setValue(ROTATION, RotationSegment.convertToSegment(Math.toDegrees(facing).toFloat() - EAST_YAW_BEHIND))
    }

    /** A rime crystal used on it goes into its slot, colouring the balls it makes. */
    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): InteractionResult {
        if (CrystalHolder.colourOf(stack) == null) return InteractionResult.TRY_WITH_EMPTY_HAND
        val crystaliser = level.getBlockEntity(pos) ?: return InteractionResult.TRY_WITH_EMPTY_HAND
        return CrystalHolder.use(crystaliser, stack, player, level, pos)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level is ServerLevel) {
            val isTheHarnessEmpty = harnessOf(level, pos)?.passengers?.isEmpty() ?: true
            val seatsTheUser = hasAHarness && isTheHarnessEmpty && player.vehicle == null
            val crystal = (level.getBlockEntity(pos) as? CrystaliserBlockEntity)?.crystal
            val takesTheCrystalOut = player.isShiftKeyDown && crystal != null
            if (takesTheCrystalOut) return CrystalHolder.use(level.getBlockEntity(pos) ?: return InteractionResult.PASS, ItemStack.EMPTY, player, level, pos)
            if (seatsTheUser) seat(level, pos, player) else makeABall(level, pos, player)
        }
        return InteractionResult.SUCCESS
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, orientation: Orientation?, movedByPiston: Boolean) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston)
        if (level !is ServerLevel) return
        val isPowered = level.hasNeighborSignal(pos)
        if (isPowered == state.getValue(TRIGGERED)) return
        level.setBlock(pos, state.setValue(TRIGGERED, isPowered), UPDATE_CLIENTS)
        if (isPowered) makeABall(level, pos, startedBy = null)
    }

    /** Seats [player] in the harness beneath [pos], or tells them there is no room for it, as where it has been built into. */
    private fun seat(level: ServerLevel, pos: BlockPos, player: Player) {
        val harness = harnessOf(level, pos)?.takeIf { it.passengers.isEmpty() } ?: hungBeneath(level, pos)
        if (harness?.seat(player) != true) player.sendOverlayMessage(message("no_room"))
    }

    /** A crystaliser harness goes only where there is room beneath for its harness. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val level = context.level
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val placed = placedFacing(network, context.clickedPos, context.rotation)
        if (!hasAHarness) return placed
        val harness = LocomotionContent.GRAVITY_BALL.create(level, EntitySpawnReason.TRIGGERED) ?: return placed
        harness.holdBeneath(context.clickedPos)
        return placed.takeIf { level.noCollision(harness.boundingBox) }
    }

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel && hasAHarness) keepAHarness(level, pos)
    }

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? {
        if (level.isClientSide || !hasAHarness) return null
        return BlockEntityTicker { tickedIn, pos, _, _ ->
            if (tickedIn is ServerLevel && tickedIn.gameTime % HARNESS_LOOKED_FOR_EVERY == 0L) keepAHarness(tickedIn, pos)
        }
    }

    /** Hangs an empty harness beneath a crystaliser harness at [pos] where none hangs and no ball is forming there. */
    private fun keepAHarness(level: ServerLevel, pos: BlockPos) {
        if (!isABallAt(level, formedBeneath(pos))) hungBeneath(level, pos)
    }

    private fun isABallAt(level: ServerLevel, formedAt: Vec3): Boolean =
        level.getEntitiesOfClass(GravityBall::class.java, AABB.ofSize(formedAt, ROOM, ROOM, ROOM)).isNotEmpty()

    /** A new empty harness hung beneath [pos], where there is room for it. */
    private fun hungBeneath(level: ServerLevel, pos: BlockPos): GravityBall? {
        val harness = LocomotionContent.GRAVITY_BALL.create(level, EntitySpawnReason.TRIGGERED) ?: return null
        harness.holdBeneath(pos)
        if (!level.noCollision(harness.boundingBox)) return null
        level.addFreshEntity(harness)
        return harness
    }

    /** The harness beneath [pos], if any. */
    private fun harnessOf(level: ServerLevel, pos: BlockPos): GravityBall? =
        level.getEntitiesOfClass(GravityBall::class.java, AABB(pos).expandTowards(0.0, -Gauge.BALL_DIAMETER - 1, 0.0)).firstOrNull { it.heldBy == pos }

    /**
     * Forms a ball about the rider in its harness, if there is one, and drops it onto the gravity track beneath [pos], however
     * far below, set off gently the way whoever [startedBy] it looks along the track; or, with no track beneath, lets it fall
     * where it will.
     */
    private fun makeABall(level: ServerLevel, pos: BlockPos, startedBy: Player?) {
        val network = Tracks.of(level).network
        val formedAt = formedBeneath(pos)
        val beneath = trackBeneath(network, formedAt)
        val middle = beneath?.let { BallRolling.middleOf(network, it) }
        val harness = harnessOf(level, pos)
        val isTheLastStillThere = harness == null && isABallAt(level, formedAt)
        if (isTheLastStillThere) return
        val ball = harness ?: LocomotionContent.GRAVITY_BALL.create(level, EntitySpawnReason.TRIGGERED) ?: return
        val drop = middle?.let { (formedAt.y - it.y).coerceAtLeast(0.0) } ?: 0.0
        val lookingAlong = (startedBy ?: harness?.firstPassenger as? Player)?.lookAngle
        val start = beneath?.let { at -> lookingAlong?.let { look -> nudged(network, at, look) } ?: at }
        ball.colour = (level.getBlockEntity(pos) as? CrystaliserBlockEntity)?.crystal
        ball.setRolling(start, formedAt, FORMS_FOR, dropsFor = ceil(sqrt(2 * drop / FALLS_BY)).toInt())
        if (harness == null) level.addFreshEntity(ball)
        level.playSound(null, formedAt.x, formedAt.y, formedAt.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.0f, 1.0f)
    }

    companion object {
        val TRIGGERED: BooleanProperty = BlockStateProperties.TRIGGERED

        /** The way it faces, as a sign or a head turns. */
        val ROTATION: IntegerProperty = BlockStateProperties.ROTATION_16
        private const val ROTATIONS = 16

        /** How far round from south, where a yaw is counted from, east is. */
        private const val EAST_YAW_BEHIND = 90f

        /** How far from upright track must run for there to be a way to face along it, as the square of its level part. */
        private const val LEVEL_ENOUGH = 0.01

        /** [yaw] as an angle round from east toward south. */
        private fun angleOf(yaw: Float): Double = Math.toRadians(yaw.toDouble() + EAST_YAW_BEHIND)

        /** Which way one at [pos] in [state] faces, as an angle round from east toward south, in line with any track beneath. */
        fun facingOf(state: BlockState, network: TrackNetwork, pos: BlockPos): Double =
            facingAlongTrack(network, pos, angleOf(RotationSegment.convertToDegrees(state.getValue(ROTATION))))

        /** The way along the track beneath one at [pos] nearer to [looking], both as angles; [looking] itself with none beneath. */
        private fun facingAlongTrack(network: TrackNetwork, pos: BlockPos, looking: Double): Double {
            val beneath = trackBeneath(network, formedBeneath(pos)) ?: return looking
            val toward = BallRolling.trackOf(network, beneath.link).towardAt(beneath.along)
            if (toward.horizontalDistanceSqr() < LEVEL_ENOUGH) return looking
            val isTheWayLooked = toward.x * cos(looking) + toward.z * sin(looking) >= 0
            return if (isTheWayLooked) atan2(toward.z, toward.x) else atan2(-toward.z, -toward.x)
        }

        /** The crystaliser that formed a ball at [formedAt], its middle, if it still stands. */
        fun formerOf(level: Level, formedAt: Vec3): CrystaliserBlockEntity? =
            level.getBlockEntity(BlockPos.containing(formedAt.add(0.0, Gauge.BALL_DIAMETER / 2 + 0.5, 0.0))) as? CrystaliserBlockEntity

        /** How long its arm takes to form a ball, going once round it. */
        const val FORMS_FOR = 10

        /** How often a crystaliser harness looks for its harness, hanging another where it has none, in ticks. */
        private const val HARNESS_LOOKED_FOR_EVERY = 10L

        /** How fast a ball falls from where it formed onto the track, in blocks a tick each tick. */
        private const val FALLS_BY = 0.08

        /** Where a ball beneath the crystaliser at [pos] forms: its top against the crystaliser's underside. */
        fun formedBeneath(pos: BlockPos): Vec3 = Vec3.atBottomCenterOf(pos).subtract(0.0, Gauge.BALL_DIAMETER / 2, 0.0)

        /** How far to either side of straight beneath a crystaliser the track may run for a ball to be dropped onto it, in blocks. */
        private const val REACH_ACROSS = 0.75

        /** How fast a ball dropped onto the track is set off the way its maker looks, in blocks a tick, so flat track can be begun on. */
        private const val GRACE_SPEED = 0.12

        /** How closely track is searched for where it passes nearest. */
        private const val SEARCHED_EVERY = 0.25

        /** How much room about a new ball must be free of another. */
        private const val ROOM = Gauge.BALL_DIAMETER * 1.5

        fun message(what: String): Component = Component.translatable("crystaliser.${Locomotion.MOD_ID}.$what")

        /**
         * The highest place on gravity track a ball formed with its middle at [formedAt] would come to rest falling straight down,
         * its middle within reach to either side of straight beneath; null where there is none.
         */
        fun trackBeneath(network: TrackNetwork, formedAt: Vec3): BallAt? {
            fun mayPassBeneath(link: Link): Boolean {
                val from = network.pointOf(link.from.anchor)
                val to = network.pointOf(link.to.anchor)
                val reach = network.lengthOf(link) + REACH_ACROSS + Gauge.BALL_DIAMETER
                fun across(point: Vec3) = Vec3(point.x - formedAt.x, 0.0, point.z - formedAt.z).length()
                val isLowEnough = minOf(from.y, to.y) < formedAt.y
                return isLowEnough && (across(from) < reach || across(to) < reach)
            }
            return network.links.filter { it.gauge.isGravity && mayPassBeneath(it) }.flatMap { link ->
                val length = network.lengthOf(link)
                val count = (length / SEARCHED_EVERY).toInt().coerceAtLeast(1)
                (0..count).map { BallAt(link, length * it / count, 0.0) }
            }.mapNotNull { at ->
                val middle = BallRolling.middleOf(network, at)
                val across = Vec3(middle.x - formedAt.x, 0.0, middle.z - formedAt.z).length()
                val isBeneath = across < REACH_ACROSS && middle.y <= formedAt.y + 1.0e-6
                if (isBeneath) at to middle.y - across * ACROSS_COUNTS_AS else null
            }.maxByOrNull { it.second }?.first
        }

        /** How much each block to the side counts against a place on the track, so of two at one height the nearer the middle wins. */
        private const val ACROSS_COUNTS_AS = 0.5

        /** [at], set off gently along its track whichever way is nearer [look]. */
        fun nudged(network: TrackNetwork, at: BallAt, look: Vec3): BallAt {
            val toward = BallRolling.trackOf(network, at.link).towardAt(at.along)
            val isLookingOnward = toward.x * look.x + toward.z * look.z >= 0
            return at.copy(speed = if (isLookingOnward) GRACE_SPEED else -GRACE_SPEED)
        }
    }
}

/**
 * A crystaliser as carried: put where its ghost stands over open gravity track, so its ball drops straight onto it, or set
 * like any block elsewhere.
 */
class CrystaliserItem(block: Block, properties: Properties) : BlockItem(block, properties), SnapsToGravityTrack {

    /** The cells straight over the open gravity track along [link] a ball formed in would drop onto it, and onto nothing higher. */
    override fun placesAlong(network: TrackNetwork, link: Link): List<BlockPos> {
        if (link.gauge != Gauge.GRAVITY) return emptyList()
        val length = network.lengthOf(link)
        val count = (length / LOOKED_ALONG_EVERY).toInt().coerceAtLeast(1)
        fun cellOver(along: Double): BlockPos {
            val middle = BallRolling.middleOf(network, BallAt(link, along, 0.0))
            return BlockPos.containing(middle.x, ceil(middle.y + Gauge.BALL_DIAMETER / 2 + ABOVE_THE_BALL), middle.z)
        }
        fun dropsOntoThisSpan(cell: BlockPos) = CrystaliserBlock.trackBeneath(network, CrystaliserBlock.formedBeneath(cell))?.link == link
        return (0..count).map { cellOver(length * it / count) }.distinct().filter(::dropsOntoThisSpan)
    }

    override fun useOn(context: UseOnContext): InteractionResult {
        val player = context.player ?: return super.useOn(context)
        val reachedABlockAt = context.clickLocation.distanceTo(player.eyePosition)
        return snapped(context.level, player, context.hand, reachedABlockAt) ?: super.useOn(context)
    }

    override fun use(level: Level, player: Player, hand: InteractionHand): InteractionResult =
        snapped(level, player, hand, reachedABlockAt = null) ?: InteractionResult.PASS

    private fun snapped(level: Level, player: Player, hand: InteractionHand, reachedABlockAt: Double?): InteractionResult? {
        val network = if (level is ServerLevel) Tracks.of(level).network else LinesSeen.networkIn(level)
        val aimed = BeneathTrackPlacing.aimed(this, Aim.of(player), network, level, reachedABlockAt) ?: return null
        if (level !is ServerLevel) return InteractionResult.SUCCESS
        val state = (block as CrystaliserBlock).placedFacing(network, aimed.cell, player.yRot)
        level.setBlock(aimed.cell, state, Block.UPDATE_ALL)
        val sound = state.soundType
        level.playSound(null, aimed.cell, sound.placeSound, SoundSource.BLOCKS, (sound.volume + 1) / 2, sound.pitch)
        player.getItemInHand(hand).consume(1, player)
        return InteractionResult.SUCCESS
    }

    private companion object {
        /** How finely a span is looked along for cells over it, in blocks. */
        const val LOOKED_ALONG_EVERY = 0.5

        /** How much room is left between a ball's top and the crystaliser over it, at the least, in blocks. */
        const val ABOVE_THE_BALL = 0.05
    }
}

/** There for its arm and harness to be drawn by, and holding the rime crystal in its slot. */
class CrystaliserBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.CRYSTALISER_ENTITY, pos, state), CrystalHolder {
    override var crystal: RimeColour? = null

    private class WorkedOut(val network: TrackNetwork, val state: BlockState, val facing: Double)

    private var workedOut: WorkedOut? = null

    /** Which way it faces, on a client, as an angle round from east toward south: worked out again as it or the track changes. */
    fun facing(): Double {
        val network = LinesSeen.networkIn(level ?: return 0.0)
        workedOut?.takeIf { it.network === network && it.state === blockState }?.let { return it.facing }
        return CrystaliserBlock.facingOf(blockState, network, blockPos).also { workedOut = WorkedOut(network, blockState, it) }
    }

    /** Where its arm rests and begins its turn, as [facing] is: to the right. */
    fun armParkedAt(): Double = facing() + PI / 2

    override fun preRemoveSideEffects(pos: BlockPos, state: BlockState) {
        level?.let { CrystalHolder.drop(this, it, pos) }
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        crystal = CrystalHolder.load(input)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        CrystalHolder.save(this, output)
    }
}
