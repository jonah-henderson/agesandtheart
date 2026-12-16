package co.voik.agesandtheart.mixin.client;

import co.voik.agesandtheart.optics.LightPulse;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Whoever rides a laser in astrite boots is drawn as a pulse of light ({@code LightPulseRenderer}) and not as themselves.
 *
 * <p>NeoForge has an event before a living thing is drawn and Fabric has none. This is asked of everything drawn, before
 * its shadow, name and armour are.
 */
@Mixin(EntityRenderDispatcher.class)
public class EntityRenderDispatcherMixin {

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void agesandtheart$notWhoeverIsLight(
        Entity entity, Frustum culler, double camX, double camY, double camZ, float partialTicks,
        CallbackInfoReturnable<Boolean> callback
    ) {
        if (LightPulse.isLight(entity)) callback.setReturnValue(false);
    }
}
