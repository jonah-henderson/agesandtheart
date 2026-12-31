package co.voik.agesandtheart.locomotion

import net.minecraft.core.BlockPos
import net.minecraft.core.GlobalPos
import net.minecraft.core.component.DataComponentGetter
import net.minecraft.core.component.DataComponentMap
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.component.TooltipDisplay
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.ButtonBlock
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockSetType
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.redstone.Orientation
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import java.util.function.Consumer

/**
 * A button that calls the car to a dock, pressed or powered: the dock it was paired with, or else the nearest within reach.
 * It is still a button, and powers what it is on as one does; it also stands pressed in until the car it called has come.
 */
class CallButtonBlock(properties: Properties) : ButtonBlock(BlockSetType.POLISHED_BLACKSTONE, PRESSED_TICKS, properties), EntityBlock {

    init {
        registerDefaultState(defaultBlockState().setValue(TRIGGERED, false).setValue(CALLING, false))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(TRIGGERED, CALLING)
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = CallButtonBlockEntity(pos, state)

    /** While it stands pressed in for a car it called, looks now and then whether that car is still coming, and lets go once it is not. */
    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? {
        if (level.isClientSide || !state.getValue(CALLING)) return null
        return BlockEntityTicker { tickedIn, pos, ticked, entity ->
            if (tickedIn !is ServerLevel || tickedIn.gameTime % CALL_LOOKED_AT_EVERY != 0L) return@BlockEntityTicker
            val dock = (entity as? CallButtonBlockEntity)?.calledDock
            val isStillComing = dock != null && RailLines.of(tickedIn).isACarComingTo(dock, tickedIn)
            if (isStillComing) return@BlockEntityTicker
            tickedIn.setBlock(pos, ticked.setValue(CALLING, false), UPDATE_CLIENTS)
            dock?.let { RailLines.of(tickedIn).tellWhyNotComing(it, pos, tickedIn) }
        }
    }

    override fun press(state: BlockState, level: Level, pos: BlockPos, player: Player?) {
        super.press(state, level, pos, player)
        if (level is ServerLevel) call(level, pos, player as? ServerPlayer)
    }

    /** A signal arriving calls the car as a press does: its own press, which powers what it is on, excepted. */
    override fun neighborChanged(state: BlockState, level: Level, pos: BlockPos, block: Block, orientation: Orientation?, movedByPiston: Boolean) {
        super.neighborChanged(state, level, pos, block, orientation, movedByPiston)
        if (level !is ServerLevel || !level.getBlockState(pos).`is`(this)) return
        val isPowered = !state.getValue(POWERED) && level.hasNeighborSignal(pos)
        if (isPowered == state.getValue(TRIGGERED)) return
        level.setBlock(pos, level.getBlockState(pos).setValue(TRIGGERED, isPowered), UPDATE_CLIENTS)
        if (isPowered) call(level, pos, null)
    }

    private fun call(level: ServerLevel, pos: BlockPos, presser: ServerPlayer?) {
        val paired = (level.getBlockEntity(pos) as? CallButtonBlockEntity)?.pairedDock
        val dock = when {
            paired == null -> nearestDock(level, pos)
            paired.dimension() != level.dimension() -> return presser?.sendOverlayMessage(message("dock_elsewhere")) ?: Unit
            else -> paired.pos().takeIf { SettableAnchorBlock.exitSideOf(level.getBlockState(it)) != null }
        } ?: return presser?.sendOverlayMessage(message("no_dock")) ?: Unit
        val called = RailLines.of(level).callTo(dock, level)
        called.key?.let { presser?.sendOverlayMessage(message(it)) }
        val button = level.getBlockEntity(pos) as? CallButtonBlockEntity ?: return
        if (called !in HELD_IN_FOR) return
        button.calledDock = dock
        level.setBlock(pos, level.getBlockState(pos).setValue(CALLING, true), UPDATE_CLIENTS)
    }

    /** The dock nearest [pos] within reach, of those the track knows. */
    private fun nearestDock(level: ServerLevel, pos: BlockPos): BlockPos? = Tracks.of(level).network.anchors
        .filter { it.closerThan(pos, AUTOMATIC_REACH) && SettableAnchorBlock.exitSideOf(level.getBlockState(it)) != null }
        .minByOrNull { it.distSqr(pos) }

    companion object {
        val TRIGGERED: BooleanProperty = BlockStateProperties.TRIGGERED
        val CALLING: BooleanProperty = BooleanProperty.create("calling")

        /** The calls a button stands pressed in for; one blocked, only until those near it have been told by what. */
        private val HELD_IN_FOR = setOf(RailLines.Called.COMING, RailLines.Called.WAITING, RailLines.Called.BLOCKED)

        /** How often a button stood pressed in for a car looks whether it is still coming, in ticks. */
        private const val CALL_LOOKED_AT_EVERY = 10L

        private const val PRESSED_TICKS = 20

        /** How far a button not paired with a dock looks for one, in blocks. */
        const val AUTOMATIC_REACH = 16.0

        fun message(what: String, vararg about: Any): Component = Component.translatable("call.${Locomotion.MOD_ID}.$what", *about)
    }
}

/** Remembers the dock its button was paired with, carried over from the item it was placed from. */
class CallButtonBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.CALL_BUTTON_ENTITY, pos, state) {

