package co.voik.agesandtheart.locomotion.client

import net.minecraft.world.phys.AABB
import net.minecraft.world.level.block.entity.BlockEntity
import co.voik.agesandtheart.client.RendersBeyondItsBlock
import co.voik.agesandtheart.locomotion.GuyWireHookBlock
import co.voik.agesandtheart.locomotion.GuyWireHookBlockEntity
import co.voik.agesandtheart.locomotion.GuyWires
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState
import net.minecraft.client.renderer.feature.ModelFeatureRenderer
import net.minecraft.client.renderer.state.level.CameraRenderState
import net.minecraft.core.BlockPos
import net.minecraft.util.LightCoordsUtil
import net.minecraft.world.phys.Vec3

/** A wire as drawn from one of its hooks: where it starts and ends, from that hook's block's corner, its colour, and how lit its far end is. */
class DrawnWire(val from: Vec3, val to: Vec3, val colour: Int, val lightTo: Int)

class GuyWireRenderState : BlockEntityRenderState() {
    var wires: List<DrawnWire> = emptyList()
}

/** A hook's wires, each drawn once: from the hook of the two that comes first, unless only this one is loaded. */
class GuyWireRenderer(@Suppress("UNUSED_PARAMETER") context: BlockEntityRendererProvider.Context) :
    BlockEntityRenderer<GuyWireHookBlockEntity, GuyWireRenderState>, RendersBeyondItsBlock {

    override fun createRenderState() = GuyWireRenderState()

    override fun extractRenderState(
        hook: GuyWireHookBlockEntity,
        state: GuyWireRenderState,
        partialTicks: Float,
        cameraPosition: Vec3,
        breakProgress: ModelFeatureRenderer.CrumblingOverlay?,
    ) {
        super.extractRenderState(hook, state, partialTicks, cameraPosition, breakProgress)
        val level = hook.level ?: return
        val corner = Vec3.atLowerCornerOf(hook.blockPos)
        val from = GuyWires.pointOf(hook.blockPos, hook.blockState.getValue(GuyWireHookBlock.FACING)).subtract(corner)
        fun isDrawnHere(other: BlockPos) = hook.blockPos < other || !level.hasChunkAt(other)
        state.wires = hook.wires.filterKeys(::isDrawnHere).map { (other, wire) ->
            val to = GuyWires.pointOf(other, wire.farFacing).subtract(corner)
            DrawnWire(from, to, WireColours.of(wire), LightCoordsUtil.getLightCoords(level, other))
        }
    }

    override fun submit(state: GuyWireRenderState, poseStack: PoseStack, collector: SubmitNodeCollector, camera: CameraRenderState) {
        if (state.wires.isEmpty()) return
        collector.submitCustomGeometry(poseStack, TrackDrawing.renderTypeFor(TrackLook.LAID)) { pose, buffer ->
            for (wire in state.wires) {
                val across = GuyWires.acrossOf(wire.to.subtract(wire.from))
                Boxes.beam(pose, buffer, wire.from, wire.to, across, WIRE_THICK, state.lightCoords, wire.lightTo, wire.colour)
            }
        }
    }

    override fun shouldRenderOffScreen(): Boolean = true

    override fun getViewDistance(): Int = VIEW_DISTANCE

    /** Its wires may run anywhere about it, so it is drawn wherever it is near enough to be. */
    override fun renderBounds(blockEntity: BlockEntity): AABB = AABB(blockEntity.blockPos).inflate(VIEW_DISTANCE.toDouble())

    companion object {
        const val WIRE_THICK = 0.04
        private const val VIEW_DISTANCE = 256
    }
}
