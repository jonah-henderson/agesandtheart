package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.MovingCarCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/**
 * A moving car's blocks are bumped into and stood on ({@link MovingCarCollision}).
 *
 * <p>{@code collide} gathers what an entity may hit besides blocks as one list, used for the move and the step up alike;
 * vanilla's own entity collision gives each entity one box, where a car is many. A car at an angle to the world is no boxes in
 * it, so the move is cut short by it before the world's blocks are met, and looked at again after. Neither loader has a
 * collision event.
 */
@Mixin(Entity.class)
public abstract class EntityCollideMixin {

    @ModifyVariable(method = "collide", at = @At("HEAD"), argsOnly = true)
    private Vec3 agesandtheart_locomotion$pastTurnedCars(Vec3 movement) {
        return MovingCarCollision.pastTurnedCars((Entity) (Object) this, movement);
    }

    @Inject(method = "collide", at = @At("RETURN"), cancellable = true)
    private void agesandtheart_locomotion$notSlidIntoTurnedCars(Vec3 movement, CallbackInfoReturnable<Vec3> allowed) {
        Vec3 left = allowed.getReturnValue();
        Vec3 clear = MovingCarCollision.notSlidInto((Entity) (Object) this, left);
        if (clear != left) allowed.setReturnValue(clear);
    }

    @ModifyVariable(method = "collide", at = @At("STORE"), ordinal = 0)
    private List<VoxelShape> agesandtheart_locomotion$withMovingCars(List<VoxelShape> found, Vec3 movement) {
        Entity self = (Entity) (Object) this;
        return MovingCarCollision.withCarsAbout(self, self.getBoundingBox().expandTowards(movement).inflate(1.0), found);
    }
}
