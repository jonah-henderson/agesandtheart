package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.CompassOverCrosshair;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the turning compass over the crosshair with what vanilla draws over the level: after the depth is cleared, without
 * the view's bobbing, and in the camera's own space. The loaders' hand and interface events differ, and neither is in this
 * space on both.
 */
@Mixin(ScreenEffectRenderer.class)
public class ScreenEffectRendererMixin {

    @Inject(method = "submit", at = @At("TAIL"))
    private void agesandtheart_locomotion$drawTheCompass(
            float partialTicks,
            SubmitNodeCollector submitNodes,
            PlayerRenderState player,
            CameraRenderState camera,
            boolean isHudHidden,
            CallbackInfo callback) {
        CompassOverCrosshair.submit(submitNodes, camera, isHudHidden);
    }
}
