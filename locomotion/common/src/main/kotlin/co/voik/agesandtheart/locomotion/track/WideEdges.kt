package co.voik.agesandtheart.locomotion.track

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3

/**
 * Wide track's line runs along a block's edge, so a wide span lies half a block to one side of the anchors it runs between,
 * both to the same side, for it to run square with the blocks and for its bogeys to stand either side of it.
 */
object WideEdges {
    const val HALF_A_BLOCK = 0.5

    /** How nearly square with the world a span must run to be laid along an edge, as the cosine of how far off it is. */
    private const val SQUARE_ENOUGH = 0.92

    /** The way to the right across a span from [from] to [to], level, where it runs nearly square with the world; null otherwise. */
    fun acrossOf(from: BlockPos, to: BlockPos): Vec3? {
        val level = Vec3((to.x - from.x).toDouble(), 0.0, (to.z - from.z).toDouble())
        if (level.lengthSqr() == 0.0) return null
        val runs = Direction.getApproximateNearest(level.x, 0.0, level.z)
        return if (level.normalize().dot(runs.unitVec3) < SQUARE_ENOUGH) null else runs.clockWise.unitVec3
    }

    /** Which side of a span from [from] to [to] [lookedAt] falls, about [to]: 1 to the right, -1 to the left. */
    fun sideOf(from: BlockPos, to: BlockPos, lookedAt: Vec3): Int {
        val across = acrossOf(from, to) ?: return 1
        return if (lookedAt.subtract(Vec3.atCenterOf(to)).dot(across) >= 0) 1 else -1
    }

    /** [turn] moved to stand [standsAcross] blocks along [across], however far it stood along it before. */
    fun movedAcross(turn: AnchorTurn, across: Vec3, standsAcross: Double): AnchorTurn {
        val offset = turn.offset
        return turn.movedTo(offset.subtract(across.scale(offset.dot(across))).add(across.scale(standsAcross)))
    }

    /** Whether [anchor] may be moved onto an edge: it has no track yet, and nobody has moved it sideways. */
    private fun isFree(network: TrackNetwork, anchor: BlockPos): Boolean {
        val turn = network.turnOf(anchor)
        val isMovedSideways = turn.east != null || turn.south != null
        return network.linksAt(anchor).isEmpty() && !isMovedSideways && !network.isATurntable(anchor)
    }

    /**
     * [network] with [from] and [to] put on the edge a wide span between them runs along: where both are free to move, each
     * moved half a block to [side] of the span; where one is, moved as far across the span as the other stands.
     */
    fun aligned(network: TrackNetwork, from: BlockPos, to: BlockPos, side: Int): TrackNetwork {
        val across = acrossOf(from, to) ?: return network
        val isFromFree = isFree(network, from)
        val isToFree = isFree(network, to)
        fun standingAcross(anchor: BlockPos) = network.turnOf(anchor).offset.dot(across)
        val standsAcross = when {
            !isFromFree -> standingAcross(from)
            !isToFree -> standingAcross(to)
            else -> side * HALF_A_BLOCK
        }
        fun moved(anchor: BlockPos) = movedAcross(network.turnOf(anchor), across, standsAcross)
        val withFrom = if (isFromFree) network.withTurn(from, moved(from)) else network
        return if (isToFree) withFrom.withTurn(to, moved(to)) else withFrom
    }
}
