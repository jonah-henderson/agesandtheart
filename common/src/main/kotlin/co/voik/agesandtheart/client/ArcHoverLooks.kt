package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.ArcHover
import co.voik.agesandtheart.content.ArcHoverPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3
import kotlin.math.min

/**
 * The client's half of arc crystal boots ([ArcHover]). For every player hovering on them: sparks at their feet,
 * flickering near the edge of the reach, and a thread of motes from the arc crystal holding them up, if any is. For the
 * wearer at this client: sinking near the edge, and the flight ended the moment they pass the reach.
 */
object ArcHoverLooks {

    /** The entity ids of the other players the server says are hovering. */
    private val othersHovering = mutableSetOf<Int>()

    fun heard(payload: ArcHoverPayload) {
        if (payload.hovering) othersHovering += payload.player else othersHovering -= payload.player
    }

    /** The end of a client tick. */
    fun tick(minecraft: Minecraft) {
        val level = minecraft.level ?: return
        minecraft.player?.let { hoverHere(level, it) }
        for (id in othersHovering) {
            val other = level.getEntity(id) as? Player ?: continue
            if (other === minecraft.player || !ArcHover.wornBy(other)) continue
            val support = ArcHover.supportOf(other) ?: continue
            if (support.holdsThemUp) drawSigns(level, other, support)
        }
    }

    /** Leaving a world. */
    fun forget() = othersHovering.clear()

    private fun hoverHere(level: ClientLevel, player: LocalPlayer) {
        if (!ArcHover.isHovering(player)) return
        val support = ArcHover.supportOf(player)
        if (support == null || !support.holdsThemUp) return letFall(player)
        if (support.margin < ArcHover.SINKS_WITHIN) sink(player)
        drawSigns(level, player, support)
    }

    private fun drawSigns(level: ClientLevel, player: Player, support: ArcHover.Support) {
        val isNearTheEdge = support.margin < ArcHover.SINKS_WITHIN
        val isLitThisTick = !isNearTheEdge || player.random.nextFloat() < FLICKER_LIT
        if (isLitThisTick) sparkUnderfoot(level, player)
        support.crystal?.let { threadFrom(level, it, player, support.supercharged) }
    }

    private fun letFall(player: LocalPlayer) {
        player.abilities.flying = false
        player.onUpdateAbilities()
    }

    /** Down at [SINKING] blocks a tick at least, whatever jump is doing. */
    private fun sink(player: LocalPlayer) {
        val movement = player.deltaMovement
        player.setDeltaMovement(movement.x, min(movement.y, -SINKING), movement.z)
    }

    private fun sparkUnderfoot(level: ClientLevel, player: Player) {
        repeat(SPARKS_UNDERFOOT) {
            val across = player.bbWidth.toDouble()
            level.addParticle(
                ParticleTypes.ELECTRIC_SPARK,
                player.x + (player.random.nextDouble() - HALF) * across,
                player.y,
                player.z + (player.random.nextDouble() - HALF) * across,
                0.0, -SPARK_FALL, 0.0,
            )
        }
    }

    /** A few motes along the line from the crystal at [crystal] to [player]'s feet, blue where it is supercharged. */
    private fun threadFrom(level: ClientLevel, crystal: BlockPos, player: Player, supercharged: Boolean) {
        val from = Vec3.atCenterOf(crystal)
        val to = player.position()
        val colour = if (supercharged) SUPERCHARGED_BLUE else CRYSTAL_GREEN
        repeat(MOTES_ALONG_THE_THREAD) {
            val at = from.lerp(to, player.random.nextDouble())
            level.addParticle(DustParticleOptions(colour, MOTE_SIZE), at.x, at.y, at.z, 0.0, 0.0, 0.0)
        }
    }

    /** Arc crystal's green, and supercharged crystal's electric blue. */
    private const val CRYSTAL_GREEN = 0x4CE06A
    private const val SUPERCHARGED_BLUE = 0x7FD4FF

    private const val SINKING = 0.08
    private const val FLICKER_LIT = 0.4f
    private const val SPARKS_UNDERFOOT = 2
    private const val SPARK_FALL = 0.05
    private const val MOTES_ALONG_THE_THREAD = 2
    private const val MOTE_SIZE = 0.6f
    private const val HALF = 0.5
}
