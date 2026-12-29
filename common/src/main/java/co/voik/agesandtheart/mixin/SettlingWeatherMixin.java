package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.age.phenomena.BannedWeather;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Keeps snow from settling and water from freezing in an Age whose book banned them ({@link BannedWeather}).
 *
 * <p>Neither loader has an event for either. Vanilla lays both in {@code tickPrecipitation} off the biome's own answers,
 * so its answers are asked first and the Age only where the biome said yes. {@code LevelRainMixin} answers for everything
 * else that asks what falls.
 */
@Mixin(ServerLevel.class)
public abstract class SettlingWeatherMixin {

    @Redirect(
        method = "tickPrecipitation",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"
        )
    )
    private boolean agesandtheart$freezeUnlessBanned(Biome biome, LevelReader level, BlockPos at) {
        return biome.shouldFreeze(level, at) && BannedWeather.waterFreezesIn((ServerLevel) (Object) this);
    }

    @Redirect(
        method = "tickPrecipitation",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;shouldSnow(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;)Z"
        )
    )
    private boolean agesandtheart$snowUnlessBanned(Biome biome, LevelReader level, BlockPos at) {
        return biome.shouldSnow(level, at) && BannedWeather.snowFallsIn((ServerLevel) (Object) this);
    }

    /** What fills a cauldron with powder snow. */
    @Redirect(
        method = "tickPrecipitation",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/biome/Biome;getPrecipitationAt(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/biome/Biome$Precipitation;"
        )
    )
    private Biome.Precipitation agesandtheart$fillNoCauldronWithBannedSnow(Biome biome, BlockPos at, int seaLevel) {
        return BannedWeather.fallingIn((ServerLevel) (Object) this, biome.getPrecipitationAt(at, seaLevel));
    }
}
