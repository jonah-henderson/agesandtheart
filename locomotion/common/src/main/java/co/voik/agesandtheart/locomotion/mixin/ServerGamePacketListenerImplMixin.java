package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.MovingCarCollision;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A player standing in a moving car is not kicked for flying.
 *
 * <p>The server finds no blocks under a player riding a car's floor up a shaft, and counts them floating; {@code
 * getMaximumFlyingTicks} is the one method that says how long anything may, and neither loader has an event for it. The
 * ticks counted so far are forgotten too, or the player is kicked the moment the car arrives and stands as blocks.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {

    @Shadow
    public abstract void resetFlyingTicks();

    @Inject(method = "getMaximumFlyingTicks", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$aboardACar(Entity floating, CallbackInfoReturnable<Integer> mostTicks) {
        if (!MovingCarCollision.isAboard(floating)) return;
        this.resetFlyingTicks();
        mostTicks.setReturnValue(Integer.MAX_VALUE);
    }
}
