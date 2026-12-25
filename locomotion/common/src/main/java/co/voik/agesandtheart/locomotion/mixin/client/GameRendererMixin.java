package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.TrackMining;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No block is outlined while track in front of it is what would be mined, since the track is outlined instead.
 *
 * <p>Fabric's and NeoForge's block outline events are different objects, where this is vanilla's own and the same on both.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "shouldRenderBlockOutline", at = @At("RETURN"), cancellable = true)
    private void agesandtheart_locomotion$outlineTheTrackInstead(CallbackInfoReturnable<Boolean> callback) {
        if (callback.getReturnValue() && TrackMining.isAimedAtTrack()) callback.setReturnValue(false);
    }
}
