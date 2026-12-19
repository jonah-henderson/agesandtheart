package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.platform.Services
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.component.DataComponentGetter
import net.minecraft.core.component.DataComponentMap
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.BaseEntityBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * A slanted metal face that controls are placed on, its user standing on the side [FACING] says. Used blank, or used while
 * sneaking, it opens its editor. It works nothing yet: a car will carry panels once there are custom cars.
 */
class InstrumentPanelBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = InstrumentPanelBlockEntity(pos, state)

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES.getValue(state.getValue(FACING))

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val layout = (level.getBlockEntity(pos) as? InstrumentPanelBlockEntity)?.layout ?: return InteractionResult.PASS
        val opensTheEditor = layout.isBlank || player.isSecondaryUseActive
        if (!opensTheEditor) return InteractionResult.PASS
        if (level is ServerLevel && player is ServerPlayer) Services.NETWORK.sendToPlayer(player, EditPanelPayload(pos, layout))
        return InteractionResult.SUCCESS
    }

    companion object {
        val FACING: EnumProperty<Direction> = BlockStateProperties.HORIZONTAL_FACING

        /** Its plinth and the steps of its slope, facing north. */
        private val FACING_NORTH: VoxelShape = Shapes.or(
            box(0.0, 0.0, 0.0, 16.0, 3.0, 16.0),
            box(0.0, 3.0, 4.0, 16.0, 6.0, 16.0),
            box(0.0, 6.0, 9.0, 16.0, 9.0, 15.0),
        )
        private val SHAPES: Map<Direction, VoxelShape> = Shapes.rotateHorizontal(FACING_NORTH)
    }
}

/** What a panel carries, kept for its client to draw and on its item when broken. */
class InstrumentPanelBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.INSTRUMENT_PANEL_ENTITY, pos, state) {

    var layout: PanelLayout = PanelLayout.BLANK
        private set

    /** Carries [layout] from now on, and tells the clients that can see it. */
    fun carry(layout: PanelLayout) {
        this.layout = layout
        setChanged()
        level?.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS)
    }

    override fun saveAdditional(output: ValueOutput) {
        super.saveAdditional(output)
        if (!layout.isBlank) output.store(LAYOUT, PanelLayout.CODEC, layout)
    }

    override fun loadAdditional(input: ValueInput) {
        super.loadAdditional(input)
        layout = input.read(LAYOUT, PanelLayout.CODEC).orElse(PanelLayout.BLANK)
    }

    override fun applyImplicitComponents(components: DataComponentGetter) {
        super.applyImplicitComponents(components)
        layout = components.get(LocomotionContent.PANEL_LAYOUT) ?: PanelLayout.BLANK
    }

    override fun collectImplicitComponents(components: DataComponentMap.Builder) {
        super.collectImplicitComponents(components)
        if (!layout.isBlank) components.set(LocomotionContent.PANEL_LAYOUT, layout)
    }

    override fun removeComponentsFromTag(output: ValueOutput) {
        super.removeComponentsFromTag(output)
        output.discard(LAYOUT)
    }

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)

    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveCustomOnly(registries)

    private companion object {
        const val LAYOUT = "layout"
    }
}
