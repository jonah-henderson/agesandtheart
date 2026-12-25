package co.voik.agesandtheart.locomotion

import co.voik.agesandtheart.locomotion.body.Aim
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TrackShape
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.phys.BlockHitResult

/** The block a player's look reached: its cell, and how far from their eye. */
data class BlockReached(val cell: BlockPos, val away: Double) {
    companion object {
        fun of(hit: BlockHitResult, aim: Aim) = BlockReached(hit.blockPos, hit.location.distanceTo(aim.eye))
    }
}

/** Spans of track aimed at as they are drawn, by their rails, ties and hoops, a look passing through the gaps between them. */
object AimedSpans {

    /**
     * The span [aim] meets first, nearer than the block it [reached], if any; none where that block is one of the companion's
     * own, which is always what is meant. A turntable's spokes are not drawn, so are never aimed at.
     */
    fun aimed(aim: Aim, network: TrackNetwork, level: Level, reached: BlockReached?): LookTarget.OfASpan? {
        val isAtOneOfOurs = reached != null && Locomotion.isOurs(level.getBlockState(reached.cell).block)
        if (isAtOneOfOurs) return null
        val nearerThan = minOf(reached?.away ?: aim.reach, aim.reach)
        val lines = if (level is ServerLevel) RailLines.of(level).all else LinesSeen.linesIn(level)
        fun isWithinReach(link: Link): Boolean {
            val from = network.pointOf(link.from.anchor)
            val to = network.pointOf(link.to.anchor)
            val span = from.distanceTo(to)
            return from.distanceTo(aim.eye) < span + aim.reach + ROUND_A_SPAN || to.distanceTo(aim.eye) < span + aim.reach + ROUND_A_SPAN
        }
        return network.links.filter { isWithinReach(it) && !network.isASpoke(it) }
            .mapNotNull { link ->
                val ridden = KnownMounting.on(link, lines)
                val away = TrackShape.metAt(network.spanTrackOf(link), link.gauge, ridden?.mounting, ridden?.besideFacing, aim.eye, aim.look, nearerThan)
                away?.let { link to it }
            }
            .minByOrNull { (_, away) -> away }
            ?.let { (link, away) -> LookTarget.OfASpan(link, aim.eye.add(aim.look.scale(away))) }
    }

    /** How far beyond its own length from an anchor a span's track may bow, and a ball's hoops stand off it. */
    private const val ROUND_A_SPAN = 3.0
}
