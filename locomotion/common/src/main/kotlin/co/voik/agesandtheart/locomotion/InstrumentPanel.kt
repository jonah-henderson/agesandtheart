package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.panel.PanelFace
import co.voik.agesandtheart.locomotion.panel.PanelLayout
import co.voik.agesandtheart.locomotion.panel.PanelLean
import co.voik.agesandtheart.locomotion.panel.PanelPress
import co.voik.agesandtheart.locomotion.panel.PanelStance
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
import net.minecraft.world.level.block.Mirror
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.level.storage.ValueInput
import net.minecraft.world.level.storage.ValueOutput
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * A slanted metal face that controls are placed on, its user standing on the side [FACING] says. Used blank, or used while
 * sneaking, it opens its editor. On a car standing as blocks, its controls work that car's line.
 */
open class InstrumentPanelBlock(properties: Properties) : BaseEntityBlock(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH))
    }

    /** How the face of one of [state] stands in its block. */
    open fun stanceOf(state: BlockState): PanelStance = PanelStance(state.getValue(FACING), PanelLean.SLANTED)

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = InstrumentPanelBlockEntity(pos, state)

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(FACING)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)

    override fun rotate(state: BlockState, rotation: Rotation): BlockState = state.setValue(FACING, rotation.rotate(state.getValue(FACING)))

    override fun mirror(state: BlockState, mirror: Mirror): BlockState = state.rotate(mirror.getRotation(state.getValue(FACING)))

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES.getValue(state.getValue(FACING))

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val panel = level.getBlockEntity(pos) as? InstrumentPanelBlockEntity ?: return InteractionResult.PASS
        val layout = panel.layout
        val opensTheEditor = layout.isBlank || player.isSecondaryUseActive
        if (opensTheEditor) {
            if (level is ServerLevel && player is ServerPlayer) Services.NETWORK.sendToPlayer(player, EditPanelPayload(pos, layout))
            return InteractionResult.SUCCESS
        }
        if (level !is ServerLevel || player !is ServerPlayer) return InteractionResult.SUCCESS
        val lines = RailLines.of(level)
        val press = panel.pressBy(player) ?: return InteractionResult.PASS
        val placed = layout.at(press.column, press.row) ?: return InteractionResult.PASS
        val line = lines.lineStandingAround(pos, level)
        if (placed.hasModes) {
            val changed = layout.withModeMovedOn(placed)
            panel.carry(changed)
            line?.let { lines.cellStoodAt(it, pos, level)?.let { cell -> lines.setPanel(it.id, cell, changed) } }
            WorkPanelPayload.modeMovedOn(player, placed.withModeMovedOn(), pos)
            return InteractionResult.SUCCESS
        }
        if (line == null) return InteractionResult.PASS
        val facing = line.facingOf(layout, stanceOf(state).facing.opposite.unitVec3, level.gameTime.toDouble())
        WorkPanelPayload.work(player, lines, line, facing, placed.control, press.button, pos)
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

/**
 * An instrument panel that is a thin plate, put against a floor, a wall or a ceiling, as [FACE] says. It holds on there with
 * or without a block behind it, so a car set down or taken up never drops one.
 */
class FlatInstrumentPanelBlock(properties: Properties) : InstrumentPanelBlock(properties) {

    init {
        registerDefaultState(defaultBlockState().setValue(FACE, AttachFace.FLOOR))
    }

    override fun stanceOf(state: BlockState): PanelStance = PanelStance(state.getValue(FACING), PanelLean.against(state.getValue(FACE)))

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        super.createBlockStateDefinition(builder)
        builder.add(FACE)
    }

    /** Against the side clicked: a wall's looks out from it, and a floor's or a ceiling's toward whoever places it. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val state = super.getStateForPlacement(context) ?: return null
        return when (val clicked = context.clickedFace) {
            Direction.UP -> state.setValue(FACE, AttachFace.FLOOR)
            Direction.DOWN -> state.setValue(FACE, AttachFace.CEILING)
            else -> state.setValue(FACE, AttachFace.WALL).setValue(FACING, clicked)
        }
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES.getValue(stanceOf(state))

    companion object {
        val FACE: EnumProperty<AttachFace> = BlockStateProperties.ATTACH_FACE

        private val SHAPES: Map<PanelStance, VoxelShape> = AttachFace.entries
            .flatMap { face -> Direction.Plane.HORIZONTAL.map { PanelStance(it, PanelLean.against(face)) } }
            .associateWith { Shapes.create(it.inTheBlock(PanelFace.FLAT_PLATE)) }
    }
}

/** What a panel carries, kept for its client to draw and on its item when broken. */
class InstrumentPanelBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(LocomotionContent.INSTRUMENT_PANEL_ENTITY, pos, state) {

    var layout: PanelLayout = PanelLayout.BLANK
        private set

    /** The press [player] makes on it looking where they do, if they reach a control. */
    fun pressBy(player: Player): PanelPress? {
        val stance = (blockState.block as? InstrumentPanelBlock)?.stanceOf(blockState) ?: return null
        val corner = Vec3.atLowerCornerOf(blockPos)
        val eye = player.eyePosition.subtract(corner)
        val reached = eye.add(player.lookAngle.scale(player.blockInteractionRange()))
        return PanelFace.pressFrom(layout, stance.onTheFace(eye), stance.onTheFace(reached))
    }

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