    var pairedDock: GlobalPos? = null
        private set

    /** The dock it last called a car to, for which it stands pressed in. */
    var calledDock: BlockPos? = null
        set(value) {
            field = value
            setChanged()
        }

    override fun applyImplicitComponents(components: DataComponentGetter) {
        super.applyImplicitComponents(components)
        pairedDock = components.get(LocomotionContent.PAIRED_DOCK)
    }

    override fun collectImplicitComponents(components: DataComponentMap.Builder) {
        super.collectImplicitComponents(components)
        pairedDock?.let { components.set(LocomotionContent.PAIRED_DOCK, it) }
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        output.storeNullable(PAIRED_DOCK_KEY, GlobalPos.CODEC, pairedDock)
        output.storeNullable(CALLED_DOCK_KEY, BlockPos.CODEC, calledDock)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        pairedDock = input.read(PAIRED_DOCK_KEY, GlobalPos.CODEC).orElse(null)
        calledDock = input.read(CALLED_DOCK_KEY, BlockPos.CODEC).orElse(null)
    }

    private companion object {
        const val PAIRED_DOCK_KEY = "paired_dock"
        const val CALLED_DOCK_KEY = "called_dock"
    }
}

/** Placed as a button; used on a dock, it is paired with that dock instead, wherever it is placed after. */
class CallButtonItem(block: Block, properties: Properties) : BlockItem(block, properties) {

    override fun useOn(context: UseOnContext): InteractionResult {
        val level = context.level
        val isADock = SettableAnchorBlock.exitSideOf(level.getBlockState(context.clickedPos)) != null
        if (!isADock) return super.useOn(context)
        if (!level.isClientSide) {
            context.itemInHand.set(LocomotionContent.PAIRED_DOCK, GlobalPos.of(level.dimension(), context.clickedPos))
            context.player?.sendOverlayMessage(CallButtonBlock.message("paired"))
        }
        return InteractionResult.SUCCESS
    }

    override fun appendHoverText(
        stack: ItemStack,
        context: Item.TooltipContext,
        display: TooltipDisplay,
        lines: Consumer<Component>,
        flag: TooltipFlag,
    ) {
        super.appendHoverText(stack, context, display, lines, flag)
        val paired = stack.get(LocomotionContent.PAIRED_DOCK)
        val line = if (paired != null) {
            CallButtonBlock.message("paired_with", paired.pos().x, paired.pos().y, paired.pos().z)
        } else {
            CallButtonBlock.message("unpaired")
        }
        lines.accept(line)
    }
}
