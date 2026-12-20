package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.ride.CarFrame;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The player is carried with the car they stand in before they move for themselves ({@link CarFrame}).
 *
 * <p>After their last position is kept for drawing, so they are drawn moving with the car; Fabric has no player-tick event,
 * and NeoForge's is per loader.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {

    @Inject(method = "tick", at = @At("HEAD"))
    private void agesandtheart_locomotion$carriedByACar(CallbackInfo callback) {
        CarFrame.beforeTick((LocalPlayer) (Object) this);
    }
}
