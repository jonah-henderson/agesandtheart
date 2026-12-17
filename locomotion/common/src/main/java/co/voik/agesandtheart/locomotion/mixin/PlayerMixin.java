package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.RailCar;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Nobody gets out of a car that is moving.
 *
 * <p>NeoForge can cancel a dismount and Fabric cannot. This is asked each tick of whoever rides anything, and nothing
 * else is: being thrown out, killed or sent elsewhere all still end a ride.
 */
@Mixin(Player.class)
public abstract class PlayerMixin {

    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$shutIn(CallbackInfoReturnable<Boolean> callback) {
        if (RailCar.isShutIn((Player) (Object) this)) callback.setReturnValue(false);
    }
}
