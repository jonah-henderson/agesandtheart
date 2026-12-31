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
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Whoever stands in a moving car moves in the car's own space ({@link CarFrame}), each hook handing vanilla's own values
 * to it and taking back what it says: the car an entity stands in, kept on the entity; its own moves marked as made in the
 * car; the move stopped by the car's blocks alone; where the move puts it turned back into the world; and the way it walks
 * reckoned from where it looks in the car; and its eyes the car's way up from its feet. A push from the world (motion a server sends, a boost, a shove) is turned into
 * the car's axes as it is added. Anything not in a car passes through untouched.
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

    @Unique
    private RailCar agesandtheart_locomotion$carOnItsClient;

    @Override
    public RailCar getLocomotionCarOnItsClient() {
        return agesandtheart_locomotion$carOnItsClient;
    }

    @Override
    public void setLocomotionCarOnItsClient(RailCar car) {
        agesandtheart_locomotion$carOnItsClient = car;
    }

    @Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
    private void agesandtheart_locomotion$eyeInCar(CallbackInfoReturnable<Vec3> eye) {
        Entity self = (Entity) (Object) this;
        Vec3 aboveFeet = CarFrame.eyeAboveFeet(self);
        if (aboveFeet != null) eye.setReturnValue(self.position().add(aboveFeet));
    }

    @Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
    private void agesandtheart_locomotion$eyeInCarBetweenTicks(float partialTick, CallbackInfoReturnable<Vec3> eye) {
        Entity self = (Entity) (Object) this;
        Vec3 aboveFeet = CarFrame.eyeAboveFeet(self, self.getEyeHeight(), partialTick);
        if (aboveFeet != null) eye.setReturnValue(self.getPosition(partialTick).add(aboveFeet));
    }

    @Inject(method = "getEyeY", at = @At("RETURN"), cancellable = true)
    private void agesandtheart_locomotion$eyeHeightInCar(CallbackInfoReturnable<Double> eyeY) {
        Entity self = (Entity) (Object) this;
        Vec3 aboveFeet = CarFrame.eyeAboveFeet(self);
        if (aboveFeet != null) eyeY.setReturnValue(self.getY() + aboveFeet.y);
    }

    @ModifyVariable(method = "lerpMotion", at = @At("HEAD"), argsOnly = true)
    private Vec3 agesandtheart_locomotion$motionSentInCar(Vec3 motion) {
        return CarFrame.pushedInItsAxes((Entity) (Object) this, motion);
    }

    @ModifyVariable(method = "addDeltaMovement", at = @At("HEAD"), argsOnly = true)
    private Vec3 agesandtheart_locomotion$boostInCar(Vec3 boost) {
        return CarFrame.pushedInItsAxes((Entity) (Object) this, boost);
    }

    @ModifyArgs(
        method = "push(DDD)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/phys/Vec3;add(DDD)Lnet/minecraft/world/phys/Vec3;")
    )
    private void agesandtheart_locomotion$shoveInCar(Args shove) {
        Vec3 inCar = CarFrame.pushedInItsAxes((Entity) (Object) this, new Vec3(shove.<Double>get(0), shove.<Double>get(1), shove.<Double>get(2)));
        shove.setAll(inCar.x, inCar.y, inCar.z);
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
