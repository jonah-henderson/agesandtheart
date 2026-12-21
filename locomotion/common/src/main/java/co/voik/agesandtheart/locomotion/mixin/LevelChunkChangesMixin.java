package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.ride.SectionsChangedAt;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Each server chunk stamps a section with the game time whenever a block in it changes ({@link SectionsChangedAt}), so a
 * moving car scans only the track newly come into reach ahead and trusts what it already found clear until a block there
 * changes.
 *
 * <p>{@code LevelChunk.setBlockState} is the one method every block change in a loaded chunk passes through, a player's,
 * a piston's, a falling block's and a structure's alike. Fabric has no block-change event, and NeoForge's covers what
 * players and some blocks do, not every change.
 */
@Mixin(LevelChunk.class)
public abstract class LevelChunkChangesMixin implements SectionsChangedAt {
    @Shadow @Final private Level level;

    @Unique
    private long[] agesandtheart_locomotion$changedAt;

    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void agesandtheart_locomotion$stampTheSection(BlockPos pos, BlockState state, int flags, CallbackInfoReturnable<BlockState> callback) {
        if (callback.getReturnValue() == null || level.isClientSide()) return;
        LevelChunk self = (LevelChunk) (Object) this;
        if (agesandtheart_locomotion$changedAt == null) {
            agesandtheart_locomotion$changedAt = new long[self.getSectionsCount()];
            java.util.Arrays.fill(agesandtheart_locomotion$changedAt, Long.MIN_VALUE);
        }
        int index = self.getSectionIndex(pos.getY());
        if (index >= 0 && index < agesandtheart_locomotion$changedAt.length) agesandtheart_locomotion$changedAt[index] = level.getGameTime();
    }

    @Override
    public long agesandtheart_locomotion$sectionChangedAt(int sectionIndex) {
        long[] changedAt = agesandtheart_locomotion$changedAt;
        if (changedAt == null || sectionIndex < 0 || sectionIndex >= changedAt.length) return Long.MIN_VALUE;
        return changedAt[sectionIndex];
    }
}
