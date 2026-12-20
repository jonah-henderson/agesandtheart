package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.RailCar;
import co.voik.agesandtheart.locomotion.ride.CarFrame;
import co.voik.agesandtheart.locomotion.ride.StandsInACar;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Whoever stands in a moving car moves in the car's own space ({@link CarFrame}), each hook handing vanilla's own values
 * to it and taking back what it says: the car an entity stands in, kept on the entity; its own moves marked as made in the
 * car; the move stopped by the car's blocks alone; where the move puts it turned back into the world; and the way it walks
 * reckoned from where it looks in the car. Anything not in a car passes through untouched.
 *
 * <p>Neither loader has an event for any of these: they are the inside of {@code move}, {@code collide} and {@code
 * moveRelative}.
 */
@Mixin(Entity.class)
public abstract class EntityStandsInACarMixin implements StandsInACar {

    @Unique
    private RailCar agesandtheart_locomotion$car;

    @Unique
    private boolean agesandtheart_locomotion$movingInCar;

    @Override
    public RailCar getLocomotionCar() {
        return agesandtheart_locomotion$car;
    }

    @Override
    public void setLocomotionCar(RailCar car) {
        agesandtheart_locomotion$car = car;
    }

    @Override
    public boolean isLocomotionMovingInCar() {
        return agesandtheart_locomotion$movingInCar;
    }

    @Override
    public void setLocomotionMovingInCar(boolean moving) {
        agesandtheart_locomotion$movingInCar = moving;
    }

    @Inject(method = "move", at = @At("HEAD"))
    private void agesandtheart_locomotion$beginMove(MoverType type, Vec3 movement, CallbackInfo callback) {
        CarFrame.beginMove((Entity) (Object) this, type);
    }

    @Inject(method = "move", at = @At("RETURN"))
    private void agesandtheart_locomotion$endMove(MoverType type, Vec3 movement, CallbackInfo callback) {
        CarFrame.endMove((Entity) (Object) this);
    }

    @Inject(method = "collide", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$collideInCar(Vec3 movement, CallbackInfoReturnable<Vec3> allowed) {
        Vec3 inCar = CarFrame.collide((Entity) (Object) this, movement);
        if (inCar != null) allowed.setReturnValue(inCar);
    }

    @ModifyArg(
        method = "move",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;setPos(Lnet/minecraft/world/phys/Vec3;)V")
    )
    private Vec3 agesandtheart_locomotion$placedFromCar(Vec3 placed) {
        return CarFrame.placed((Entity) (Object) this, placed);
    }

    @ModifyArg(
        method = "moveRelative",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getInputVector(Lnet/minecraft/world/phys/Vec3;FF)Lnet/minecraft/world/phys/Vec3;"),
        index = 2
    )
    private float agesandtheart_locomotion$walkingInCar(float yaw) {
        return CarFrame.yawForWalking((Entity) (Object) this, yaw);
    }
}
