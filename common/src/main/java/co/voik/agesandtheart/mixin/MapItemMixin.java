package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.content.MapsDrawnIn;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MapItem;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Stamps a map with the world it was drawn in ({@link MapsDrawnIn}).
 *
 * <p><b>Why a Mixin.</b> Every map vanilla makes comes out of the static {@code create}, which neither loader
 * offers an event for, and an older map's world is only in its server-side data, read in {@code inventoryTick}.
 */
@Mixin(MapItem.class)
public abstract class MapItemMixin {

    @Inject(method = "create", at = @At("RETURN"))
    private static void agesandtheart$stampTheWorld(
        ServerLevel level, int originX, int originZ, byte scale, boolean trackPosition, boolean unlimitedTracking,
        CallbackInfoReturnable<ItemStack> callback
    ) {
        MapsDrawnIn.INSTANCE.stamp(callback.getReturnValue(), level);
    }

    @Inject(method = "inventoryTick", at = @At("HEAD"))
    private void agesandtheart$backfillTheWorld(
        ItemStack itemStack, ServerLevel level, Entity owner, @Nullable EquipmentSlot slot, CallbackInfo callback
    ) {
        MapsDrawnIn.INSTANCE.backfill(itemStack, level);
    }
}
