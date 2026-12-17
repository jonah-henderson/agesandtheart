package co.voik.agesandtheart.mixin.client;

import co.voik.agesandtheart.client.BlinkPortals;
import co.voik.agesandtheart.client.CarriedShines;
import co.voik.agesandtheart.client.FissureField;
import co.voik.agesandtheart.client.LightInConduits;
import co.voik.agesandtheart.client.StarFissureVeil;
import co.voik.agesandtheart.client.WoundField;
import co.voik.agesandtheart.client.light.DeepLights;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the Age's wounds, in one submission rather than one per wound, and the other glows drawn the same way: the
 * deep's lights, the star fissures, the veil, a blink's portals, the light in conduits and the light carried optics shine.
 *
 * <p>A Mixin because the alternatives are per-loader and this is not: Fabric's world-render events and
 * NeoForge's {@code RenderLevelStageEvent} are different objects with different stages, where the seam
 * itself is vanilla and identical on both. {@code submitBlockEntities} is chosen rather than a stage
 * because it is exactly where the block-entity renderer used to run — same point in the frame, same pass,
 * same pose — so the picture is unchanged and only the number of draws is.
 *
 * <p>Injected at {@code RETURN}, where the pose stack is back at the world transform: the method pushes
 * and pops around each entity, so what is left is camera-relative and untranslated, which is what
 * {@link WoundField} writes its vertices against.
 *
 * <p>{@code SubmitNodeStorage} implements {@code SubmitNodeCollector}, so it is handed straight on.
 */
@Mixin(LevelRenderer.class)
public class LevelRendererMixin {

    @Inject(method = "submitBlockEntities", at = @At("RETURN"))
    private void agesandtheart$drawTheWounds(
            PoseStack poseStack,
            LevelRenderState levelRenderState,
            SubmitNodeCollector submitNodes,
            CallbackInfo callback) {
        WoundField.INSTANCE.submit(poseStack, submitNodes, levelRenderState.cameraRenderState.pos);
        // And every light in the deep, in one submission for the same reason the wounds are.
        DeepLights.INSTANCE.submit(poseStack, submitNodes, levelRenderState.cameraRenderState.pos);
        // And every star fissure, in one submission where each was a block entity.
        FissureField.INSTANCE.submit(poseStack, submitNodes, levelRenderState.cameraRenderState.pos);
        // And the starfield over everything, for whoever is falling out of the Age through a tear.
        StarFissureVeil.INSTANCE.submit(poseStack, submitNodes, levelRenderState.cameraRenderState.pos);
        // And the portals of phasmium boots, with the ghost of one being aimed seen through the walls in the way.
        BlinkPortals.INSTANCE.submit(poseStack, submitNodes, levelRenderState.cameraRenderState.pos);
        // And the light in every conduit in sight, however far off what lights it.
        LightInConduits.INSTANCE.submit(poseStack, submitNodes, levelRenderState.cameraRenderState.pos);
        // And the light of emitters and lenses a contraption carries, which lies any way and so is no block's to draw.
        CarriedShines.INSTANCE.submit(poseStack, submitNodes, levelRenderState.cameraRenderState.pos);
    }
}
