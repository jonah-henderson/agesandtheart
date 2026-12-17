package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.age.phenomena.Tide;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Keeps an ebbing tide from refilling itself.
 *
 * <p>The ebb takes away the sea above where the tide stands, and vanilla's infinite-water rule turns a flow
 * with two sources beside it and water or ground under it straight back into a source — so the shore
 * refilled as fast as it drained. This refuses that conversion **only where {@link Tide#holdsBack} says the
 * tide is holding the sea back**: the sea's own water, in the open, inside its band and above where it
 * stands. Water still flows there as ever; it only cannot become new sea. Everywhere else, the rule is
 * vanilla's.
 *
 * <p><b>A Mixin because the rule knows no position.</b> {@code canConvertToSource(ServerLevel)} takes the level alone, and
 * NeoForge's {@code CreateFluidSourceEvent} the neighbour's position rather than that of the block becoming a source.
 * {@code getNewLiquid} has it and counts the sources beside, so there none is counted: the one call both loaders make.
 */
@Mixin(FlowingFluid.class)
public abstract class FlowingFluidMixin {

    @Redirect(
        method = "getNewLiquid",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;isSource()Z")
    )
    private boolean agesandtheart$notWhereTheTideHoldsItBack(FluidState beside, ServerLevel level, BlockPos at, BlockState state) {
        return beside.isSource() && !Tide.INSTANCE.holdsBack(level, at, (FlowingFluid) (Object) this);
    }
}
