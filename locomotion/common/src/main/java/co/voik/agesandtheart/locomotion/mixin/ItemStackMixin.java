package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.HandLooks;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A look is set by hand only once nothing else has come of a use: before a plain block is placed, and after any other item has
 * done nothing.
 *
 * <p>Fabric's use events and NeoForge's {@code PlayerInteractEvent} come before the block aimed at is asked, and only NeoForge
 * has one between the block and the item.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {

    @Inject(method = "useOn", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$setALookBeforePlacing(UseOnContext context, CallbackInfoReturnable<InteractionResult> callback) {
        InteractionResult set = HandLooks.beforePlacing((ItemStack) (Object) this, context.getPlayer(), context.getHand());
        if (set != null) callback.setReturnValue(set);
    }

    @Inject(method = "use", at = @At("RETURN"), cancellable = true)
    private void agesandtheart_locomotion$setALookAfterDoingNothing(
            Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> callback) {
        if (callback.getReturnValue() != InteractionResult.PASS) return;
        InteractionResult set = HandLooks.afterDoingNothing((ItemStack) (Object) this, player, hand);
        if (set != null) callback.setReturnValue(set);
    }
}
