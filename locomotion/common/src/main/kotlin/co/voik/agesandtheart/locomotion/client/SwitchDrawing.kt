package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.ball.GravityBall
import co.voik.agesandtheart.locomotion.track.End
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.Link
import co.voik.agesandtheart.locomotion.track.Side
import co.voik.agesandtheart.locomotion.track.Track
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import co.voik.agesandtheart.locomotion.track.TrackPoint
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A switch as drawn, from its block's corner: [stubs], short sections of gravity track at [gauge] standing in for its way in and
 * its two branches where they are not laid yet; the barred hoop over the mouth of the branch it is not set to; and its lever.
 */
class SwitchShown(
    val stubs: List<List<TrackPiece>>,
    val gauge: Gauge,
    val origin: Vec3,
    val gate: List<Vec3>,
    val gateBar: Pair<Vec3, Vec3>,
    val gateAcross: Vec3,
    val leverFoot: Vec3,
    val leverHead: Vec3,
    val light: Int,
)

/**
 * A switch of gravity track, drawn as a Y of track: one way in, and two branches splayed from it, each a short section until
 * its span is laid. A hoop with a bar across it closes the branch it is not set to, and a lever beside the way in leans toward
 * the branch it is set to, so which way it is set reads from anywhere about it.
 */
object SwitchDrawing {

    private const val SPLAY = PI / 9
    private const val BRANCH_STUB = 3.0
    private const val STEM_STUB = 2.0
    private const val GATE_ALONG = 1.6
    private const val GATE_RADIUS = GravityBall.RADIUS + 0.2
    private const val GATE_PIECES = 24
    private const val GATE_THICK = 0.12
    private const val LEVER_OUT = GravityBall.RADIUS + 0.6
    private const val LEVER_HEIGHT = 1.4
    private const val LEVER_LEAN = 0.5
    private const val LEVER_THICK = 0.12
    private const val KNOB_HALF = 0.14
    private const val TOO_SHORT = 1.0e-6

    private val UP = Vec3(0.0, 1.0, 0.0)
    private val COPPER: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")

    /**
     * One arm of the Y, as [track], leaving the switch from its start where [leavesFromItsStart], and whether it is laid or only
     * stands in for a span yet to be.
     */
    private class Arm(val track: Track, val isLaid: Boolean, val leavesFromItsStart: Boolean = true) {
        private fun along(fromTheSwitch: Double) = if (leavesFromItsStart) fromTheSwitch else track.length - fromTheSwitch
        fun pointAt(fromTheSwitch: Double): Vec3 = track.pointAt(along(fromTheSwitch))
        fun towardAt(fromTheSwitch: Double): Vec3 = track.towardAt(along(fromTheSwitch)).let { if (leavesFromItsStart) it else it.reverse() }
    }

