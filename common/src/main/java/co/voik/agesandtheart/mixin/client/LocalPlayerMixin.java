package co.voik.agesandtheart.mixin.client;

import co.voik.agesandtheart.optics.LightPulse;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Whoever rides a laser in astrite boots has no hands: nothing is hit, broken or used, and no hand is drawn.
 *
 * <p>Vanilla says the same of somebody rowing a boat, by a field it clears each tick, and asks here before all of them.
 */
@Mixin(LocalPlayer.class)
public class LocalPlayerMixin {

    @Inject(method = "isHandsBusy", at = @At("HEAD"), cancellable = true)
    private void agesandtheart$handsOfLight(CallbackInfoReturnable<Boolean> callback) {
        if (LightPulse.isLight((LocalPlayer) (Object) this)) callback.setReturnValue(true);
    }
}
