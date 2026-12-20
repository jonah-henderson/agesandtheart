package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.MovingCarCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

/**
 * A moving car's blocks are bumped into and stood on ({@link MovingCarCollision}).
 *
 * <p>{@code collide} gathers what an entity may hit besides blocks as one list, used for the move and the step up alike;
 * vanilla's own entity collision gives each entity one box, where a car is many. Neither loader has a collision event.
 */
@Mixin(Entity.class)
public abstract class EntityCollideMixin {

    @ModifyVariable(method = "collide", at = @At("STORE"), ordinal = 0)
    private List<VoxelShape> agesandtheart_locomotion$withMovingCars(List<VoxelShape> found, Vec3 movement) {
        Entity self = (Entity) (Object) this;
        return MovingCarCollision.withCarsAbout(self, self.getBoundingBox().expandTowards(movement).inflate(1.0), found);
    }
}
