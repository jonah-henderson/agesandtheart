package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.RailCar
import co.voik.agesandtheart.locomotion.LocomotionClientLook
import net.minecraft.client.Minecraft
import net.minecraft.util.Mth

/** Turns a rider's view as their car turns, their own looking about kept on top of it. It never leans with the car. */
object ViewInCar {

    /** After the player and the car have ticked, so each step is drawn smoothly from the last. */
    fun tick(minecraft: Minecraft) {
        val level = minecraft.level ?: return
        if (minecraft.isPaused) return
        turnWithTheCar(minecraft)
        val isFrozen = !level.tickRateManager().runsNormally()
        if (!isFrozen) LinesSeen.clock.tick(level.gameTime)
    }

    private fun turnWithTheCar(minecraft: Minecraft) {
        val player = minecraft.player ?: return
        val car = player.vehicle as? RailCar ?: return
        val now = car.pose ?: return
        val before = car.poseBefore ?: return
        if (!LocomotionClientLook.turnsView.get()) return
        // Looking ahead, the view tips as the car does; looking behind, the other way; looking to the side, not at all.
        val looksAhead = Mth.cos((player.yRot - before.yaw) * Mth.DEG_TO_RAD.toDouble())
        player.yRot += Mth.wrapDegrees(now.yaw - before.yaw)
        player.xRot = (player.xRot + (now.pitch - before.pitch) * looksAhead).coerceIn(-STRAIGHT_DOWN, STRAIGHT_DOWN)
    }

    private const val STRAIGHT_DOWN = 90f
}
