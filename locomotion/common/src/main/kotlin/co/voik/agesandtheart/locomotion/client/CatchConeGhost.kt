package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.LinesSeen
import co.voik.agesandtheart.locomotion.ball.BallRolling
import co.voik.agesandtheart.locomotion.ball.CatchConeItem
import co.voik.agesandtheart.locomotion.ball.CatchConePlacing
import co.voik.agesandtheart.locomotion.ball.ConeMouth
import co.voik.agesandtheart.locomotion.ball.Funnel
import co.voik.agesandtheart.locomotion.ball.GravityBall
import co.voik.agesandtheart.locomotion.ball.Landing
import co.voik.agesandtheart.locomotion.ball.LastFlightSeen
import co.voik.agesandtheart.locomotion.body.Aim
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.core.BlockPos
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil

/**
 * What a player holding a catch cone is shown: the ghost of the cone the next click would place, the open ends of track it
 * could go on, and the way the last ball off its track flew, all in green where the ghost would catch that ball.
 */
object CatchConeGhost {
    private const val PATH_THICK = 0.12
    private const val NEARLY_UPRIGHT = 0.99

    private class Shown(val mouth: ConeMouth?, val otherEnds: List<AABB>, val path: List<Vec3>, val isCaught: Boolean)

    private var workedOutAt = Long.MIN_VALUE
    private var shown: Shown? = null

    private fun workedOut(level: Level, player: LocalPlayer): Shown? {
        if (level.gameTime == workedOutAt) return shown
        workedOutAt = level.gameTime
        val hand = InteractionHand.entries.firstOrNull { player.getItemInHand(it).item is CatchConeItem }
        shown = hand?.let { shownHolding(it, level, player) }
        return shown
    }

    private fun shownHolding(hand: InteractionHand, level: Level, player: LocalPlayer): Shown {
        val network = LinesSeen.networkIn(level)
        val aim = Aim.of(player)
        val hit = (Minecraft.getInstance().hitResult as? BlockHitResult)?.takeIf { it.type == HitResult.Type.BLOCK }
        val ends = CatchConePlacing.openEndsNear(aim, network, level)
        val aimedEnd = CatchConePlacing.aimedAmong(ends, aim, network, hit?.location?.distanceTo(aim.eye))
        val cone = aimedEnd ?: hit?.let { cellPlacedIn(it, hand, player) }
        val withCone = cone?.let { CatchConePlacing.withConeAt(it, network, player) }
        val mouth = withCone?.let { ConeMouth.of(it, cone) }
        val otherEnds = ends.filter { it != aimedEnd }.map { CatchConePlacing.markerOf(it, network) }
        val flight = LastFlightSeen.inLevel(level) ?: return Shown(mouth, otherEnds, emptyList(), isCaught = false)
        val stoppedAt = (0L..BallRolling.LONGEST_FLIGHT).firstOrNull { isStoppedAt(flight.after(it.toDouble()).where, level) }
        val entry = withCone?.let { CatchConePlacing.entryInto(cone, it, flight, stoppedAt) }
        val path = when {
            mouth != null && entry != null -> pathInto(mouth, flight, entry)
            else -> pathUntil(stoppedAt ?: BallRolling.LONGEST_FLIGHT, Landing.of(network, flight), flight)
        }
        return Shown(mouth, otherEnds, path, isCaught = entry != null)
    }

    private fun cellPlacedIn(hit: BlockHitResult, hand: InteractionHand, player: LocalPlayer): BlockPos? =
        BlockPlaceContext(player, hand, player.getItemInHand(hand), hit).takeIf { it.canPlace() }?.clickedPos

    private fun isStoppedAt(middle: Vec3, level: Level): Boolean = middle.y < level.minY || GravityBall.meetsABlock(level, middle)

    private fun pathInto(mouth: ConeMouth, flight: BallRolling.Flight, entry: Double): List<Vec3> {
        val funnel = Funnel.through(mouth, flight, entry)
        val through = (0..ceil(funnel.lasts).toInt()).map { funnel.at(funnel.entered + it).where }
        return (0..<ceil(entry).toInt()).map { flight.after(it.toDouble()).where } + through
    }

    /** The way of [flight] to where it is stopped, or to where track catches it as [landing] if that is sooner. */
    private fun pathUntil(stoppedAt: Long, landing: Landing?, flight: BallRolling.Flight): List<Vec3> {
        val landsAt = landing?.let { (it.funnel?.entered?.toLong() ?: it.time) - flight.since } ?: stoppedAt
        return (0..minOf(stoppedAt, landsAt)).map { flight.after(it.toDouble()).where }
    }

    fun submit(poseStack: PoseStack, collector: SubmitNodeCollector, camera: Vec3) {
        val minecraft = Minecraft.getInstance()
        val level = minecraft.level ?: return
        val player = minecraft.player ?: return
        val shown = workedOut(level, player) ?: return
        val ghostLook = if (shown.isCaught) TrackLook.FLIGHT_CAUGHT else TrackLook.GHOST
        shown.mouth?.let { CatchConeDrawing.submit(it, camera, LightCoordsUtil.FULL_BRIGHT, poseStack, collector, ghostLook) }
        if (shown.otherEnds.isNotEmpty()) {
            collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(TrackLook.GHOST)) { pose, buffer ->
                for (end in shown.otherEnds) Boxes.box(pose, buffer, LightCoordsUtil.FULL_BRIGHT, end.move(camera.reverse()), TrackLook.GHOST.colour)
            }
        }
        val pathLook = if (shown.isCaught) TrackLook.FLIGHT_CAUGHT else TrackLook.FLIGHT
        val pieces = shown.path.zipWithNext().filter { (from, to) -> from != to }
        if (pieces.isEmpty()) return
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(pathLook)) { pose, buffer ->
            for ((from, to) in pieces) {
                val along = to.subtract(from).normalize()
                val beside = if (abs(along.y) > NEARLY_UPRIGHT) Vec3(1.0, 0.0, 0.0) else Vec3(0.0, 1.0, 0.0)
                val right = along.cross(beside).normalize()
                Boxes.beam(pose, buffer, from.subtract(camera), to.subtract(camera), right, PATH_THICK, LightCoordsUtil.FULL_BRIGHT, LightCoordsUtil.FULL_BRIGHT, pathLook.colour)
            }
        }
    }
}
