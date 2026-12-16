package co.voik.agesandtheart.mixin;

import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.TickingBlockEntity;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.WritableLevelData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/**
 * Keeps a level with nobody in it from piling up the block entities of chunks that have gone.
 *
 * <p>A chunk unloading marks its block entities' tickers as removed, and a level takes the marked ones off its list as it
 * ticks the rest. It stops ticking them once it has been empty for fifteen seconds, so anything that goes on loading
 * chunks there adds a chunk's worth each time and nothing is ever taken off. The next player to arrive starts the ticking
 * again, and the millions waiting are taken off one at a time from the front of an array, which can outlast the watchdog.
 * Create's players have met both ends of it.
 *
 * <p><b>Why a Mixin.</b> The list is the level's own, and neither loader has an event for a level that is not ticking.
 */
@Mixin(ServerLevel.class)
public abstract class EmptyLevelTickersMixin extends Level {

    @Unique
    private static final int agesandtheart$TICKS_BETWEEN_CLEARINGS = 200;

    /** Where vanilla stops ticking block entities, by {@code emptyTime}. */
    @Unique
    private static final int agesandtheart$EMPTY_AFTER = 300;

    @Shadow
    @Final
    private MinecraftServer server;

    @Shadow
    private int emptyTime;

    private EmptyLevelTickersMixin(WritableLevelData data, ResourceKey<Level> dimension, RegistryAccess registries,
            Holder<DimensionType> type, boolean isClientSide, boolean isDebug, long biomeZoomSeed, int maxNeighborUpdates) {
        super(data, dimension, registries, type, isClientSide, isDebug, biomeZoomSeed, maxNeighborUpdates);
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void agesandtheart$letGoOfWhatHasUnloaded(BooleanSupplier haveTime, CallbackInfo callback) {
        boolean isStillTicking = this.emptyTime < agesandtheart$EMPTY_AFTER;
        if (isStillTicking || this.server.getTickCount() % agesandtheart$TICKS_BETWEEN_CLEARINGS != 0) {
            return;
        }
        this.blockEntityTickers.removeIf(TickingBlockEntity::isRemoved);
    }
}
