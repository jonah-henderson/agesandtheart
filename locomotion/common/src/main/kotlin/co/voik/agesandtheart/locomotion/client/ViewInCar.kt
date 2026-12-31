package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.LocomotionClientLook
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.ride.CarFrame
import co.voik.agesandtheart.locomotion.ride.CarPose
import co.voik.agesandtheart.locomotion.ride.LookInACar
import net.minecraft.client.Minecraft
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Quaternionf

/**
 * The view of whoever is in a car, seated or standing, held to it however it turns, climbs, leans or rolls right over: where
 * they look is carried round with it, a mouse looks about in the car's own space, and in first person the car's up is up.
 */
object ViewInCar {

    /** After the player and the car have ticked, so each step is drawn smoothly from the last. */
    fun tick(minecraft: Minecraft) {
        val level = minecraft.level ?: return
        if (minecraft.isPaused) return
        turnSeatedWithTheCar(minecraft)
        val isFrozen = !level.tickRateManager().runsNormally()
        if (!isFrozen) LinesSeen.clock.tick(level.gameTime)
    }

    /** The car [entity] sits or stands in, if its view is held to it. */
    private fun carHolding(entity: Entity?): RailCar? {
        if (entity == null || !LocomotionClientLook.turnsView.get()) return null
        return entity.vehicle as? RailCar ?: CarFrame.carOf(entity)
    }

    /** Where a seated player looks, carried through however the car has turned since the last tick; one standing is as they are carried. */
    private fun turnSeatedWithTheCar(minecraft: Minecraft) {
        val player = minecraft.player ?: return
        val car = player.vehicle as? RailCar ?: return
        val now = car.pose ?: return
        val before = car.poseBefore ?: return
        if (!LocomotionClientLook.turnsView.get()) return
        CarFrame.carryLook(player, before, now)
    }

    /** Looks about by a mouse moved [across] and [down], in the car [player] is in; and says whether they are in one to. */
    @JvmStatic
    fun lookAbout(player: Entity, across: Double, down: Double): Boolean {
        val car = carHolding(player) ?: return false
        val now = car.pose ?: return false
        val before = car.poseBefore ?: return false
        fun turnedIn(pose: CarPose, yaw: Float, pitch: Float): Pair<Float, Float> {
            val look = LookInACar.of(pose, yaw, pitch).turned(across * DEGREES_A_MOVE, down * DEGREES_A_MOVE)
            return LookInACar.anglesOf(look.directionFrom(pose), nearYaw = yaw)
        }
        val (yaw, pitch) = turnedIn(now, player.yRot, player.xRot)
        val (yawBefore, pitchBefore) = turnedIn(before, player.yRotO, player.xRotO)
        player.yRot = yaw
        player.xRot = pitch
        player.yRotO = yaw - Mth.wrapDegrees(yaw - yawBefore)
        player.xRotO = pitchBefore
        return true
    }

    /** Turns [rotation], the camera's of [entity] in a car, to look from the car with the car's up as its own; and says whether it did. Only in first person. */
    @JvmStatic
    fun lean(entity: Entity?, isDetached: Boolean, rotation: Quaternionf): Boolean {
        if (entity == null || isDetached) return false
        val car = carHolding(entity) ?: return false
        val now = car.pose ?: return false
        val before = car.poseBefore ?: return false
        val partialTick = partialTick()
        val lookBefore = LookInACar.of(before, entity.getViewYRot(0f), entity.getViewXRot(0f))
        val lookNow = LookInACar.of(now, entity.getViewYRot(1f), entity.getViewXRot(1f))
        val turned = Quaterniond(before.turned).slerp(now.turned, partialTick)
        rotation.set(LookInACar.between(lookBefore, lookNow, partialTick).viewFrom(turned))
        return true
    }

    /** How far the eye of [entity], [height] above its feet, is moved from straight above them where it stands in a car. */
    @JvmStatic
    fun eyeMoved(entity: Entity, height: Double, partialTick: Float): Vec3 = CarFrame.eyeAboveFeet(entity, height, partialTick)?.subtract(0.0, height, 0.0) ?: Vec3.ZERO

    private fun partialTick(): Double = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(true).toDouble()

    /** How many degrees a mouse's move turns a player, as vanilla's own do. */
    private const val DEGREES_A_MOVE = 0.15
}
