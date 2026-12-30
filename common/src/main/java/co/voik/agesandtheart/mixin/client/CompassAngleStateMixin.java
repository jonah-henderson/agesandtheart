package co.voik.agesandtheart.mixin.client;

import co.voik.agesandtheart.age.consequence.SpinningCompasses;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.CompassAngleState;
import net.minecraft.core.GlobalPos;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemStack;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * A compass turning at random in an electromagnetic Age ({@link SpinningCompasses#spinIn}), as vanilla's does where it
 * has nothing to point at. The recovery compass is no magnet, and still finds where you died.
 *
 * <p>The needle's angle is worked out here from its target alone, and neither loader has an event for it.
 */
@Mixin(CompassAngleState.class)
public abstract class CompassAngleStateMixin {

    @Shadow
    @Final
    private CompassAngleState.CompassTarget compassTarget;

    @Redirect(
        method = "calculate",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/properties/numeric/CompassAngleState$CompassTarget;get(Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/ItemOwner;)Lnet/minecraft/core/GlobalPos;"
        )
    )
    private @Nullable GlobalPos agesandtheart$findNothingToPointAt(
        CompassAngleState.CompassTarget target, ClientLevel level, ItemStack compass, ItemOwner owner
    ) {
        boolean isMagnetic = compassTarget != CompassAngleState.CompassTarget.RECOVERY;
        return isMagnetic && SpinningCompasses.spinIn(level) ? null : target.get(level, compass, owner);
    }
}
