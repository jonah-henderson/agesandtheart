package co.voik.agesandtheart.locomotion.body

import co.voik.agesandtheart.locomotion.Locomotion
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Hold
import co.voik.agesandtheart.locomotion.track.Mounting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.BlockHitResult

/**
 * What holds a car to its track, a block of the car's own: hung under its track from the block above, or stood on it from
 * the block below, for one gauge. Placed against the underside of a block it hangs, and otherwise stands; used, it turns to
 * the next gauge.
 */
class CarConnectorBlock(properties: Properties) : Block(properties) {

    init {
        registerDefaultState(stateDefinition.any().setValue(GAUGE, Gauge.ONE_RAIL).setValue(HOLD, Hold.HANGING))
    }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) {
        builder.add(GAUGE, HOLD)
    }

    override fun getStateForPlacement(context: BlockPlaceContext): BlockState {
        val hold = if (context.clickedFace == Direction.DOWN) Hold.HANGING else Hold.STANDING
        return defaultBlockState().setValue(HOLD, hold)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hit: BlockHitResult): InteractionResult {
        val gauges = Gauge.entries
        val next = gauges[(state.getValue(GAUGE).ordinal + 1) % gauges.size]
        if (!level.isClientSide) {
            level.setBlock(pos, state.setValue(GAUGE, next), UPDATE_CLIENTS)
            (player as? net.minecraft.server.level.ServerPlayer)?.sendOverlayMessage(Component.translatable("connector.${Locomotion.MOD_ID}.gauge.${next.serializedName}"))
        }
        return InteractionResult.SUCCESS
    }

    companion object {
        val GAUGE: EnumProperty<Gauge> = EnumProperty.create("gauge", Gauge::class.java)
        val HOLD: EnumProperty<Hold> = EnumProperty.create("hold", Hold::class.java)

        /** How [state] holds a car, if it is a connector. */
        fun mountingOf(state: BlockState): Mounting? =
            if (state.block is CarConnectorBlock) Mounting(state.getValue(GAUGE), state.getValue(HOLD)) else null
    }
}
