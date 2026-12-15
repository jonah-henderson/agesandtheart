package co.voik.agesandtheart.mixin.client;

import co.voik.agesandtheart.client.BlinkAiming;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * While a blink of phasmium boots is aimed, the jump key switches its reach ({@link BlinkAiming}) and the player does
 * not jump.
 *
 * <p><b>Why a Mixin.</b> Fabric has no event for the movement keys being read; NeoForge's
 * {@code MovementInputUpdateEvent} would do on that loader alone. Every key read in {@code tick} is redirected, and
 * only the jump key's answer changes.
 */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin {

    @Shadow
    @Final
    private Options options;

    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z"))
    private boolean agesandtheart$noJumpWhileAiming(KeyMapping key) {
        if (key == this.options.keyJump && BlinkAiming.isAiming()) return false;
        return key.isDown();
    }
}
