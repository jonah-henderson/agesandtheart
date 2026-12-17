package co.voik.agesandtheart.mixin.fabric;

import co.voik.agesandtheart.generation.IncongruousSpawns;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.NaturalSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * A creature's own spawn rule, passed over where an Age lets it live anywhere or asks for it in herds
 * ({@link IncongruousSpawns#overrulesTheCreature}). The last of the three rules {@code NaturalSpawnerMixin} describes.
 *
 * <p>Fabric's alone: NeoForge has an event for it, and calls the rule from its own code, where this would find nothing.
 */
@Mixin(NaturalSpawner.class)
public abstract class CreatureSpawnRulesMixin {

    @Redirect(
        method = "isValidPositionForMob",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/entity/Mob;checkSpawnRules(Lnet/minecraft/world/level/LevelAccessor;Lnet/minecraft/world/entity/EntitySpawnReason;)Z"
        )
    )
    private static boolean agesandtheart$willingAnywhere(Mob mob, LevelAccessor level, EntitySpawnReason reason) {
        return (level instanceof ServerLevel server && IncongruousSpawns.overrulesTheCreature(server, mob.getType()))
            || mob.checkSpawnRules(level, reason);
    }
}
