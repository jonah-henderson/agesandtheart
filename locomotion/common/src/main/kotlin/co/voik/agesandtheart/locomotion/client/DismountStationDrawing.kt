package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.ball.GravityBall
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.atan2

/**
 * A dismount station as drawn, from its block's corner: the middle of a ball at rest there; the gantry over it, an A-frame either
 * side of the track joined by a beam across, with a brace in each frame; and its arm's angle.
 */
class StationShown(
    val middle: Vec3,
    val legs: List<Pair<Vec3, Vec3>>,
    val braces: List<Pair<Vec3, Vec3>>,
    val beam: Pair<Vec3, Vec3>,
    val along: Vec3,
    val across: Vec3,
    val armAngle: Double,
    val light: Int,
)

/**
 * A dismount station's gantry, an iron A-frame standing either side of its track, clear of a ball and of closed track's top
 * rails, joined over where a ball comes to rest by a beam; and the arm hung from it on a copper hanger that sweeps the ball
 * away: at rest to one side, and going once round a ball that has arrived as it dissolves.
 */
object DismountStationDrawing {

    /** How far either side of the track the frames stand, how far along it their feet spread, how far over the arm's hub the beam runs, and how thick each part is. */
    private const val LEGS_OUT = BallArms.RADIUS + 0.45
    private const val FEET_SPREAD = 1.1
    private const val BEAM_OVER_THE_HUB = 0.45
    /** How far up each leg, as a share of it, the brace across the frame runs. */
    private const val BRACE_UP = 0.4
    private const val FRAME_THICK = 0.26
    private const val BRACE_THICK = 0.16
    private const val ROD_THICK = 0.14

    private val FRAME: Identifier = Identifier.withDefaultNamespace("textures/block/iron_block.png")
    private val ROD: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")

    /** The station at [anchor], drawn from [origin], its block's corner, with any ball dissolving there [partialTicks] into the tick. */
    fun shownAt(anchor: BlockPos, network: TrackNetwork, level: Level, origin: Vec3, partialTicks: Float, light: Int): StationShown {
        val point = network.pointOf(anchor)
        val levelAim = levelAimOf(network, anchor)
        val right = Vec3(-levelAim.z, 0.0, levelAim.x)
        val middle = point.add(0.0, GravityBall.RADIUS, 0.0)
        val top = middle.y + BallArms.RADIUS + BEAM_OVER_THE_HUB
        val bottom = point.y - 0.5
        val heads = listOf(1.0, -1.0).map { side -> middle.add(right.scale(side * LEGS_OUT)).let { Vec3(it.x, top, it.z) } }
        fun footOf(head: Vec3, along: Double) = Vec3(head.x, bottom, head.z).add(levelAim.scale(along))
        val legs = heads.flatMap { head -> listOf(-FEET_SPREAD, FEET_SPREAD).map { along -> footOf(head, along).subtract(origin) to head.subtract(origin) } }
        val braces = heads.map { head ->
            fun onLeg(along: Double) = footOf(head, along).let { foot -> foot.add(head.subtract(foot).scale(BRACE_UP)) }
            onLeg(-FEET_SPREAD).subtract(origin) to onLeg(FEET_SPREAD).subtract(origin)
        }
        val parked = armParkedAt(network, anchor)
        val dissolving = level.getEntitiesOfClass(GravityBall::class.java, AABB(middle, middle).inflate(GravityBall.RADIUS))
            .firstNotNullOfOrNull { ball -> ball.dissolvedAt(partialTicks)?.takeIf { ball.stationReached() == anchor } }
        val beamReach = right.scale(FRAME_THICK / 2)
        val beam = heads[0].add(beamReach).subtract(origin) to heads[1].subtract(beamReach).subtract(origin)
        return StationShown(middle.subtract(origin), legs, braces, beam, levelAim, right, BallArms.angleAt(parked, dissolving ?: 0.0), light)
    }

    /** Where the arm of the station at [anchor] rests, as an angle round from east toward south: to the right of its track. */
    fun armParkedAt(network: TrackNetwork, anchor: BlockPos): Double {
        val levelAim = levelAimOf(network, anchor)
        return atan2(levelAim.x, -levelAim.z)
    }

    private fun levelAimOf(network: TrackNetwork, anchor: BlockPos): Vec3 {
        val aim = network.aimOf(anchor)
        return Vec3(aim.x, 0.0, aim.z).takeIf { it.lengthSqr() > TOO_SHORT }?.normalize() ?: Vec3(0.0, 0.0, 1.0)
    }

    fun submit(station: StationShown, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val light = station.light
        val hub = station.middle.add(0.0, BallArms.RADIUS, 0.0)
        val beamMiddle = station.beam.first.add(station.beam.second).scale(0.5)
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(FRAME)) { pose, buffer ->
            for ((foot, head) in station.legs) Boxes.beam(pose, buffer, foot, head, station.across, FRAME_THICK, light, light)
            for ((from, to) in station.braces) Boxes.beam(pose, buffer, from, to, station.across, BRACE_THICK, light, light)
            Boxes.beam(pose, buffer, station.beam.first, station.beam.second, station.along, FRAME_THICK, light, light)
        }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(ROD)) { pose, buffer ->
            Boxes.beam(pose, buffer, beamMiddle, hub, station.along, ROD_THICK, light, light)
        }
        BallArms.submit(station.middle, station.armAngle, light, poseStack, collector)
    }

    private const val TOO_SHORT = 1.0e-6
}
