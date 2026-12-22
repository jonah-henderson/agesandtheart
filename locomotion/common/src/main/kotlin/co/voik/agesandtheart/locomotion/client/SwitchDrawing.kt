package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.ball.BallRolling
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** A switch as drawn, from its block's corner: the blade along the branch it is set to, and its lever, leaning that way. */
class SwitchShown(val blade: List<Vec3>, val bladeAcross: Vec3, val leverFoot: Vec3, val leverHead: Vec3, val light: Int)

/**
 * A switch of gravity track: a blade lying on the bottom rail of the branch it is set to, where the branches part, and a lever
 * standing at the anchor, leaning toward that branch, so which way it is set reads from either side.
 */
object SwitchDrawing {

    private const val BLADE_LENGTH = 2.5
    private const val BLADE_PIECES = 6
    private const val BLADE_RAISED = 0.12
    private const val BLADE_THICK = 0.1
    private const val LEVER_HEIGHT = 0.7
    private const val LEVER_LEAN = 0.35
    private const val LEVER_THICK = 0.08
    private const val KNOB_HALF = 0.09

    private val COPPER: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")

    /** The switch at [anchor], drawn from [origin], its block's corner; null until it has two branches. */
    fun shownAt(anchor: BlockPos, network: TrackNetwork, origin: Vec3, light: Int): SwitchShown? {
        val setting = network.switchAt(anchor) ?: return null
        val (_, branches) = network.branchesAt(anchor) ?: return null
        val chosen = if (setting.isThrown) branches.last() else branches.first()
        val other = if (setting.isThrown) branches.first() else branches.last()
        val track = network.spanTrackOf(chosen)
        val leavesFromItsStart = chosen.from.anchor == anchor
        fun alongFromTheSwitch(distance: Double) = if (leavesFromItsStart) distance else track.length - distance
        val reach = BLADE_LENGTH.coerceAtMost(track.length)
        val blade = (0..BLADE_PIECES).map { piece ->
            val along = alongFromTheSwitch(reach * piece / BLADE_PIECES)
            track.pointAt(along).add(BallRolling.upAt(track, along).scale(BLADE_RAISED)).subtract(origin)
        }
        val point = network.pointOf(anchor)
        val towardChosen = network.pointOf(chosen.endAcrossFrom(anchor).anchor).subtract(network.pointOf(other.endAcrossFrom(anchor).anchor))
        val lean = Vec3(towardChosen.x, 0.0, towardChosen.z).takeIf { it.lengthSqr() > TOO_SHORT }?.normalize() ?: Vec3.ZERO
        val leverFoot = point.subtract(origin)
        val leverHead = leverFoot.add(lean.scale(LEVER_LEAN)).add(0.0, LEVER_HEIGHT, 0.0)
        val bladeAcross = BallRolling.upAt(track, alongFromTheSwitch(0.0))
        return SwitchShown(blade, bladeAcross, leverFoot, leverHead, light)
    }

    fun submit(shown: SwitchShown, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val light = shown.light
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(COPPER)) { pose, buffer ->
            for ((from, to) in shown.blade.zipWithNext()) Boxes.beam(pose, buffer, from, to, shown.bladeAcross, BLADE_THICK, light, light)
            val leverAcross = shown.leverHead.subtract(shown.leverFoot).cross(Vec3(0.0, 0.0, 1.0)).takeIf { it.lengthSqr() > TOO_SHORT } ?: Vec3(1.0, 0.0, 0.0)
            Boxes.beam(pose, buffer, shown.leverFoot, shown.leverHead, leverAcross.normalize(), LEVER_THICK, light, light)
            Boxes.box(pose, buffer, light, AABB(shown.leverHead, shown.leverHead).inflate(KNOB_HALF))
        }
    }

    private const val TOO_SHORT = 1.0e-6
}
