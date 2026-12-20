package co.voik.agesandtheart.locomotion.mixin.client;

import co.voik.agesandtheart.locomotion.client.ViewInCar;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A rider's view leans with their rail car, about the line of sight, so that where they look and what they click stay the
 * same.
 *
 * <p>The camera builds its view, its culling and its forward, up and left from the one rotation {@code setRotation} makes
 * of a yaw and a pitch, so leaning that rotation as it is made, and its three directions with it, leans everything drawn.
 * Fabric has no camera event; NeoForge's {@code ViewportEvent.ComputeCameraAngles} carries a roll, but one seam on both
 * loaders keeps one path to the same code.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow @Final private static Vector3fc FORWARDS;
    @Shadow @Final private static Vector3fc UP;
    @Shadow @Final private static Vector3fc LEFT;

    @Shadow @Final private Quaternionf rotation;
    @Shadow @Final private Vector3f forwards;
    @Shadow @Final private Vector3f up;
    @Shadow @Final private Vector3f left;
    @Shadow private Entity entity;
    @Shadow private boolean detached;

    @Inject(method = "setRotation(FF)V", at = @At("TAIL"))
    private void agesandtheart_locomotion$leanWithTheCar(float yRot, float xRot, CallbackInfo callback) {
        if (!ViewInCar.lean(entity, detached, rotation)) return;
        FORWARDS.rotate(rotation, forwards);
        UP.rotate(rotation, up);
        LEFT.rotate(rotation, left);
    }
}
