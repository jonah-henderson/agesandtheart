package co.voik.agesandtheart.mixin;

import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * What a creature wears against the sun — {@code Mob.sunProtectionSlot}, which is protected and overridden by the
 * zombie horse and zombie nautilus, so a beam of daylight asks the same slot daylight does.
 */
@Mixin(Mob.class)
public interface MobSunProtectionInvoker {
    @Invoker("sunProtectionSlot")
    EquipmentSlot agesandtheart$sunProtectionSlot();
}
