package co.voik.agesandtheart.create;

import com.zurrtum.create.api.contraption.train.PortalTrackProvider;
import com.zurrtum.create.catnip.math.BlockFace;
import net.minecraft.server.level.ServerLevel;
import org.jspecify.annotations.Nullable;

/**
 * Create's provider, with the exit marked as one that may not be found. Create looks for null and its own provider
 * answers it, but the method is marked as never doing so, which Kotlin will not override with one that does.
 */
public interface MayFindNoExit extends PortalTrackProvider {
    @Override
    @Nullable Exit findExit(ServerLevel level, BlockFace face);
}