    /** The switch at [anchor], drawn from [origin], its block's corner. */
    fun shownAt(anchor: BlockPos, network: TrackNetwork, level: Level, origin: Vec3, light: Int): SwitchShown? {
        val setting = network.switchAt(anchor) ?: return null
        val point = network.pointOf(anchor)
        val links = network.linksAt(anchor).filter { it.gauge.isGravity }
        val gauge = links.firstOrNull()?.gauge ?: Gauge.GRAVITY
        val branchSide = branchSideOf(anchor, network, links)
        val outward = network.outwardAt(End(anchor, branchSide))
        val levelOutward = Vec3(outward.x, 0.0, outward.z).takeIf { it.lengthSqr() > TOO_SHORT }?.normalize() ?: Vec3(1.0, 0.0, 0.0)
        val rightLookingOut = levelOutward.cross(UP)
        fun leaving(link: Link) = Arm(network.spanTrackOf(link), isLaid = true, leavesFromItsStart = link.from.anchor == anchor)
        fun stub(toward: Vec3, length: Double) = Arm(Track(listOf(TrackPoint(point, toward), TrackPoint(point.add(toward.scale(length)), toward))), isLaid = false)
        fun splayed(by: Double): Vec3 {
            val turned = levelOutward.scale(cos(by)).add(rightLookingOut.scale(sin(by)))
            return turned.add(0.0, outward.y, 0.0).normalize()
        }
        val branches = links.filter { it.endAt(anchor).side == branchSide }
        fun isToTheRight(link: Link) = network.pointOf(link.endAcrossFrom(anchor).anchor).subtract(point).dot(rightLookingOut) > 0
        val (rightLaid, leftLaid) = when (branches.size) {
            2 -> branches.sortedBy { network.pointOf(it.endAcrossFrom(anchor).anchor).subtract(point).dot(rightLookingOut) }.let { (left, right) -> right to left }
            1 -> branches.single().let { if (isToTheRight(it)) it to null else null to it }
            else -> null to null
        }
        val left = leftLaid?.let(::leaving) ?: stub(splayed(-SPLAY), BRANCH_STUB)
        val right = rightLaid?.let(::leaving) ?: stub(splayed(SPLAY), BRANCH_STUB)
        val stemIsLaid = links.any { it.endAt(anchor).side != branchSide }
        val stem = if (stemIsLaid) null else stub(outward.reverse(), STEM_STUB)
        val stubs = listOfNotNull(left, right, stem).filterNot(Arm::isLaid).map { TrackDrawing.piecesOf(it.track, level) }
        val closed = if (setting.isThrown) left else right
        val gateAlong = GATE_ALONG.coerceAtMost(closed.track.length)
        val gateToward = closed.towardAt(gateAlong)
        val gateMiddle = closed.pointAt(gateAlong).add(0.0, Gauge.BALL_DIAMETER / 2, 0.0).subtract(origin)
        val gateSide = Track.perpendicularTo(gateToward, UP.cross(gateToward).takeIf { it.lengthSqr() > TOO_SHORT } ?: rightLookingOut)
        val gateUp = gateToward.cross(gateSide).normalize()
        val gate = (0..GATE_PIECES).map { piece ->
            val angle = 2 * PI * piece / GATE_PIECES
            gateMiddle.add(gateSide.scale(cos(angle) * GATE_RADIUS)).add(gateUp.scale(sin(angle) * GATE_RADIUS))
        }
        val barReach = gateSide.add(gateUp).normalize().scale(GATE_RADIUS)
        val leanToward = if (setting.isThrown) rightLookingOut else rightLookingOut.reverse()
        val leverFoot = point.subtract(levelOutward.scale(1.0)).add(rightLookingOut.scale(-LEVER_OUT)).subtract(origin)
        val leverHead = leverFoot.add(leanToward.scale(LEVER_LEAN)).add(0.0, LEVER_HEIGHT, 0.0)
        return SwitchShown(stubs, gauge, origin, gate, gateMiddle.subtract(barReach) to gateMiddle.add(barReach), gateToward, leverFoot, leverHead, light)
    }

    /** The side of [anchor] its branches leave by: the side with two, or else the side away from its one way in, or else its front. */
    private fun branchSideOf(anchor: BlockPos, network: TrackNetwork, links: List<Link>): Side {
        network.branchesAt(anchor)?.let { (side, _) -> return side }
        val onEachSide = Side.entries.associateWith { side -> links.count { it.endAt(anchor).side == side } }
        val isLaidFromOneSideOnly = onEachSide.values.count { it > 0 } == 1
        if (!isLaidFromOneSideOnly) return Side.FRONT
        return onEachSide.entries.first { it.value == 0 }.key
    }

    fun submit(shown: SwitchShown, poseStack: PoseStack, collector: SubmitNodeCollector) {
        for (pieces in shown.stubs) TrackDrawing.submit(pieces, shown.gauge, null, shown.origin, poseStack, collector)
        val light = shown.light
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(COPPER)) { pose, buffer ->
            for ((from, to) in shown.gate.zipWithNext()) Boxes.beam(pose, buffer, from, to, shown.gateAcross, GATE_THICK, light, light)
            val (barFrom, barTo) = shown.gateBar
            Boxes.beam(pose, buffer, barFrom, barTo, shown.gateAcross, GATE_THICK, light, light)
            val leverAcross = shown.leverHead.subtract(shown.leverFoot).cross(UP).takeIf { it.lengthSqr() > TOO_SHORT }?.normalize() ?: Vec3(1.0, 0.0, 0.0)
            Boxes.beam(pose, buffer, shown.leverFoot, shown.leverHead, leverAcross, LEVER_THICK, light, light)
            Boxes.box(pose, buffer, light, AABB(shown.leverHead, shown.leverHead).inflate(KNOB_HALF))
        }
    }
}
