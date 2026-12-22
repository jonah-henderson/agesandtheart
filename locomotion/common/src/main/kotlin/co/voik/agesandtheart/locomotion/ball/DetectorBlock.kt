package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.content.RimeColour
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.Tracks
import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.optics.CrystalHolder
import co.voik.agesandtheart.optics.SlottedCrystal
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.util.StringRepresentable
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult

/** What a detector has felt pass over it lately: nothing, an empty ball, or a ridden one, which a comparator reads apart. */
enum class DetectedBall(private val key: String, val comparatorSignal: Int) : StringRepresentable {
    NONE("none", 0),
    EMPTY("empty", 1),
    RIDDEN("ridden", 2),
    ;

    override fun getSerializedName(): String = key
}

/**
 * A detector, set in the world's grid just beneath gravity track and watching the stretch of it over it: while a ball rolls
 * there, and briefly after, it gives a full signal, and a comparator reads whether the ball was ridden. A rime crystal in its
 * slot makes it feel only balls of that colour.
 */
class DetectorBlock(properties: Properties) : Block(properties), EntityBlock {

    init {
        registerDefaultState(defaultBlockState().setValue(BALL, DetectedBall.NONE).setValue(CRYSTAL, SlottedCrystal.NONE))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(BALL, CRYSTAL)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = DetectorBlockEntity(pos, state)

    override fun isSignalSource(state: BlockState): Boolean = true

    override fun getSignal(state: BlockState, level: BlockGetter, pos: BlockPos, direction: Direction): Int =
        if (state.getValue(BALL) == DetectedBall.NONE) 0 else FULL_SIGNAL

    override fun hasAnalogOutputSignal(state: BlockState): Boolean = true

    override fun getAnalogOutputSignal(state: BlockState, level: Level, pos: BlockPos, direction: Direction): Int = state.getValue(BALL).comparatorSignal

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hit: BlockHitResult): InteractionResult {
        if (CrystalHolder.colourOf(stack) == null) return InteractionResult.TRY_WITH_EMPTY_HAND
        return slotted(level, pos, stack, player)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult =
        slotted(level, pos, ItemStack.EMPTY, player)

    /** Slots the crystal in [held], or takes the one there out with an empty hand, and shows which in its state. */
    private fun slotted(level: Level, pos: BlockPos, held: ItemStack, player: Player): InteractionResult {
        val detector = level.getBlockEntity(pos) as? DetectorBlockEntity ?: return InteractionResult.PASS
        val used = CrystalHolder.use(detector, held, player, level, pos)
        if (level is ServerLevel) level.setBlock(pos, level.getBlockState(pos).setValue(CRYSTAL, SlottedCrystal.of(detector.crystal)), UPDATE_CLIENTS)
        return used
    }

    override fun tick(state: BlockState, level: ServerLevel, pos: BlockPos, random: RandomSource) {
        val detector = level.getBlockEntity(pos) as? DetectorBlockEntity ?: return
        val isStillPassing = level.gameTime - detector.lastPassedAt < HELD_FOR
        if (isStillPassing) level.scheduleTick(pos, this, HELD_FOR)
        else if (state.getValue(BALL) != DetectedBall.NONE) level.setBlock(pos, state.setValue(BALL, DetectedBall.NONE), UPDATE_ALL)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillADetector = level.getBlockState(pos).block is DetectorBlock
        if (!isStillADetector) Tracks.of(level).removeDetector(pos, level)
    }

    companion object {
        val BALL: EnumProperty<DetectedBall> = EnumProperty.create("ball", DetectedBall::class.java)
        val CRYSTAL: EnumProperty<SlottedCrystal> = SlottedCrystal.CRYSTAL
        private const val FULL_SIGNAL = 15

        /** How long after a ball last passed over it a detector keeps its signal, in ticks. */
        private const val HELD_FOR = 4

        /** Tells the detector in [cell] a ball of [colour] passed over it this tick, ridden or not. */
        fun ballPassed(level: ServerLevel, cell: BlockPos, colour: RimeColour?, isRidden: Boolean) {
            val state = level.getBlockState(cell)
            val block = state.block as? DetectorBlock ?: return
            val detector = level.getBlockEntity(cell) as? DetectorBlockEntity ?: return
            val feelsIt = detector.crystal == null || detector.crystal == colour
            if (!feelsIt) return
            detector.lastPassedAt = level.gameTime
            val felt = if (isRidden) DetectedBall.RIDDEN else DetectedBall.EMPTY
            val was = state.getValue(BALL)
            if (felt.ordinal > was.ordinal) level.setBlock(cell, state.setValue(BALL, felt), UPDATE_ALL)
            if (was == DetectedBall.NONE) level.scheduleTick(cell, block, HELD_FOR)
        }
    }
}

/** A detector, which watches the stretch of the span it is placed beneath. */
class DetectorItem(private val detector: DetectorBlock, properties: Properties) : BeneathTrackItem(detector, properties) {
    override fun placedAt(level: ServerLevel, cell: BlockPos, link: Link, aim: Aim, network: TrackNetwork): BlockState {
        Tracks.of(level).addDetector(cell, link.spanned, level)
        return detector.defaultBlockState()
    }
}

/** Holds the rime crystal in a detector's slot, and when a ball last passed over it. */
class DetectorBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.DETECTOR_ENTITY, pos, state), CrystalHolder {
    override var crystal: RimeColour? = null
    var lastPassedAt = 0L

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
