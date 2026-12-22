package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.Locomotion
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
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.redstone.Orientation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Makes a crystal ball and drops it onto the gravity track beneath, at rest, when used or when a signal arrives: one at a time,
 * so none is made while the last still sits under it. One [isMounted] has a harness beneath it: used, it seats its user there,
 * and used again or powered, it forms the ball about them.
 */
class CrystaliserBlock(properties: Properties, val isMounted: Boolean) : Block(properties), EntityBlock {

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = CrystaliserBlockEntity(pos, state)


    init {
        registerDefaultState(defaultBlockState().setValue(TRIGGERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(TRIGGERED)
    }

    /** A rime crystal used on it goes into its slot, colouring the balls it makes. */
    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): InteractionResult {
        if (CrystalHolder.colourOf(stack) == null) return InteractionResult.TRY_WITH_EMPTY_HAND
        val crystaliser = level.getBlockEntity(pos) ?: return InteractionResult.TRY_WITH_EMPTY_HAND
        return CrystalHolder.use(crystaliser, stack, player, level, pos)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level is ServerLevel) {
            val harness = harnessOf(level, pos)
            val seatsTheUser = isMounted && harness == null && player.vehicle == null
            val crystal = (level.getBlockEntity(pos) as? CrystaliserBlockEntity)?.crystal
            val takesTheCrystalOut = player.isShiftKeyDown && crystal != null
            if (takesTheCrystalOut) return CrystalHolder.use(level.getBlockEntity(pos) ?: return InteractionResult.PASS, ItemStack.EMPTY, player, level, pos)
            val refusal = if (seatsTheUser) seat(level, pos, player) else makeABall(level, pos)
            if (refusal != null) player.sendOverlayMessage(message(refusal))
        }
        return InteractionResult.SUCCESS
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, orientation: Orientation?, movedByPiston: Boolean) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston)
        if (level !is ServerLevel) return
        val isPowered = level.hasNeighborSignal(pos)
        if (isPowered == state.getValue(TRIGGERED)) return
        level.setBlock(pos, state.setValue(TRIGGERED, isPowered), UPDATE_CLIENTS)
        if (isPowered) makeABall(level, pos)
    }

    /** Seats [player] in the harness beneath [pos], or says why it cannot. */
    private fun seat(level: ServerLevel, pos: BlockPos, player: Player): String? {
        val harness = LocomotionContent.GRAVITY_BALL.create(level, EntitySpawnReason.TRIGGERED) ?: return "no_room"
        harness.holdBeneath(pos)
        if (!level.noCollision(harness.boundingBox)) return "no_room"
        level.addFreshEntity(harness)
        if (!player.startRiding(harness)) {
            harness.discard()
            return "no_room"
        }
        level.playSound(null, pos, SoundEvents.ARMOR_EQUIP_LEATHER.value(), SoundSource.BLOCKS, 1.0f, 1.0f)
        return null
    }

    /** The harness beneath [pos] holding its rider, if any. */
    private fun harnessOf(level: ServerLevel, pos: BlockPos): GravityBall? =
        level.getEntitiesOfClass(GravityBall::class.java, AABB(pos).expandTowards(0.0, -Gauge.BALL_DIAMETER - 1, 0.0)).firstOrNull { it.heldBy == pos }

    /** Forms a ball on the track beneath [pos], about the rider in its harness if there is one, or says why it cannot. */
    private fun makeABall(level: ServerLevel, pos: BlockPos): String? {
        val network = Tracks.of(level).network
        val wanted = Vec3.atBottomCenterOf(pos).subtract(0.0, Gauge.BALL_DIAMETER, 0.0)
        val at = trackNear(network, wanted) ?: return "no_track_beneath"
        val middle = BallRolling.middleOf(network, at)
        val harness = harnessOf(level, pos)
        val isOneThereStill = level.getEntitiesOfClass(GravityBall::class.java, AABB.ofSize(middle, ROOM, ROOM, ROOM)).any { it !== harness }
        if (isOneThereStill) return "ball_beneath"
        val ball = harness ?: LocomotionContent.GRAVITY_BALL.create(level, EntitySpawnReason.TRIGGERED) ?: return "ball_beneath"
        val formedAt = formedBeneath(pos)
        val drop = (formedAt.y - middle.y).coerceAtLeast(0.0)
        ball.colour = (level.getBlockEntity(pos) as? CrystaliserBlockEntity)?.crystal
        ball.setRolling(at, formedAt, FORMS_FOR, dropsFor = ceil(sqrt(2 * drop / FALLS_BY)).toInt())
        if (harness == null) level.addFreshEntity(ball)
        level.playSound(null, formedAt.x, formedAt.y, formedAt.z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.0f, 1.0f)
        return null
    }

    companion object {
        val TRIGGERED: BooleanProperty = BlockStateProperties.TRIGGERED

        /** How long its arm takes to form a ball, going once round it. */
        const val FORMS_FOR = 40

        /** How fast a ball falls from where it formed onto the track, in blocks a tick each tick. */
        private const val FALLS_BY = 0.08

        /** Where a ball beneath the crystaliser at [pos] forms: its top against the crystaliser's underside. */
        fun formedBeneath(pos: BlockPos): Vec3 = Vec3.atBottomCenterOf(pos).subtract(0.0, Gauge.BALL_DIAMETER / 2, 0.0)

        /** How far from just under a crystaliser the track may run for a ball to be dropped onto it, in blocks. */
        private const val REACH = 2.0

        /** How closely track is searched for where it passes nearest. */
        private const val SEARCHED_EVERY = 0.25

        /** How much room about a new ball must be free of another. */
        private const val ROOM = Gauge.BALL_DIAMETER * 1.5

        fun message(what: String): Component = Component.translatable("crystaliser.${Locomotion.MOD_ID}.$what")

        /** The place on gravity track nearest [wanted], where any lies within reach of it. */
        fun trackNear(network: TrackNetwork, wanted: Vec3): BallAt? {
            fun isNearEnough(link: Link): Boolean {
                val reach = network.lengthOf(link) + REACH
                return network.pointOf(link.from.anchor).distanceTo(wanted) < reach
            }
            return network.links.filter { it.gauge.isGravity && isNearEnough(it) }.flatMap { link ->
                val track = BallRolling.trackOf(network, link)
                val count = (track.length / SEARCHED_EVERY).toInt().coerceAtLeast(1)
                (0..count).map { BallAt(link, track.length * it / count, 0.0) to track.pointAt(track.length * it / count).distanceTo(wanted) }
            }.filter { it.second < REACH }.minByOrNull { it.second }?.first
        }
    }
}

/** There for its arm to be drawn by, and holding the rime crystal in its slot. */
class CrystaliserBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.CRYSTALISER_ENTITY, pos, state), CrystalHolder {
    override var crystal: RimeColour? = null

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
