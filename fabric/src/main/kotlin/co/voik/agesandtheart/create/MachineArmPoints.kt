package co.voik.agesandtheart.create

import co.voik.agesandtheart.content.AgeContent
import co.voik.agesandtheart.desk.Transcriber
import co.voik.agesandtheart.location
import co.voik.agesandtheart.station.Compounder
import co.voik.agesandtheart.station.DryingRack
import com.zurrtum.create.api.registry.CreateRegistries
import com.zurrtum.create.content.kinetics.mechanicalArm.ArmBlockEntity
import com.zurrtum.create.content.kinetics.mechanicalArm.ArmInteractionPoint
import com.zurrtum.create.content.kinetics.mechanicalArm.ArmInteractionPointType
import com.zurrtum.create.infrastructure.items.ContainerExtension.CountFunc
import com.zurrtum.create.infrastructure.items.WorldlyContainerExtension
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Registry
import net.minecraft.world.Container
import net.minecraft.world.WorldlyContainer
import net.minecraft.world.WorldlyContainerHolder
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import java.util.function.Predicate

/**
 * Lets Create's mechanical arms serve our machines. An arm reaches only for blocks of a type it knows, where a funnel or
 * a chute takes any container and so has always worked with them.
 *
 * Loaded only with Create Fly installed.
 */
object MachineArmPoints : ArmInteractionPointType() {

    private val machines: Set<Block> = setOf(
        AgeContent.GRINDER_BLOCK,
        AgeContent.PULPER_BLOCK,
        Compounder.BLOCK,
        DryingRack.BLOCK,
        Transcriber.BLOCK,
    )

    /** Before the registries freeze, after which Create sorts the types it has. */
    fun makeKnown() {
        Registry.register(CreateRegistries.ARM_INTERACTION_POINT_TYPE, "machine".location(), this)
    }

    override fun canCreatePoint(level: Level, pos: BlockPos, state: BlockState): Boolean = state.block in machines

    override fun createPoint(level: Level, pos: BlockPos, state: BlockState): ArmInteractionPoint =
        MachineArmPoint(this, level, pos, state)
}

/**
 * One of our machines as an arm works it: filled from above and emptied from below, as hoppers do it. Create's own point
 * does both from above, where our machines give nothing up.
 *
 * The container is asked for each time rather than through Create's cache, which keeps one to a position whatever the
 * level and whoever else has asked, and finds nothing behind a block whose entity is in its other half.
 */
private class MachineArmPoint(type: ArmInteractionPointType, level: Level, pos: BlockPos, state: BlockState) :
    ArmInteractionPoint(type, level, pos, state) {

    override fun getHandler(arm: ArmBlockEntity): Container? = machine()

    override fun anyMatch(arm: ArmBlockEntity, wanted: Predicate<ItemStack>): Boolean =
        machine()?.asCreateSeesIt()?.anyMatch(wanted, Direction.DOWN) ?: false

    override fun extract(arm: ArmBlockEntity, leaving: CountFunc): ItemStack =
        machine()?.asCreateSeesIt()?.extract(leaving, Direction.DOWN) ?: ItemStack.EMPTY

    private fun machine(): WorldlyContainer? {
        val state = level.getBlockState(pos)
        val holder = state.block as? WorldlyContainerHolder
        return holder?.getContainer(state, level, pos) ?: level.getBlockEntity(pos) as? WorldlyContainer
    }

    /** Create mixes this into every such container, which the game we compile against does not show. */
    private fun WorldlyContainer.asCreateSeesIt(): WorldlyContainerExtension = this as WorldlyContainerExtension
}
