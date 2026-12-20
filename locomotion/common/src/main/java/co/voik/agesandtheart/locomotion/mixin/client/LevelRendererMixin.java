package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.LevelOverlays;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws what has no block entity or entity to draw it: the ghost of an anchor not yet placed, and the cars loaded into docks
 * and anchors. The seam the main mod draws its wounds
 * at, for its reason: Fabric's world-render events and NeoForge's {@code RenderLevelStageEvent} are different objects with
 * different stages, where this is vanilla's own and the same on both. At {@code RETURN} the pose is back at the world
 * transform, camera-relative and untranslated.
 */
@Mixin(LevelRenderer.class)
public class LevelRendererMixin {

    @Inject(method = "submitBlockEntities", at = @At("RETURN"))
    private void agesandtheart_locomotion$drawTheOverlays(
            PoseStack poseStack,
            LevelRenderState levelRenderState,
            SubmitNodeCollector submitNodes,
            CallbackInfo callback) {
        LevelOverlays.submit(poseStack, submitNodes, levelRenderState.cameraRenderState.pos);
    }
}
