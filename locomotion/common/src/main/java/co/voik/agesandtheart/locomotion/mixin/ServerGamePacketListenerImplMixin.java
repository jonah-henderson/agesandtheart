package co.voik.agesandtheart.locomotion.mixin;

import co.voik.agesandtheart.locomotion.MovingCarCollision;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A player standing in a moving car is neither kicked for flying nor put back for moving too fast.
 *
 * <p>The server finds no blocks under a player riding a car's floor up a shaft, and counts them floating; {@code
 * getMaximumFlyingTicks} is the one method that says how long anything may, and neither loader has an event for it. The
 * ticks counted so far are forgotten too, or the player is kicked the moment the car arrives and stands as blocks.
 *
 * <p>Vanilla also puts back whoever is ten blocks from where they were at the start of a server tick. A fast car goes that
 * far in half a second, so a connection that holds a rider's moves back and then lets them through together has them put
 * back where the car was, out of it. {@code shouldCheckPlayerMovement} is the one method that says whether to look. It
 * goes on not looking for a moment after, since the last of those moves may come once the car has arrived.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {

    /** How long after a player was last seen in a moving car their moves are still let through, in ticks. */
    @Unique
    private static final long AGESANDTHEART_LOCOMOTION$LET_THROUGH_FOR = 40L;

    @Shadow
    public ServerPlayer player;

    /** Until when, by their level's time, this player's moves are let through however far they go. */
    @Unique
    private long agesandtheart_locomotion$letThroughUntil = Long.MIN_VALUE;

    /** The level that time is of. */
    @Unique
    private ServerLevel agesandtheart_locomotion$letThroughIn;

    @Shadow
    public abstract void resetFlyingTicks();

    @Inject(method = "getMaximumFlyingTicks", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$aboardACar(Entity floating, CallbackInfoReturnable<Integer> mostTicks) {
        if (!MovingCarCollision.isAboard(floating)) return;
        this.resetFlyingTicks();
        mostTicks.setReturnValue(Integer.MAX_VALUE);
    }

    @Inject(method = "shouldCheckPlayerMovement", at = @At("HEAD"), cancellable = true)
    private void agesandtheart_locomotion$carriedByACar(boolean isFallFlying, CallbackInfoReturnable<Boolean> isChecked) {
        ServerLevel level = this.player.level();
        if (MovingCarCollision.isAboard(this.player)) {
            this.agesandtheart_locomotion$letThroughIn = level;
            this.agesandtheart_locomotion$letThroughUntil = level.getGameTime() + AGESANDTHEART_LOCOMOTION$LET_THROUGH_FOR;
        }
        boolean isLetThrough = level == this.agesandtheart_locomotion$letThroughIn && level.getGameTime() <= this.agesandtheart_locomotion$letThroughUntil;
        if (isLetThrough) isChecked.setReturnValue(false);
    }
}
