package co.voik.agesandtheart.locomotion.client

import co.voik.agesandtheart.locomotion.track.TrackNetwork
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.rendertype.RenderTypes
import net.minecraft.core.BlockPos
import net.minecraft.resources.Identifier
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** A spinner as drawn, from its block's corner: its hub, the legs splayed about it, and the arm pointing at the exit it is set to. */
class SpinnerShown(val hub: Vec3, val legFeet: List<Vec3>, val armTip: Vec3, val light: Int)

/** A spider spinner: eight legs splayed down from its hub, and a longer arm raised toward the exit it throws to. */
object SpinnerDrawing {

    private const val HUB_HALF = 0.18
    private const val LEG_REACH = 0.7
    private const val LEG_DROP = 0.45
    private const val LEG_THICK = 0.07
    private const val ARM_REACH = 1.3
    private const val ARM_RISE = 0.35
    private const val ARM_THICK = 0.1
    private const val TIP_HALF = 0.1

    private val IRON: Identifier = Identifier.withDefaultNamespace("textures/block/iron_block.png")
    private val COPPER: Identifier = Identifier.withDefaultNamespace("textures/block/copper_block.png")

    fun shownAt(pivot: BlockPos, network: TrackNetwork, origin: Vec3, light: Int): SpinnerShown? {
        val spinner = network.spinnerAt(pivot) ?: return null
        val hub = network.pointOf(pivot).subtract(origin)
        val legFeet = (0..<TrackNetwork.HEADINGS).map { hub.add(TrackNetwork.headingOf(it).scale(LEG_REACH)).subtract(0.0, LEG_DROP, 0.0) }
        val armTip = hub.add(TrackNetwork.headingOf(spinner.setting.exit).scale(ARM_REACH)).add(0.0, ARM_RISE, 0.0)
        return SpinnerShown(hub, legFeet, armTip, light)
    }

    fun submit(shown: SpinnerShown, poseStack: PoseStack, collector: SubmitNodeCollector) {
        val light = shown.light
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(IRON)) { pose, buffer ->
            Boxes.box(pose, buffer, light, AABB(shown.hub, shown.hub).inflate(HUB_HALF))
            for (foot in shown.legFeet) Boxes.beam(pose, buffer, shown.hub, foot, UP, LEG_THICK, light, light)
        }
        collector.submitCustomGeometry(poseStack, RenderTypes.entitySolid(COPPER)) { pose, buffer ->
            Boxes.beam(pose, buffer, shown.hub, shown.armTip, UP, ARM_THICK, light, light)
            Boxes.box(pose, buffer, light, AABB(shown.armTip, shown.armTip).inflate(TIP_HALF))
        }
    }

    private val UP = Vec3(0.0, 1.0, 0.0)
}
