package co.voik.agesandtheart.mixin.client;

import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Keeps a Cloth Config entry's focus where it is when what already holds it is clicked again.
 *
 * <p>Cloth takes the focus from the old child before giving it to the new one, even where they are the same, and an entry
 * losing its focus forgets which of its own children had it. So from the second click inside a subcategory's entry on, its
 * boxes took no typing and its sliders no dragging, and our settings are all in subcategories. Vanilla's own containers
 * compare the two first, as this does. Left out where Cloth is not installed.
 */
@Pseudo
@Mixin(targets = "me.shedaniel.clothconfig2.gui.widget.DynamicElementListWidget$ElementEntry", remap = false)
public abstract class ClothEntryFocusMixin {

    @Inject(
        method = "setFocused(Lnet/minecraft/client/gui/components/events/GuiEventListener;)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private void agesandtheart$keepWhatIsFocused(GuiEventListener focused, CallbackInfo callback) {
        boolean isAlreadyFocused = focused != null && ((ContainerEventHandler) (Object) this).getFocused() == focused;
        if (isAlreadyFocused) {
            callback.cancel();
        }
    }
}
