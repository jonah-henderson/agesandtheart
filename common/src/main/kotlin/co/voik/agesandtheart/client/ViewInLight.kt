package co.voik.agesandtheart.client

import co.voik.agesandtheart.AgeClientLook
import co.voik.agesandtheart.optics.LightPulse
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.Direction
import net.minecraft.util.Mth

/**
 * Turns the view of whoever rides light to face the way they are going (Jonah, 2026-12-16), eased round each corner as it
 * is taken. Between corners they look where they like, and the mouse is heeded throughout. It is their look itself that
 * turns, since where light divides they go the way nearest it. [AgeClientLook.turnsViewInLight] stops it.
 */
object ViewInLight {
    private var ridden: LightPulse? = null
    private var facing: Direction? = null

    /** What is left to turn, in degrees. */
    private var yawLeft = 0f
    private var pitchLeft = 0f

    /** After the player has ticked, so each step is drawn smoothly from the last. */
    fun tick(minecraft: Minecraft) {
        if (minecraft.isPaused) return
        val player = minecraft.player
        val pulse = player?.vehicle as? LightPulse
        if (pulse == null || !AgeClientLook.turnsViewInLight.get()) return forget()
        if (pulse !== ridden) {
            forget()
            ridden = pulse
        }
        if (pulse.travelling != facing) turnToward(player, pulse.travelling)
        turn(player)
    }

    private fun turnToward(player: LocalPlayer, travelling: Direction) {
        val wasUpright = facing?.axis == Direction.Axis.Y
        when {
            travelling.axis == Direction.Axis.Y -> pitchLeft = STRAIGHT_DOWN * travelling.stepY * -1 - player.xRot
            wasUpright -> pitchLeft = -player.xRot
        }
        if (travelling.axis != Direction.Axis.Y) yawLeft = Mth.wrapDegrees(travelling.toYRot() - player.yRot)
        facing = travelling
    }

    private fun turn(player: LocalPlayer) {
        val yaw = yawLeft * TURNED_EACH_TICK
        val pitch = pitchLeft * TURNED_EACH_TICK
        yawLeft -= yaw
        pitchLeft -= pitch
        player.yRot += yaw
        player.xRot = (player.xRot + pitch).coerceIn(-STRAIGHT_DOWN, STRAIGHT_DOWN)
    }

    private fun forget() {
        ridden = null
        facing = null
        yawLeft = 0f
        pitchLeft = 0f
    }

    private const val STRAIGHT_DOWN = 90f

    /** How much of what is left is turned each tick: most of a corner in a fifth of a second. */
    private const val TURNED_EACH_TICK = 0.4f
}
