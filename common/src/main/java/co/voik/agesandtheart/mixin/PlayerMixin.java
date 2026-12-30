package co.voik.agesandtheart.mixin;

import co.voik.agesandtheart.content.ArcHover;
import co.voik.agesandtheart.content.LightRiding;
import co.voik.agesandtheart.worldgen.fissure.StarFissureFall;
import co.voik.agesandtheart.optics.LightPulse;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets a star fissure take a player through the ground under it, keeps a hover on arc crystal boots at its own pace
 * when sprinting, and lets a fall in them hurt.
 *
 * <p><b>Why a Mixin.</b> A tear is one block deep and a player is nearly two, so the eyes can only be
 * inside one if the body is somewhere the world would not otherwise allow. The permission for that is
 * {@code Entity.noPhysics}, and {@link Player#tick()} assigns it from {@code isSpectator()} on the way in —
 * every tick, on both sides. There is nothing to subscribe to: neither loader has a per-player physics
 * hook, and the field is reset before any event either of them fires would run.
 *
 * <p><b>Both sides, deliberately.</b> {@code Player} is common, so this binds on the server and on the
 * client's own {@code LocalPlayer}. That is what makes the fall smooth: the two simulate the same rule from
 * the same blocks and arrive at the same place, so nothing has to be corrected over the wire.
 *
 * <p><b>The first injection is only a reading, and it has to be taken before vanilla's own assignment.</b>
 * Whether a fall is already running is the difference between "a tear is against the body" and "a tear is
 * still overhead" — see {@link StarFissureFall#takesHold}. Vanilla overwrites the flag at the head of the
 * method, so the answer is gone by the time anything else could ask; {@link #agesandtheart$falling} holds it
 * for the length of one tick and is scratch, not state.
 *
 * <p>The second lands on vanilla's assignment rather than at {@code HEAD}, because the flag has to be true
 * before {@code aiStep} reads it later in the same tick — {@code Player.tick} writes {@code noPhysics}
 * exactly once and nothing else in the method touches it. The third runs at {@code TAIL}, once movement has
 * been resolved, which is the only point at which taking the sideways part of it away means "and the tear
 * is still overhead".
 *
 * @see StarFissureFall
 */
@Mixin(Player.class)
public abstract class PlayerMixin {

    @Unique
    private boolean agesandtheart$falling;

    @Inject(method = "tick", at = @At("HEAD"))
    private void agesandtheart$rememberingTheFall(CallbackInfo callback) {
        Player player = (Player) (Object) this;
        this.agesandtheart$falling = player.noPhysics && !player.isSpectator();
    }

    @Inject(
        method = "tick",
        at = @At(
            value = "FIELD",
            target = "Lnet/minecraft/world/entity/player/Player;noPhysics:Z",
            shift = At.Shift.AFTER
        )
    )
    private void agesandtheart$fallingIntoATear(CallbackInfo callback) {
        Player player = (Player) (Object) this;
        if (StarFissureFall.takesHold(player, this.agesandtheart$falling)) {
            player.noPhysics = true;
        }
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void agesandtheart$heldUnderTheTear(CallbackInfo callback) {
        StarFissureFall.carry((Player) (Object) this);
    }

    /**
     * Nothing may be broken while falling through a tear.
     *
     * <p>The fall passes through solid ground, so everything within reach is something the player is
     * *inside* rather than in front of — and in creative, where reach is not the limit, that is the whole
     * hillside going past. Vanilla's own gate for "you may not break this one" is the honest place to say
     * so: {@code ServerPlayerGameMode} consults it before both the slow break and creative's instant one.
     */
    @Inject(method = "blockActionRestricted", at = @At("HEAD"), cancellable = true)
    private void agesandtheart$breakingNothingOnTheWayDown(
            Level level, BlockPos pos, GameType gameType, CallbackInfoReturnable<Boolean> callback) {
        if (StarFissureFall.isFalling((Player) (Object) this)) {
            callback.setReturnValue(true);
        }
    }

    /** And nothing may be placed or used against a block, for the same reason. */
    @Inject(method = "mayUseItemAt", at = @At("HEAD"), cancellable = true)
    private void agesandtheart$buildingNothingOnTheWayDown(
            BlockPos pos, Direction face, ItemStack held, CallbackInfoReturnable<Boolean> callback) {
        if (StarFissureFall.isFalling((Player) (Object) this)) {
            callback.setReturnValue(false);
        }
    }

    /**
     * Nothing hurts whoever is riding a laser in astrite boots: they are light.
     *
     * <p>{@code ServerPlayer} asks this of its superclass first, so it holds for every way a player is hurt. Neither
     * loader's damage event comes before the hurt is shown.
     */
    @Inject(method = "isInvulnerableTo", at = @At("HEAD"), cancellable = true)
    private void agesandtheart$beingLight(ServerLevel level, DamageSource source, CallbackInfoReturnable<Boolean> callback) {
        if (LightRiding.isPastHurting((Player) (Object) this, source)) callback.setReturnValue(true);
    }

    /**
     * Sneaking out of a laser waits until there is room to come out, so the light decides it rather than vanilla, which
     * would let go at once wherever they were ({@link LightPulse}).
     */
    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void agesandtheart$lettingTheLightDecide(CallbackInfoReturnable<Boolean> callback) {
        if (LightPulse.isLight((Player) (Object) this)) callback.setReturnValue(false);
    }

    /**
     * A hover on arc crystal boots flies no faster sprinting.
     *
     * <p>Vanilla doubles the flying speed for a sprint inside this method, with nothing to hook between; the boots set
     * the speed itself ({@link ArcHover#HOVER_SPEED}) and only the doubling is in the way.
     */
    @Inject(method = "getFlyingSpeed", at = @At("HEAD"), cancellable = true)
    private void agesandtheart$hoveringAtItsOwnPace(CallbackInfoReturnable<Float> callback) {
        Player player = (Player) (Object) this;
        if (ArcHover.INSTANCE.isHovering(player) && !player.isPassenger()) {
            callback.setReturnValue(player.getAbilities().getFlyingSpeed());
        }
    }

    /**
     * A hover on arc crystal boots gains no height but over a block near underfoot ({@link ArcHover#mayRise}).
     *
     * <p>Taken off the movement just before it is travelled, since the flight adds the jump key's rise to it every tick.
     * Neither loader has an event between the two.
     */
    @Inject(method = "travel", at = @At("HEAD"))
    private void agesandtheart$risingOnlyOverGround(Vec3 input, CallbackInfo callback) {
        Player player = (Player) (Object) this;
        Vec3 movement = player.getDeltaMovement();
        boolean isRising = movement.y > 0.0;
        if (!isRising || player.isPassenger() || !ArcHover.INSTANCE.isHovering(player) || ArcHover.mayRise(player)) return;
        player.setDeltaMovement(movement.x, 0.0, movement.z);
    }

    /**
     * A fall in arc crystal boots hurts as any other does, unless they are hovering (Jonah).
     *
     * <p>Vanilla spares whoever may fly from falls altogether, and a wearer near a solid block may. The fall is asked
     * about again with the permission held back, rather than the one read redirected, since NeoForge reads it another
     * way; the second time round it is gone, so this does not answer again.
     */
    @Inject(method = "causeFallDamage", at = @At("HEAD"), cancellable = true)
    private void agesandtheart$fallingInTheBoots(
            double distance, float multiplier, DamageSource source, CallbackInfoReturnable<Boolean> callback) {
        Player player = (Player) (Object) this;
        if (!ArcHover.INSTANCE.isFallingInTheBoots(player)) return;
        player.getAbilities().mayfly = false;
        try {
            callback.setReturnValue(player.causeFallDamage(distance, multiplier, source));
        } finally {
            player.getAbilities().mayfly = true;
        }
    }
}
