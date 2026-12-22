package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.ball.GravityBall
import co.voik.agesandtheart.locomotion.ball.SpinnerHoops
import co.voik.agesandtheart.locomotion.track.Gauge
import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A length of a spinner as drawn, from its block's corner, square to [across]. */
class SpinnerBar(val from: Vec3, val to: Vec3, val across: Vec3)

/** A spinner as drawn, from its block's corner: its mast and the spider's arms in iron, its hoops and the pointer at its exit in copper. */
class SpinnerShown(val iron: List<SpinnerBar>, val copper: List<SpinnerBar>, val collar: Vec3, val light: Int)

/**
 * A spider spinner: a mast with a spider of upright hoops about it, each big enough to hold a ball and facing straight out,
 * held by an arm from a collar at the ball's height and a leg from the mast's top. The spider turns with a ball it holds; at
 * rest a hoop faces the exit it is set to, and a pointer over the mast shows that way.
 */
object SpinnerDrawing {

    private const val HOOP_RADIUS = GravityBall.RADIUS + 0.2
    private const val HOOP_PIECES = 20
    private const val BAR_THICK = 0.12
    private const val MAST_BELOW = 0.5
    private const val MAST_TOP = 3.0
    private const val COLLAR_HALF = 0.3
    private const val POINTER_REACH = 1.2

    private val IRON: Identifier = Identifier.withDefaultNamespace("textures/block/iron_block.png")
    private val COPPER: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")

    /** The spinner at [pivot], drawn from [origin], its block's corner, its spider turned as any ball it holds turns it at [partialTicks]. */
    fun shownAt(pivot: BlockPos, network: TrackNetwork, level: Level, origin: Vec3, partialTicks: Float, light: Int): SpinnerShown? {
        val spinner = network.spinnerAt(pivot) ?: return null
        val exitAngle = spinner.setting.exit * 2 * PI / TrackNetwork.HEADINGS
        val point = network.pointOf(pivot)
        val turn = spiderTurnOf(pivot, point, level, partialTicks) ?: exitAngle
        val up = Vec3(0.0, 1.0, 0.0)
        val collar = point.add(0.0, Gauge.BALL_DIAMETER / 2, 0.0).subtract(origin)
        val mastTop = point.add(0.0, MAST_TOP, 0.0).subtract(origin)
        val iron = mutableListOf(SpinnerBar(point.subtract(0.0, MAST_BELOW, 0.0).subtract(origin), mastTop, Vec3(1.0, 0.0, 0.0)))
        val copper = mutableListOf<SpinnerBar>()
        for (hoop in 0..<SpinnerHoops.COUNT) {
            val angle = turn + hoop * 2 * PI / SpinnerHoops.COUNT
            val out = Vec3(cos(angle), 0.0, sin(angle))
            val round = Vec3(-sin(angle), 0.0, cos(angle))
            val middle = network.spinnerHoopAt(pivot, angle).subtract(origin)
            val ring = (0..HOOP_PIECES).map { piece ->
                val about = 2 * PI * piece / HOOP_PIECES
                middle.add(round.scale(cos(about) * HOOP_RADIUS)).add(up.scale(sin(about) * HOOP_RADIUS))
            }
            ring.zipWithNext().forEach { (from, to) -> copper += SpinnerBar(from, to, out) }
            iron += SpinnerBar(collar, middle.subtract(out.scale(HOOP_RADIUS)), up)
            iron += SpinnerBar(mastTop, middle.add(up.scale(HOOP_RADIUS)), round)
        }
        val pointing = Vec3(cos(exitAngle), 0.0, sin(exitAngle))
        copper += SpinnerBar(mastTop, mastTop.add(pointing.scale(POINTER_REACH)), up)
        return SpinnerShown(iron, copper, collar, light)
    }

    /** How the spider of the spinner at [pivot], whose middle is [point], is turned by a ball it holds, if it holds one. */
    private fun spiderTurnOf(pivot: BlockPos, point: Vec3, level: Level, partialTicks: Float): Double? {
        val reach = TrackNetwork.SPINNER_ENTRY_REACH + GravityBall.RADIUS
        val held = level.getEntitiesOfClass(GravityBall::class.java, AABB(point, point).inflate(reach)).firstOrNull { it.spunBy == pivot } ?: return null
        return Mth.lerp(partialTicks.toDouble(), held.spiderTurnBefore, held.spiderTurn)
    }

    fun submit(shown: SpinnerShown, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val light = shown.light
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(IRON)) { pose, buffer ->
            Boxes.box(pose, buffer, light, AABB(shown.collar, shown.collar).inflate(COLLAR_HALF))
            for (bar in shown.iron) Boxes.beam(pose, buffer, bar.from, bar.to, bar.across, BAR_THICK, light, light)
        }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(COPPER)) { pose, buffer ->
            for (bar in shown.copper) Boxes.beam(pose, buffer, bar.from, bar.to, bar.across, BAR_THICK, light, light)
        }
    }
}
