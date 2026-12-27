package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.generation.AgeChunkGenerator;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.chunk.status.WorldGenContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lays a chunk of an Age made wholly of one block in it, before the chunk is lit ({@link AgeChunkGenerator#layWholly}).
 *
 * <p><b>Why a mixin.</b> A chunk is lit only once its neighbours are decorated, the first moment nothing will reach into
 * it again looking for soil; the generator itself is asked nothing between its own decoration and that. Neither loader
 * has an event there. A chunk already lit once is only being loaded, and may hold what a player built.
 */
@Mixin(ChunkStatusTasks.class)
public abstract class ChunkStatusTasksMixin {

    @Inject(method = "light", at = @At("HEAD"))
    private static void agesandtheart$layWholly(
        WorldGenContext context,
        ChunkStep step,
        StaticCache2D<GenerationChunkHolder> chunks,
        ChunkAccess chunk,
        CallbackInfoReturnable<CompletableFuture<ChunkAccess>> info
    ) {
        boolean isNew = chunk.getPersistedStatus().isBefore(ChunkStatus.LIGHT);
        if (isNew && context.generator() instanceof AgeChunkGenerator age) age.layWholly(chunk);
    }
}
