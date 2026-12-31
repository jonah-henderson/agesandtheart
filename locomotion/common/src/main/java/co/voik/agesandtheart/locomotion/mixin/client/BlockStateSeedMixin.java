package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.StandingTextures;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockBehaviour;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A block of a car standing in the world picks among its textures by its cell in the car, so that they do not change as the
 * car stops or goes. The seed is asked for here by every mesher and by the cracks of a block being mined alike; neither
 * loader has an event for it.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public class BlockStateSeedMixin {

    @ModifyVariable(method = "getSeed", at = @At("HEAD"), argsOnly = true)
    private BlockPos agesandtheart_locomotion$pickByTheCell(BlockPos position) {
        return StandingTextures.pickedBy(position);
    }
}
