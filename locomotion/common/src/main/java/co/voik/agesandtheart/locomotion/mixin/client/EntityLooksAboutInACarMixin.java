package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.ViewInCar;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A mouse moved in a car looks about in the car's own space, so it goes the way it is moved however the car is turned, upside
 * down too. Neither loader has an event for a mouse turning the player.
 */
@Mixin(Entity.class)
public abstract class EntityLooksAboutInACarMixin {

    @Inject(method = "turn", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$lookAboutInTheCar(double across, double down, CallbackInfo callback) {
        if ((Object) this instanceof LocalPlayer player && ViewInCar.lookAbout(player, across, down)) callback.cancel();
    }
}
