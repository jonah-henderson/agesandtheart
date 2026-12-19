package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.TrackLayingView;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The wheel turns an anchor while sneaking with track in hand, instead of changing the slot held.
 *
 * <p>Fabric has no event for the wheel outside a screen. NeoForge's {@code InputEvent.MouseScrollingEvent} would serve
 * there, but one seam on both loaders keeps one path to the same code.
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$turnAnchor(long window, double horizontal, double vertical, CallbackInfo callback) {
        if (TrackLayingView.scrolled(vertical)) callback.cancel();
    }
}
