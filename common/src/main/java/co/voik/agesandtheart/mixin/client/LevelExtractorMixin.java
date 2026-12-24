package co.voik.agesandtheart.mixin.client;

import co.voik.agesandtheart.client.mirror.MirrorReflection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Passes on to a mirror's reflection what the player's own renderer is told: a section to mesh again, and everything to be
 * built afresh.
 *
 * <p>A Mixin because a level tells only the renderer it was made with, a change of light goes straight to the client's one
 * extractor, and neither loader has an event for a section made dirty or for a video setting or resource pack changing
 * how the ground is meshed. These two methods are what all of them end in.
 */
@Mixin(LevelExtractor.class)
public class LevelExtractorMixin {

    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("TAIL"))
    private void agesandtheart$meshItInTheMirrorToo(
            int sectionX, int sectionY, int sectionZ, boolean playerChanged, CallbackInfo callback) {
        if (agesandtheart$isThePlayers()) MirrorReflection.INSTANCE.sectionChanged(sectionX, sectionY, sectionZ);
    }

    @Inject(method = "allChanged", at = @At("TAIL"))
    private void agesandtheart$buildTheMirrorAfreshToo(CallbackInfo callback) {
        if (agesandtheart$isThePlayers()) MirrorReflection.INSTANCE.everythingChanged();
    }

    private boolean agesandtheart$isThePlayers() {
        return (Object) this == Minecraft.getInstance().levelExtractor;
    }
}
