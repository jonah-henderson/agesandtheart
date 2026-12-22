package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.ride.CarFrame;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A blow knocks whoever stands in a moving car back the way it came from in the world: knockback works out the new momentum
 * from the old in the world's axes, so the momentum, kept in the car's axes aboard ({@link CarFrame}), is put in the world's
 * for it and back after. Neither loader has an event that lets the knockback be reckoned in other axes.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityKnockedInACarMixin {

    @Inject(method = "knockback(DDDLnet/minecraft/world/damagesource/DamageSource;FZ)V", at = @At("HEAD"))
    private void agesandtheart_locomotion$knockedInTheWorld(double strength, double x, double z, DamageSource source, float angle, boolean byEntity, CallbackInfo callback) {
        CarFrame.momentumInTheWorld((Entity) (Object) this);
    }

    @Inject(method = "knockback(DDDLnet/minecraft/world/damagesource/DamageSource;FZ)V", at = @At("RETURN"))
    private void agesandtheart_locomotion$knockedBackInTheCar(double strength, double x, double z, DamageSource source, float angle, boolean byEntity, CallbackInfo callback) {
        CarFrame.backInTheCar((Entity) (Object) this);
    }
}
