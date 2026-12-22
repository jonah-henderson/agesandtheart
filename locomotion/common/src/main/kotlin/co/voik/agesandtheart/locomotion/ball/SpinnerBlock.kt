package co.voik.agesandtheart.locomotion.ball

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.LocomotionContent
import co.voik.agesandtheart.locomotion.TrackAnchorBlock
import co.voik.agesandtheart.locomotion.Tracks
import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.core.component.DataComponentGetter
import net.minecraft.core.component.DataComponentMap
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.redstone.Orientation
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape
import java.util.function.Consumer

/**
 * The spider spinner: an anchor gravity track runs into, which catches a ball, spins it and throws it through the air onto
 * the track begun at the exit it is set to, one of eight about it. Used, or pulsed, it is set to its next exit with track;
 * used sneaking, it spins the other way. Its block can always be picked out, though nothing collides with it.
 */
class SpinnerBlock(properties: Properties) : TrackAnchorBlock(properties) {

    init {
        registerDefaultState(defaultBlockState().setValue(TRIGGERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(TRIGGERED)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = HUB_SHAPE

    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = Shapes.empty()

    override fun onPlace(state: BlockState, level: Level, pos: BlockPos, oldState: BlockState, movedByPiston: Boolean) {
        super.onPlace(state, level, pos, oldState, movedByPiston)
        if (level is ServerLevel) Tracks.of(level).addSpinner(pos, level)
    }

    override fun affectNeighborsAfterRemoval(state: BlockState, level: ServerLevel, pos: BlockPos, movedByPiston: Boolean) {
        super.affectNeighborsAfterRemoval(state, level, pos, movedByPiston)
        val isStillASpinner = level.getBlockState(pos).block is SpinnerBlock
        if (!isStillASpinner) Tracks.of(level).removeSpinner(pos, level)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level is ServerLevel) set(level, pos, player, reversing = player.isShiftKeyDown)
        return InteractionResult.SUCCESS
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, orientation: Orientation?, movedByPiston: Boolean) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston)
        if (level !is ServerLevel) return
        val isPowered = level.hasNeighborSignal(pos)
        if (isPowered == state.getValue(TRIGGERED)) return
        level.setBlock(pos, state.setValue(TRIGGERED, isPowered), UPDATE_CLIENTS)
        if (isPowered) set(level, pos, setBy = null, reversing = false)
    }

    companion object {
        private val TRIGGERED = BlockStateProperties.TRIGGERED
        private val HUB_SHAPE: VoxelShape = box(2.0, 0.0, 2.0, 14.0, 6.0, 14.0)

        fun message(what: String, vararg about: Any): Component = Component.translatable("spinner.${Locomotion.MOD_ID}.$what", *about)

        /** Sets the spinner at [pivot] to its next exit, or to spin the other way where [reversing], telling [setBy] how it is set. */
        fun set(level: ServerLevel, pivot: BlockPos, setBy: Player?, reversing: Boolean) {
            val tracks = Tracks.of(level)
            val spinner = tracks.network.spinnerAt(pivot) ?: return setBy?.sendOverlayMessage(message("no_spinner")) ?: Unit
            val setting = if (reversing) spinner.setting.copy(isClockwise = !spinner.setting.isClockwise) else spinner.setting.copy(exit = tracks.network.nextSpinnerExit(pivot))
            tracks.setSpinner(pivot, setting, level)
            val way = message(if (setting.isClockwise) "clockwise" else "anticlockwise")
            setBy?.sendOverlayMessage(message("set", message("heading.${setting.exit}"), way))
        }
    }
}

/** A spinner's remote, paired with one as a call button is with a dock: used or pulsed, it sets its spinner as using it would. */
class SpinnerRemoteBlock(properties: Properties) : Block(properties), EntityBlock {

    init {
        registerDefaultState(defaultBlockState().setValue(TRIGGERED, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(TRIGGERED)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = SpinnerRemoteBlockEntity(pos, state)

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        if (level is ServerLevel) setPaired(level, pos, player, reversing = player.isShiftKeyDown)
        return InteractionResult.SUCCESS
    }

    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, orientation: Orientation?, movedByPiston: Boolean) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston)
        if (level !is ServerLevel) return
        val isPowered = level.hasNeighborSignal(pos)
        if (isPowered == state.getValue(TRIGGERED)) return
        level.setBlock(pos, state.setValue(TRIGGERED, isPowered), UPDATE_CLIENTS)
        if (isPowered) setPaired(level, pos, setBy = null, reversing = false)
    }

    private fun setPaired(level: ServerLevel, pos: BlockPos, setBy: Player?, reversing: Boolean) {
        val paired = (level.getBlockEntity(pos) as? SpinnerRemoteBlockEntity)?.pairedSpinner
        val isHere = paired != null && paired.dimension() == level.dimension()
        if (paired == null || !isHere) return setBy?.sendOverlayMessage(SpinnerBlock.message("unpaired_remote")) ?: Unit
        SpinnerBlock.set(level, paired.pos(), setBy, reversing)
    }

    private companion object {
        val TRIGGERED = BlockStateProperties.TRIGGERED
    }
}

/** Remembers the spinner its remote was paired with, carried over from the item it was placed from. */
class SpinnerRemoteBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.SPINNER_REMOTE_ENTITY, pos, state) {

    var pairedSpinner: GlobalPos? = null
        private set

    override fun applyImplicitComponents(components: DataComponentGetter) {
        super.applyImplicitComponents(components)
        pairedSpinner = components.get(LocomotionContent.PAIRED_SPINNER)
    }

    override fun collectImplicitComponents(components: DataComponentMap.Builder) {
        super.collectImplicitComponents(components)
        pairedSpinner?.let { components.set(LocomotionContent.PAIRED_SPINNER, it) }
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.storeNullable(PAIRED_SPINNER_KEY, GlobalPos.CODEC, pairedSpinner)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        pairedSpinner = input.read(PAIRED_SPINNER_KEY, GlobalPos.CODEC).orElse(null)
    }

    private companion object {
        const val PAIRED_SPINNER_KEY = "paired_spinner"
    }
}

/** Placed as a block; used on a spinner, it is paired with that spinner instead, wherever it is placed after. */
class SpinnerRemoteItem(block: Block, properties: Properties) : BlockItem(block, properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level
        val isASpinner = level.getBlockState(context.clickedPos).block is SpinnerBlock
        if (!isASpinner) return super.useOn(context)
        if (!level.isClientSide) {
            context.itemInHand.set(LocomotionContent.PAIRED_SPINNER, GlobalPos.of(level.dimension(), context.clickedPos))
            context.player?.sendOverlayMessage(SpinnerBlock.message("paired"))
        }
        return InteractionResult.SUCCESS
    }

    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, display: TooltipDisplay, lines: Consumer<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, display, lines, flag)
        val paired = stack.get(LocomotionContent.PAIRED_SPINNER)
        val line = if (paired != null) SpinnerBlock.message("paired_with", paired.pos().x, paired.pos().y, paired.pos().z) else SpinnerBlock.message("unpaired")
        lines.accept(line)
    }
}

/** How many hoops a spinner's spider carries. */
object SpinnerHoops {
    const val COUNT = 6
}
