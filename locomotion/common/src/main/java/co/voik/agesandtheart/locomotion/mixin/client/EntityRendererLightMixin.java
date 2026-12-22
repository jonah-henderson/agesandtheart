package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.CarLight;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Whatever rides or stands in a rail car is lit as the car's blocks are where it is ({@link CarLight}): by its lamps, and the
 * world's light only as it reaches in through the body.
 *
 * <p>{@code getPackedLightCoords} is the one method every entity's light is read through, and it is final; neither loader has
 * an event for an entity's light.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererLightMixin {
    @Inject(method = "getPackedLightCoords", at = @At("RETURN"), cancellable = true)
    private void agesandtheart_locomotion$litAsTheCar(Entity entity, float partialTicks, CallbackInfoReturnable<Integer> callback) {
        Integer aboard = CarLight.aboard(entity, partialTicks);
        if (aboard != null) callback.setReturnValue(aboard);
    }
}
