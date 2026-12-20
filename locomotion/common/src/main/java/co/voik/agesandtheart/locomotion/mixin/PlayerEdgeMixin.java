package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.ride.CarFrame;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A player sneaking in a moving car is not held back from edges the world cannot see ({@link CarFrame}): the car's floor is
 * not the world's, so every step would look like a drop. Neither loader has an event for it.
 */
@Mixin(Player.class)
public abstract class PlayerEdgeMixin {

    @Inject(method = "maybeBackOffFromEdge", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$noEdgesInCar(Vec3 movement, MoverType type, CallbackInfoReturnable<Vec3> backedOff) {
        if (CarFrame.skipsBackingOffEdges((Player) (Object) this)) backedOff.setReturnValue(movement);
    }
}
