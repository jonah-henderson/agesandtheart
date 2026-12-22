package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.ball.BallRolling
import co.voik.agesandtheart.locomotion.ball.GravityBall
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.SwitchWay
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TrackPoint
import net.minecraft.core.BlockPos
import net.minecraft.util.LightCoordsUtil

/**
 * What a ball's rider is shown of the next switch ahead: the branch it is set to, lit along the way the ball's middle would
 * run, so they can set it the other way in time.
 */
object WayAhead {

    fun piecesFor(ball: GravityBall): List<TrackPiece> {
        val level = ball.level()
        val network = LinesSeen.networkIn(level)
        val at = ball.rolledNow() ?: return emptyList()
        val switch = BallRolling.switchAhead(network, at, level.gameTime) ?: return emptyList()
        val isThrown = network.switchAt(switch)?.isThrownAt(level.gameTime) ?: return emptyList()
        val track = network.switchWaysAt(switch).setTo(isThrown)?.let(network::spanTrackOf) ?: unattachedBranch(network, switch, isThrown)
        return TrackDrawing.piecesOf(track, level).map { piece ->
            TrackPiece(piece.at.add(piece.up.scale(GravityBall.RADIUS)), piece.right, piece.up, LightCoordsUtil.FULL_BRIGHT)
        }
    }

    /** The section of the switch at [switch] that a ball set as [isThrown] would take, where none is attached there. */
    private fun unattachedBranch(network: TrackNetwork, switch: BlockPos, isThrown: Boolean): Track {
        val end = network.switchEndOf(switch, if (isThrown) SwitchWay.RIGHT else SwitchWay.LEFT)
        val outward = network.outwardAt(End(switch, Side.FRONT))
        return Track(listOf(TrackPoint(network.pointOf(switch), outward), TrackPoint(end.at, end.away)))
    }
}
