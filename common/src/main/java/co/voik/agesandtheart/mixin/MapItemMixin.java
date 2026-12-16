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

/**
 * Stamps a map with the world it was drawn in ({@link MapsDrawnIn}).
 *
 * <p><b>Why a Mixin.</b> Every map vanilla makes is given its data by the static {@code applyNewSavedData}: an empty
 * map's through {@code create}, and an explorer map, which is an item of its own since 26.3, straight from its loot
 * function. Neither loader offers an event for it, and an older map's world is only in its server-side data, read in
 * {@code inventoryTick}.
 */
@Mixin(MapItem.class)
public abstract class MapItemMixin {

    @Inject(method = "applyNewSavedData", at = @At("RETURN"))
    private static void agesandtheart$stampTheWorld(
        ServerLevel level, ItemStack map, int originX, int originZ, byte scale, boolean trackPosition,
        boolean unlimitedTracking, CallbackInfo callback
    ) {
        MapsDrawnIn.INSTANCE.stamp(map, level);
    }

    @Inject(method = "inventoryTick", at = @At("HEAD"))
    private void agesandtheart$backfillTheWorld(
        ItemStack itemStack, ServerLevel level, Entity owner, @Nullable EquipmentSlot slot, CallbackInfo callback
    ) {
        MapsDrawnIn.INSTANCE.backfill(itemStack, level);
    }
}
