package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.CarControlsView;
import co.voik.agesandtheart.locomotion.client.TrackLayingView;
import co.voik.agesandtheart.locomotion.client.TrackMining;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A span of track aimed at is mined, as a block would be, before vanilla looks at the block behind it.
 *
 * <p>Track is no block, so vanilla's own mining never finds it; each loader's attack events differ, where these are the same
 * on both. A preview of track held in place is placed before vanilla looks at what is aimed at, too, for the same reason; and
 * a car is never aimed at from outside, so a click to use its seat or door is turned onto it here.
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {

    @Shadow public HitResult hitResult;

    /** The ticks vanilla lets pass after a swing at nothing before the next counts. */
    @Shadow protected int missTime;

    /** Answers that nothing was struck, as vanilla does for a block, so the held button carries on in the same tick. */
    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$startMiningTrack(CallbackInfoReturnable<Boolean> callback) {
        boolean isOnTrack = TrackMining.pressed();
        if (missTime <= 0 && isOnTrack) callback.setReturnValue(false);
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$carryOnMiningTrack(boolean isAttacking, CallbackInfo callback) {
        if (TrackMining.carriesOn(isAttacking && missTime <= 0)) callback.cancel();
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$placeTheHeldPreview(CallbackInfo callback) {
        if (TrackLayingView.usePressed()) {
            callback.cancel();
            return;
        }
        EntityHitResult car = CarControlsView.carUsedFromOutside((Minecraft) (Object) this);
        if (car != null) hitResult = car;
    }
}
