package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.optics.OpticsMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Remembers a chunk's optics as it stops being readable ({@link OpticsMap}).
 *
 * <p><b>Why a Mixin, where each loader has an event for a chunk unloading.</b> A chunk within a dozen or so of one that
 * stays loaded is not unloaded at all: it is kept, and read by nobody, for as long as that one is. This is the moment
 * nothing can read it any more, whether or not it goes on to unload.
 */
@Mixin(ChunkHolder.class)
public abstract class ChunkHolderMixin {

    @Inject(method = "demoteFullChunk", at = @At("HEAD"))
    private void agesandtheart$rememberOptics(ChunkMap chunks, FullChunkStatus status, CallbackInfo callback) {
        if (status != FullChunkStatus.INACCESSIBLE) {
            return;
        }
        Object chunk = ((ChunkHolder) (Object) this).getChunkIfPresentUnchecked(ChunkStatus.FULL);
        if (chunk instanceof LevelChunk leaving && leaving.getLevel() instanceof ServerLevel level) {
            OpticsMap.Companion.of(level).chunkLeaving(level, leaving);
        }
    }
}
