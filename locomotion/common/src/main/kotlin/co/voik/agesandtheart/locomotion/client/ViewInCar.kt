package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.LocomotionClientLook
import co.voik.agesandtheart.locomotion.RailCar
import net.minecraft.client.Minecraft
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.Vec3
import org.joml.Quaterniond
import org.joml.Quaternionf
import org.joml.Vector3d
import kotlin.math.asin
import kotlin.math.atan2

/**
 * A rider's view held to their car, their own looking about kept on top of it: where they look is carried round as the car
 * turns, climbs and leans, and in first person the view leans with it about the line of sight.
 */
object ViewInCar {

    /** After the player and the car have ticked, so each step is drawn smoothly from the last. */
    fun tick(minecraft: Minecraft) {
        val level = minecraft.level ?: return
        if (minecraft.isPaused) return
        turnWithTheCar(minecraft)
        val isFrozen = !level.tickRateManager().runsNormally()
        if (!isFrozen) LinesSeen.clock.tick(level.gameTime)
    }

    /** Where the player looks, carried through however the car has turned since the last tick. */
    private fun turnWithTheCar(minecraft: Minecraft) {
        val player = minecraft.player ?: return
        val car = player.vehicle as? RailCar ?: return
        val now = car.pose ?: return
        val before = car.poseBefore ?: return
        if (!LocomotionClientLook.turnsView.get()) return
        val change = Quaterniond(now.turned).mul(Quaterniond(before.turned).conjugate())
        val look = Vec3.directionFromRotation(player.xRot, player.yRot)
        val carried = change.transform(Vector3d(look.x, look.y, look.z))
        val isLookingStraightUpOrDown = carried.x * carried.x + carried.z * carried.z < NO_WAY_ROUND
        val yaw = if (isLookingStraightUpOrDown) player.yRot + (now.yaw - before.yaw) else (atan2(-carried.x, carried.z) * Mth.RAD_TO_DEG).toFloat()
        player.yRot += Mth.wrapDegrees(yaw - player.yRot)
        player.xRot = (-asin(carried.y.coerceIn(-1.0, 1.0)) * Mth.RAD_TO_DEG).toFloat().coerceIn(-STRAIGHT_DOWN, STRAIGHT_DOWN)
    }

    /**
     * Leans [rotation], the camera's of [entity] riding a car, about its line of sight so that the view's up is the car's as
     * near as it can be; and says whether it did. Only in first person, and less as the view looks along the car's up.
     */
    @JvmStatic
    fun lean(entity: Entity?, isDetached: Boolean, rotation: Quaternionf): Boolean {
        if (isDetached || !LocomotionClientLook.turnsView.get()) return false
        val car = entity?.vehicle as? RailCar ?: return false
        val now = car.pose ?: return false
        val before = car.poseBefore ?: return false
        val partialTick = Minecraft.getInstance().deltaTracker.getGameTimeDeltaPartialTick(true).toDouble()
        val carUp = Quaterniond(before.turned).slerp(now.turned, partialTick).transform(Vector3d(0.0, 1.0, 0.0))
        val turned = Quaterniond(rotation)
        val forward = turned.transform(Vector3d(0.0, 0.0, -1.0))
        val up = turned.transform(Vector3d(0.0, 1.0, 0.0))
        val carUpAcrossTheSight = Vector3d(carUp).sub(Vector3d(forward).mul(carUp.dot(forward)))
        val howFarAcross = carUpAcrossTheSight.length()
        if (howFarAcross < NO_WAY_ROUND) return false
        carUpAcrossTheSight.normalize()
        val angle = atan2(Vector3d(up).cross(carUpAcrossTheSight).dot(forward), up.dot(carUpAcrossTheSight))
        val faded = angle * (howFarAcross / FADES_BELOW).coerceAtMost(1.0)
        rotation.premul(Quaternionf().rotationAxis(faded.toFloat(), forward.x.toFloat(), forward.y.toFloat(), forward.z.toFloat()))
        return true
    }

    private const val STRAIGHT_DOWN = 90f

    /** How little of a direction may lie across another before it gives no way round, and below which a lean fades out. */
    private const val NO_WAY_ROUND = 1.0e-4
    private const val FADES_BELOW = 0.25
}
