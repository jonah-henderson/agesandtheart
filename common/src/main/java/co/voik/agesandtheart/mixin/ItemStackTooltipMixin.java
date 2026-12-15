package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.content.MapsDrawnIn;
import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Writes the world a map was drawn in ({@link MapsDrawnIn}) as the first line under its name, where a linking book
 * writes where it goes.
 *
 * <p><b>Why a Mixin.</b> {@code MapItem} is vanilla's and has no hover text of its own to override, and a tooltip
 * event would need writing once per loader. Read from the stack's component, so any map item carrying it shows it.
 */
@Mixin(ItemStack.class)
public abstract class ItemStackTooltipMixin {

    @Inject(
        method = "addDetailsToTooltip",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/item/Item;appendHoverText(Lnet/minecraft/world/item/ItemStack;"
                + "Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/item/component/TooltipDisplay;"
                + "Ljava/util/function/Consumer;Lnet/minecraft/world/item/TooltipFlag;)V",
            shift = At.Shift.AFTER
        )
    )
    private void agesandtheart$nameTheMapsWorld(
        Item.TooltipContext context, TooltipDisplay display, @Nullable Player player, TooltipFlag flag,
        Consumer<Component> builder, CallbackInfo callback
    ) {
        Component line = MapsDrawnIn.INSTANCE.tooltipLine((ItemStack) (Object) this);
        if (line != null) builder.accept(line);
    }
}
