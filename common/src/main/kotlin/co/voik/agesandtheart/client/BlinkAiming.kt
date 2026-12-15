package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.BlinkRequest
import co.voik.agesandtheart.content.PhasmiumBlink
import co.voik.ephemeris.Rgba
import com.mojang.blaze3d.platform.InputConstants
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.world.phys.Vec3

/**
 * Aiming a blink of phasmium boots ([PhasmiumBlink]): while [KEY] is held a glow marks where the wearer would land,
 * seen through walls, the jump key switches between short of the wall looked at and past it, and letting go asks the
 * server to blink there.
 */
object BlinkAiming {

    val KEY = KeyMapping("key.agesandtheart.blink", InputConstants.KEY_V, KeyMapping.Category.MOVEMENT)

    private var isBeingAimed = false
    private var beyond = false
    private var landing: PhasmiumBlink.Landing? = null

    /** The end of a client tick: the landing found again while the key is held, and the blink asked for on release. */
    fun tick(minecraft: Minecraft) {
        val player = minecraft.player
        val mayAim = player != null && minecraft.gui.screen() == null && PhasmiumBlink.canBlink(player)
        val jump = minecraft.options.keyJump
        if (player != null && mayAim && KEY.isDown) {
            if (!isBeingAimed) forgetPresses(jump)
            isBeingAimed = true
            while (jump.consumeClick()) beyond = !beyond
            landing = PhasmiumBlink.landing(player, beyond)
            return
        }
        val wasLetGo = isBeingAimed && mayAim
        if (wasLetGo) landing?.let { sendToServer(BlinkRequest(it.feet)) }
        isBeingAimed = false
        beyond = false
        landing = null
    }

    /** Whether a blink is being aimed, and the jump key switching its reach rather than jumping. */
    @JvmStatic
    fun isAiming(): Boolean = isBeingAimed

    /** Presses of [key] made before aiming began, which vanilla counts and never spends for the jump key. */
    private fun forgetPresses(key: KeyMapping) {
        while (key.consumeClick()) continue
    }

    /** The marker, a glow the size of the wearer where they would land, brighter where it lies past a wall. */
    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val shown = landing ?: return
        val player = Minecraft.getInstance().player ?: return
        val middle = shown.feet.add(0.0, player.bbHeight / 2.0, 0.0)
        val colour = Rgba.of(PhasmiumBlink.PHASMIUM_BLUE).copy(alpha = if (shown.throughWalls) PAST_A_WALL else SHORT)
        poseStack.pushPose()
        poseStack.translate(middle.x - camera.x, middle.y - camera.y, middle.z - camera.z)
        AddedLight.halo(
            collector,
            poseStack,
            camera.subtract(middle),
            colour,
            player.bbHeight / 2.0,
            AgeRenderTypes.lightThroughWalls,
        )
        poseStack.popPose()
    }

    /** Leaving a world, mid-aim or not. */
    fun forget() {
        isBeingAimed = false
        beyond = false
        landing = null
    }

    private const val SHORT = 0.6f
    private const val PAST_A_WALL = 0.9f
}
