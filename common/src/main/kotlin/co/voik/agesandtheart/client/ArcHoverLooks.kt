package co.voik.agesandtheart.client

import co.voik.agesandtheart.content.ArcHover
import co.voik.agesandtheart.content.ArcHoverPayload
import net.minecraft.client.Minecraft
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.Vec3

/**
 * The client's half of arc crystal boots ([ArcHover]). For every player hovering on them: sparks at their feet,
 * flickering near the edge of the reach, and a thread of motes from the arc crystal holding them up, if any is. For the
 * wearer at this client: a crackle near the edge, quicker the nearer it is, and the flight ended the moment they pass the reach.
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
        if (ArcHover.isAfloat(player)) return letFall(player)
        val support = ArcHover.supportOf(player)
        if (support == null || !support.holdsThemUp) return letFall(player)
        if (support.margin < ArcHover.WARNS_WITHIN) crackle(level, player, support.margin / ArcHover.WARNS_WITHIN)
        drawSigns(level, player, support)
    }

    private fun drawSigns(level: ClientLevel, player: Player, support: ArcHover.Support) {
        val isNearTheEdge = support.margin < ArcHover.WARNS_WITHIN
        val isLitThisTick = !isNearTheEdge || player.random.nextFloat() < FLICKER_LIT
        if (isLitThisTick) sparkUnderfoot(level, player)
        support.crystal?.let { threadFrom(level, it, player, support.supercharged) }
    }

    private fun letFall(player: LocalPlayer) {
        player.abilities.flying = false
        player.onUpdateAbilities()
    }

    /** The wearer told the hold is giving out, with [left] of the last stretch before it does: a crackle and a spray of sparks, quicker, louder and lower the less there is. */
    private fun crackle(level: ClientLevel, player: LocalPlayer, left: Double) {
        val between = 2 + (left * CRACKLES_APART).toInt()
        if (player.tickCount % between != 0) return
        val urgency = (1.0 - left).toFloat()
        level.playLocalSound(
            player.x, player.y, player.z, SoundEvents.COPPER_BULB_TURN_OFF, SoundSource.PLAYERS,
            CRACKLE_VOLUME * (1f + urgency), CRACKLE_PITCH - urgency * CRACKLE_FALLS, false,
        )
        repeat(SPARKS_THROWN) {
            level.addParticle(
                ParticleTypes.ELECTRIC_SPARK, player.x, player.y, player.z,
                (player.random.nextDouble() - HALF) * SPARKS_THROWN_AT, player.random.nextDouble() * SPARKS_THROWN_AT,
                (player.random.nextDouble() - HALF) * SPARKS_THROWN_AT,
            )
        }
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

    /** The ticks between crackles at the start of the last stretch, over the two there are at its end. */
    private const val CRACKLES_APART = 10
    private const val CRACKLE_VOLUME = 0.35f
    private const val CRACKLE_PITCH = 1.9f
    private const val CRACKLE_FALLS = 0.7f
    private const val SPARKS_THROWN = 4
    private const val SPARKS_THROWN_AT = 0.8
    private const val FLICKER_LIT = 0.4f
    private const val SPARKS_UNDERFOOT = 2
    private const val SPARK_FALL = 0.05
    private const val MOTES_ALONG_THE_THREAD = 2
    private const val MOTE_SIZE = 0.6f
    private const val HALF = 0.5
}
